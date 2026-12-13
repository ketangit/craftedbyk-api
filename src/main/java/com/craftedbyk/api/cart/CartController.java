package com.craftedbyk.api.cart;

import com.craftedbyk.api.session.SessionContext;
import com.craftedbyk.api.session.SessionCookies;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Server cart (PLAN.md sec 5.6). Reads never create a session; the first {@code PUT} does. Every
 * response is {@code Cache-Control: private, no-store}.
 */
@RestController
@RequestMapping("/api/cart")
public class CartController {

  private final CartService cart;

  public CartController(CartService cart) {
    this.cart = cart;
  }

  public record QuantityRequest(@Min(0) @Max(50) int quantity) {}

  @GetMapping
  public ResponseEntity<CartView> get(HttpServletRequest request) {
    return ok(cart.view(SessionContext.of(request).current()));
  }

  @PutMapping("/items")
  public ResponseEntity<CartView> put(
      @Valid @RequestBody CartItemRequest body, HttpServletRequest request) {
    SessionContext session = SessionContext.of(request);
    // validate before creating a session, so a bad request leaves no cookie behind
    List<CartService.StoredItem> items = cart.resolve(body);
    cart.put(session.getOrCreate(), items);
    return ok(cart.view(session.current()));
  }

  @PatchMapping("/items/{key}")
  public ResponseEntity<CartView> setQuantity(
      @PathVariable String key,
      @Valid @RequestBody QuantityRequest body,
      HttpServletRequest request) {
    SessionContext session = SessionContext.of(request);
    byte[] hash = session.current().orElseThrow(CartController::notFound);
    if (!CartService.isWellFormedKey(key) || !cart.setQuantity(hash, key, body.quantity())) {
      throw notFound();
    }
    return ok(cart.view(session.current()));
  }

  @DeleteMapping("/items/{key}")
  public ResponseEntity<CartView> remove(@PathVariable String key, HttpServletRequest request) {
    SessionContext session = SessionContext.of(request);
    byte[] hash = session.current().orElseThrow(CartController::notFound);
    if (!CartService.isWellFormedKey(key) || !cart.remove(hash, key)) {
      throw notFound();
    }
    return ok(cart.view(session.current()));
  }

  @DeleteMapping
  public ResponseEntity<CartView> clear(HttpServletRequest request) {
    SessionContext session = SessionContext.of(request);
    session.current().ifPresent(cart::clear);
    return ok(CartView.EMPTY);
  }

  private static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "cart_item_not_found");
  }

  private static ResponseEntity<CartView> ok(CartView view) {
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, SessionCookies.NO_STORE)
        .body(view);
  }
}
