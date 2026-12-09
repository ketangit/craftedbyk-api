package com.craftedbyk.api.ops;

import com.craftedbyk.api.puzzle.api.PuzzleRequest;
import com.craftedbyk.api.puzzle.generator.PanelShape;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.generator.TileShape;
import com.craftedbyk.api.puzzle.ref.RefCode;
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
 * Laser-operator endpoints. {@link OpsAccess} protects them (Cloudflare Access). The operator
 * enters an order number and gets one LightBurn-ready SVG for each puzzle ({@link OpsSvgRenderer}).
 */
@RestController
@RequestMapping("/api/ops")
public class OpsController {

  private final OrderRepository orders;
  private final ProductRepository products;
  private final PuzzleService puzzles;
  private final OpsProperties props;
  private final ObjectMapper json;

  public OpsController(
      OrderRepository orders,
      ProductRepository products,
      PuzzleService puzzles,
      OpsProperties props,
      ObjectMapper json) {
    this.orders = orders;
    this.products = products;
    this.puzzles = puzzles;
    this.props = props;
    this.json = json;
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

  public record OpsLine(
      String name, String material, int quantity, Params params, String refId, String refUrl) {}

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
              String refId = RefCode.encode(spec);
              return new OpsLine(
                  item.getName(),
                  item.getMaterial(),
                  item.getQuantity(),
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

  /** One LightBurn-ready SVG: colored pieces, the mirrored QR code of the ref link, cut lines. */
  @PostMapping("/puzzle.svg")
  public ResponseEntity<String> svg(@Valid @RequestBody PuzzleRequest request) {
    PuzzleSpec spec = request.toSpec();
    if (spec.nonDeterministic) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "seed_required");
    }
    String refId = RefCode.encode(spec);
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
