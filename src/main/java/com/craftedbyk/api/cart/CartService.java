package com.craftedbyk.api.cart;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import com.craftedbyk.api.puzzle.preset.PuzzlePreset;
import com.craftedbyk.api.puzzle.service.PricingService;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.shop.Material;
import com.craftedbyk.api.shop.Product;
import com.craftedbyk.api.shop.ProductRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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
  private final Clock clock;

  public CartService(
      JdbcClient jdbc,
      ProductRepository products,
      PuzzleService puzzles,
      PricingService pricing,
      ObjectMapper json,
      Clock clock) {
    this.jdbc = jdbc;
    this.products = products;
    this.puzzles = puzzles;
    this.pricing = pricing;
    this.json = json;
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

  /** Adds an item, or sets its quantity if the same item is already in the cart. */
  @Transactional
  public void put(byte[] sessionHash, StoredItem item) {
    int updated =
        jdbc.sql("update cart_item set quantity = ? where session_id_hash = ? and item_key = ?")
            .param(item.quantity())
            .param(sessionHash)
            .param(item.key())
            .update();
    if (updated > 0) {
      return;
    }
    int lines =
        jdbc.sql("select count(*) from cart_item where session_id_hash = ?")
            .param(sessionHash)
            .query(Integer.class)
            .single();
    if (lines >= MAX_LINES) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cart_full");
    }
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

  /** Sets a line's quantity (0 removes it). Returns false if the line doesn't exist. */
  @Transactional
  public boolean setQuantity(byte[] sessionHash, String key, int quantity) {
    if (quantity <= 0) {
      return remove(sessionHash, key);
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
   * Turns a request into a validated row: the product exists, or the custom spec is valid and
   * seeded (this runs the generator once to count pieces).
   */
  public StoredItem resolve(CartItemRequest request) {
    if (request.productId() != null) {
      Product product =
          products
              .findById(request.productId())
              .orElseThrow(
                  () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown_product"));
      String material = product.getMaterial().name(); // catalog products have a fixed material
      return new StoredItem(
          key("product:" + product.getId()),
          product.getId(),
          material,
          null,
          null,
          request.quantity());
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
      return new StoredItem(
          key("custom:" + specJson + ":" + material.name()),
          null,
          material.name(),
          specJson,
          pieces,
          request.quantity());
    }
    throw new ResponseStatusException(
        HttpStatus.BAD_REQUEST, "cart item needs a productId or a customPuzzle");
  }

  private CartView.Line toLine(StoredItem item) {
    if (item.productId() != null) {
      return products
          .findById(item.productId())
          .map(p ->
              new CartView.Line(
                  item.key(),
                  "product",
                  p.getId(),
                  p.getName(),
                  p.getMaterial().name(),
                  item.quantity(),
                  p.getPriceCents(),
                  null,
                  null,
                  1))
          .orElse(null);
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
        choice.preset().unitsPerItem());
  }

  /**
   * The line name, for example "Square Large puzzle 242x242mm, Hard, 36 pieces" or "Coaster set of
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
