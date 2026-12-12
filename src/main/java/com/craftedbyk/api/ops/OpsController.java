package com.craftedbyk.api.ops;

import com.craftedbyk.api.puzzle.api.PuzzleRequest;
import com.craftedbyk.api.puzzle.generator.CircleFractalJigsaw;
import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.shop.CustomerOrder;
import com.craftedbyk.api.shop.OrderItem;
import com.craftedbyk.api.shop.OrderRepository;
import com.craftedbyk.api.shop.Product;
import com.craftedbyk.api.shop.ProductRepository;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Laser-operator endpoints. {@link OpsAccess} protects them (Google sign-in, {@link
 * OpsLoginController}). The operator enters an order number and gets one LightBurn-ready SVG for
 * each puzzle ({@link OpsSvgRenderer}).
 */
@RestController
@RequestMapping("/api/ops")
public class OpsController {

  private final OrderRepository orders;
  private final ProductRepository products;
  private final PuzzleService puzzles;
  private final OpsProperties props;
  private final ObjectMapper json;
  private final RefIds refIds;

  public OpsController(
      OrderRepository orders,
      ProductRepository products,
      PuzzleService puzzles,
      OpsProperties props,
      ObjectMapper json,
      RefIds refIds) {
    this.orders = orders;
    this.products = products;
    this.puzzles = puzzles;
    this.props = props;
    this.json = json;
    this.refIds = refIds;
  }

  /** Generator parameters in the shape of the website's {@code PuzzleParams}. */
  public record Params(
      double seed,
      boolean nonDeterministic,
      int ncols,
      int nrows,
      double tileRadius,
      double frame,
      double frameCorner,
      int minPieceSize,
      int maxPieceSize,
      TileShape shape,
      PanelShape panelShape,
      double panelDiameter) {

    static Params of(PuzzleSpec s) {
      return new Params(
          s.seed,
          false,
          s.ncols,
          s.nrows,
          s.tileRadius,
          s.frame,
          s.frameCorner,
          s.minPieceSize,
          s.maxPieceSize,
          s.shape,
          s.panelShape,
          s.panelDiameter);
    }
  }

  /**
   * One order line. {@code unitsPerItem} is 2 for the coaster set: cut the file {@code quantity x
   * unitsPerItem} times.
   */
  public record OpsLine(
      String name,
      String material,
      int quantity,
      int unitsPerItem,
      Params params,
      String refId,
      String refUrl) {}

  /** What the operator needs to cut. No email or postal address. */
  public record OpsOrder(
      String orderRef,
      String status,
      Instant createdAt,
      String customerName,
      List<OpsLine> items) {}

  @GetMapping("/orders/{ref}")
  public ResponseEntity<OpsOrder> order(@PathVariable String ref) {
    if (!CustomerOrder.isWellFormedRef(ref)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "order_not_found");
    }
    CustomerOrder order =
        orders
            .findByPublicRef(ref)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "order_not_found"));
    List<OpsLine> lines =
        order.getItems().stream()
            .map(item -> {
              PuzzleSpec spec = specOf(item);
              String refId = refIds.encode(spec);
              return new OpsLine(
                  item.getName(),
                  item.getMaterial(),
                  item.getQuantity(),
                  item.getUnitsPerItem(),
                  Params.of(spec),
                  refId,
                  props.refBaseUrl() + refId);
            })
            .toList();
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
        .body(
            new OpsOrder(
                order.getPublicRef(),
                order.getStatus(),
                order.getCreatedAt(),
                order.getCustomerName(),
                lines));
  }

  /** The parameters of a ref ID. The browser cannot read a v2 ID, so {@code /ops} asks here. */
  public record OpsRef(String refId, String refUrl, Params params) {}

  @GetMapping("/ref/{refId}")
  public ResponseEntity<OpsRef> ref(@PathVariable String refId) {
    PuzzleSpec spec =
        refIds
            .decode(refId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "ref_not_found"));
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
        .body(new OpsRef(refId, props.refBaseUrl() + refId, Params.of(spec)));
  }

  /**
   * Piece and frame paths for the operator preview, with the colors (the palette is only in the
   * API). Customers get only the watermarked PNG.
   */
  public record OpsGeometry(
      String refId,
      String refUrl,
      double widthMm,
      double heightMm,
      int pieceCount,
      List<String> piecePaths,
      List<String> pieceColors,
      String framePath,
      String frameColor) {}

  @PostMapping("/puzzle/geometry")
  public ResponseEntity<OpsGeometry> geometry(@Valid @RequestBody PuzzleRequest request) {
    PuzzleSpec spec = request.toSpec();
    if (spec.nonDeterministic) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "seed_required");
    }
    GeneratedPuzzle puzzle = puzzles.generate(spec);
    String refId = refIds.encode(spec);
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
        .body(
            new OpsGeometry(
                refId,
                props.refBaseUrl() + refId,
                spec.widthMm(),
                spec.heightMm(),
                puzzle.pieceCount(),
                puzzle.piecePaths(),
                puzzle.pieceColors(),
                puzzle.framePath(),
                CircleFractalJigsaw.BARK_BROWN));
  }

  /** One LightBurn-ready SVG: bottom part (outline, QR code, K mark, wordmark) and the puzzle. */
  @PostMapping("/puzzle.svg")
  public ResponseEntity<String> svg(@Valid @RequestBody PuzzleRequest request) {
    PuzzleSpec spec = request.toSpec();
    if (spec.nonDeterministic) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "seed_required");
    }
    String refId = refIds.encode(spec);
    GeneratedPuzzle puzzle = puzzles.generate(spec);
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"craftedbyk-" + refId + ".svg\"")
        .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
        .contentType(MediaType.valueOf("image/svg+xml"))
        .body(OpsSvgRenderer.render(puzzle, props.refBaseUrl() + refId));
  }

  private PuzzleSpec specOf(OrderItem item) {
    if (item.getCustomSpecJson() != null) {
      return json.readValue(item.getCustomSpecJson(), PuzzleRequest.class).toSpec();
    }
    Product p =
        products
            .findById(item.getProductId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "unknown_product"));
    return new PuzzleSpec(
        p.getSeed(),
        false,
        p.getNcols(),
        p.getNrows(),
        p.getTileRadius(),
        p.getFrame(),
        p.getFrameCorner(),
        p.getMinPieceSize(),
        p.getMaxPieceSize(),
        TileShape.valueOf(p.getShape()));
  }
}
