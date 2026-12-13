package com.craftedbyk.api.cart;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.puzzle.service.PricingService;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.shop.Material;
import com.craftedbyk.api.shop.Product;
import com.craftedbyk.api.shop.ProductRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Server-side cart tied to the cookie session (PLAN.md sec 5.6). Items are addressed by a
 * server-computed {@code item_key}, so catalog products and custom puzzles share one table. No
 * prices are stored: they are computed on read, and recomputed from scratch when an order is
 * placed.
 *
 * <p>Each unit of a catalog product is its own line (quantity 1) with its own random seed, so no
 * two customers get the same puzzle as the shop picture (PLAN.md section 8.8). A custom puzzle from
 * the designer keeps the seed that the customer chose; its quantity gives copies of it.
 */
@Service
public class CartService {

  public static final int MAX_LINES = 20;
  private static final Pattern KEY_FORMAT = Pattern.compile("^[0-9a-f]{32}$");

  private final JdbcClient jdbc;
  private final ProductRepository products;
  private final PuzzleService puzzles;
  private final PricingService pricing;
  private final ObjectMapper json;
  private final RefIds refIds;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public CartService(
      JdbcClient jdbc,
      ProductRepository products,
      PuzzleService puzzles,
      PricingService pricing,
      ObjectMapper json,
      RefIds refIds,
      Clock clock) {
    this.jdbc = jdbc;
    this.products = products;
    this.puzzles = puzzles;
    this.pricing = pricing;
    this.json = json;
    this.refIds = refIds;
    this.clock = clock;
  }

  /** A stored cart row (no price). */
  public record StoredItem(
      String key,
      Long productId,
      String material,
      String customSpecJson,
      Integer pieceCount,
      int quantity) {}

  public static boolean isWellFormedKey(String key) {
    return key != null && KEY_FORMAT.matcher(key).matches();
  }

  public List<StoredItem> items(byte[] sessionHash) {
    return jdbc.sql(
            "select item_key, product_id, material, custom_spec_json, piece_count, quantity"
                + " from cart_item where session_id_hash = ? order by added_at, item_key")
        .param(sessionHash)
        .query((rs, n) ->
            new StoredItem(
                rs.getString(1),
                rs.getObject(2, Long.class),
                rs.getString(3),
                rs.getString(4),
                rs.getObject(5, Integer.class),
                rs.getInt(6)))
        .list();
  }

  public CartView view(Optional<byte[]> sessionHash) {
    if (sessionHash.isEmpty()) {
      return CartView.EMPTY;
    }
    List<CartView.Line> lines = new ArrayList<>();
    int count = 0;
    long subtotal = 0;
    for (StoredItem item : items(sessionHash.get())) {
      CartView.Line line = toLine(item);
      if (line == null) {
        continue; // product withdrawn from the catalog since it was added
      }
      lines.add(line);
      count += line.quantity();
      subtotal += line.unitPriceCents() * line.quantity();
    }
    return new CartView(List.copyOf(lines), count, subtotal);
  }

  /**
   * Adds the resolved lines. A custom line that is already in the cart gets the new quantity. Each
   * catalog unit is a new line.
   */
  @Transactional
  public void put(byte[] sessionHash, List<StoredItem> items) {
    int lines =
        jdbc.sql("select count(*) from cart_item where session_id_hash = ?")
            .param(sessionHash)
            .query(Integer.class)
            .single();
    for (StoredItem item : items) {
      if (!update(sessionHash, item)) {
        if (lines >= MAX_LINES) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cart_full");
        }
        insert(sessionHash, item);
        lines++;
      }
    }
  }

  private boolean update(byte[] sessionHash, StoredItem item) {
    return jdbc.sql("update cart_item set quantity = ? where session_id_hash = ? and item_key = ?")
            .param(item.quantity())
            .param(sessionHash)
            .param(item.key())
            .update()
        > 0;
  }

  private void insert(byte[] sessionHash, StoredItem item) {
    jdbc.sql(
            "insert into cart_item (session_id_hash, item_key, product_id, material, custom_spec_json,"
                + " piece_count, quantity, added_at) values (?, ?, ?, ?, ?, ?, ?, ?)")
        .param(sessionHash)
        .param(item.key())
        .param(item.productId())
        .param(item.material())
        .param(item.customSpecJson())
        .param(item.pieceCount())
        .param(item.quantity())
        .param(Timestamp.from(clock.instant()))
        .update();
  }

  /**
   * Sets a line's quantity (0 removes it). Returns false if the line doesn't exist. A catalog line
   * is one unique puzzle: its quantity can only be 1 ({@code 400 quantity_fixed} for more).
   */
  @Transactional
  public boolean setQuantity(byte[] sessionHash, String key, int quantity) {
    if (quantity <= 0) {
      return remove(sessionHash, key);
    }
    if (quantity > 1) {
      boolean product =
          jdbc.sql(
                      "select count(*) from cart_item where session_id_hash = ? and item_key = ?"
                          + " and product_id is not null")
                  .param(sessionHash)
                  .param(key)
                  .query(Integer.class)
                  .single()
              > 0;
      if (product) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity_fixed");
      }
    }
    return jdbc.sql("update cart_item set quantity = ? where session_id_hash = ? and item_key = ?")
            .param(Math.min(quantity, 50))
            .param(sessionHash)
            .param(key)
            .update()
        > 0;
  }

  @Transactional
  public boolean remove(byte[] sessionHash, String key) {
    return jdbc.sql("delete from cart_item where session_id_hash = ? and item_key = ?")
            .param(sessionHash)
            .param(key)
            .update()
        > 0;
  }

  @Transactional
  public void clear(byte[] sessionHash) {
    jdbc.sql("delete from cart_item where session_id_hash = ?").param(sessionHash).update();
  }

  /**
   * Turns a request into validated rows: one line for each unit of a catalog product, each with a
   * new random seed, or one line for a custom puzzle that is valid and seeded. This runs the
   * generator once for each line to count pieces.
   */
  public List<StoredItem> resolve(CartItemRequest request) {
    if (request.productId() != null) {
      Product product =
          products
              .findById(request.productId())
              .orElseThrow(
                  () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown_product"));
      if (request.quantity() > MAX_LINES) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cart_full");
      }
      String material = product.getMaterial().name(); // catalog products have a fixed material
      List<StoredItem> units = new ArrayList<>();
      for (int i = 0; i < request.quantity(); i++) {
        long seed = random.nextLong(RefIds.MAX_SEED + 1); // a ref ID holds an unsigned 32-bit seed
        CustomPuzzleRequest.Choice choice = product.choice(seed);
        int pieces = puzzles.generate(choice.spec()).pieceCount();
        units.add(
            new StoredItem(
                key("product:" + product.getId() + ":" + seed),
                product.getId(),
                material,
                json.writeValueAsString(choice.canonical(seed)),
                pieces,
                1));
      }
      return units;
    }
    if (request.customPuzzle() != null) {
      Material material = parseMaterial(request.material());
      CustomPuzzleRequest.Choice choice = request.customPuzzle().resolve();
      if (choice.nonDeterministic()) {
        throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST, "custom puzzles must use the seed shown after generation");
      }
      int pieces = puzzles.generate(choice.spec()).pieceCount();
      String specJson = json.writeValueAsString(choice.canonical(choice.seed()));
      return List.of(
          new StoredItem(
              key("custom:" + specJson + ":" + material.name()),
              null,
              material.name(),
              specJson,
              pieces,
              request.quantity()));
    }
    throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST, "cart item needs a productId or a customPuzzle");
  }

  private CartView.Line toLine(StoredItem item) {
    if (item.productId() != null) {
      return products.findById(item.productId()).map(p -> productLine(item, p)).orElse(null);
    }
    CustomPuzzleRequest.Choice choice =
        json.readValue(item.customSpecJson(), CustomPuzzleRequest.class).resolve();
    Material material = Material.valueOf(item.material());
    int pieces = item.pieceCount();
    return new CartView.Line(
        item.key(),
        "custom",
        null,
        customName(choice, pieces),
        material.name(),
        item.quantity(),
        pricing.priceCents(choice.preset(), choice.difficulty(), material),
        choice.canonical(choice.seed()),
        pieces,
        choice.preset().unitsPerItem(),
        refIds.encode(choice.spec(), material).orElse(null));
  }

  /** A catalog unit: the product name and price, with the puzzle of its own seed. */
  private CartView.Line productLine(StoredItem item, Product p) {
    CustomPuzzleRequest.Choice choice =
        json.readValue(item.customSpecJson(), CustomPuzzleRequest.class).resolve();
    return new CartView.Line(
        item.key(),
        "product",
        p.getId(),
        p.getName(),
        p.getMaterial().name(),
        item.quantity(),
        p.getPriceCents(),
        choice.canonical(choice.seed()),
        item.pieceCount(),
        choice.preset().unitsPerItem(),
        refIds.encode(choice.spec(), p.getMaterial()).orElse(null));
  }

  /**
   * The line name, for example "Square Large puzzle 240x240mm, Hard, 36 pieces" or "Coaster set of
   * 2, 120mm round, Expert, 19 pieces".
   */
  public static String customName(CustomPuzzleRequest.Choice choice, int pieces) {
    PuzzlePreset preset = choice.preset();
    PuzzleSpec spec = choice.spec();
    String level = title(choice.difficulty().name());
    if (preset.shape() == PuzzlePreset.Shape.COASTER) {
      return "Coaster set of "
          + preset.unitsPerItem()
          + ", "
          + Math.round(spec.widthMm())
          + "mm round, "
          + level
          + ", "
          + pieces
          + " pieces";
    }
    return title(preset.shape().name())
        + " "
        + title(preset.size().name())
        + " puzzle "
        + Math.round(spec.widthMm())
        + "x"
        + Math.round(spec.heightMm())
        + "mm, "
        + level
        + ", "
        + pieces
        + " pieces";
  }

  private static String title(String name) {
    return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
  }

  public static Material parseMaterial(String material) {
    try {
      return Material.valueOf(material);
    } catch (RuntimeException e) {
      // don't reflect the raw user-supplied value back in the response
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown_material");
    }
  }

  static String key(String canonical) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest, 0, 16);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
