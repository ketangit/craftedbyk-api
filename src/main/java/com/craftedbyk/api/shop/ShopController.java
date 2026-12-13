package com.craftedbyk.api.shop;

import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.ref.RefIds;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Catalog reads: no session, no cookies, publicly cacheable (PLAN.md sec 5.6, Caching). Each
 * product has the ref ID of its preview PNG, so the website never sends generator parameters.
 */
@RestController
@RequestMapping("/api/products")
public class ShopController {

  private static final CacheControl CATALOG_CACHE =
      CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic();

  private final ProductRepository products;
  private final PuzzleService puzzles;
  private final RefIds refIds;

  /** The generated part of each view. The catalog changes only with a migration (and a restart). */
  private final Map<Long, Generated> generated = new ConcurrentHashMap<>();

  private record Generated(double widthMm, double heightMm, int pieceCount, String refId) {}

  public ShopController(ProductRepository products, PuzzleService puzzles, RefIds refIds) {
    this.products = products;
    this.puzzles = puzzles;
    this.refIds = refIds;
  }

  @GetMapping
  public ResponseEntity<List<ProductView>> listProducts() {
    return ResponseEntity.ok()
        .cacheControl(CATALOG_CACHE)
        .body(products.findAll().stream().map(this::view).toList());
  }

  @GetMapping("/{id}")
  public ResponseEntity<ProductView> getProduct(@PathVariable Long id) {
    Product product =
        products
            .findById(id)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "product_not_found"));
    return ResponseEntity.ok().cacheControl(CATALOG_CACHE).body(view(product));
  }

  private ProductView view(Product p) {
    PuzzleSpec spec = p.toSpec();
    Generated g =
        generated.computeIfAbsent(
            p.getId(),
            k -> {
              GeneratedPuzzle puzzle = puzzles.generate(spec);
              return new Generated(
                  spec.widthMm(),
                  spec.heightMm(),
                  puzzle.pieceCount(),
                  refIds.encode(spec, p.getMaterial()).orElse(null));
            });
    return new ProductView(
        p.getId(),
        p.getSlug(),
        p.getName(),
        p.getDescription(),
        p.getMaterial(),
        p.getPriceCents(),
        g.widthMm(),
        g.heightMm(),
        g.pieceCount(),
        p.preset().unitsPerItem(),
        g.refId());
  }
}
