package com.craftedbyk.api.shop;

import java.time.Duration;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Catalog reads: no session, no cookies, publicly cacheable (PLAN.md sec 5.6, Caching). */
@RestController
@RequestMapping("/api/products")
public class ShopController {

  private static final CacheControl CATALOG_CACHE =
      CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic();

  private final ProductRepository products;

  public ShopController(ProductRepository products) {
    this.products = products;
  }

  @GetMapping
  public ResponseEntity<List<Product>> listProducts() {
    return ResponseEntity.ok().cacheControl(CATALOG_CACHE).body(products.findAll());
  }

  @GetMapping("/{id}")
  public ResponseEntity<Product> getProduct(@PathVariable Long id) {
    Product product =
        products
            .findById(id)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "product_not_found"));
    return ResponseEntity.ok().cacheControl(CATALOG_CACHE).body(product);
  }
}
