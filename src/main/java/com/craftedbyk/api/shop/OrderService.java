package com.craftedbyk.api.shop;

import com.craftedbyk.api.cart.CartService;
import com.craftedbyk.api.puzzle.api.PuzzleRequest;
import com.craftedbyk.api.puzzle.generator.PuzzleSpec;
import com.craftedbyk.api.puzzle.preset.CustomPuzzleRequest;
import com.craftedbyk.api.puzzle.service.GeneratedPuzzle;
import com.craftedbyk.api.puzzle.service.PricingService;
import com.craftedbyk.api.puzzle.service.PuzzleService;
import com.craftedbyk.api.session.SessionContext;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Places orders from the session cart (mock checkout: no payment provider in Milestone 1). Prices
 * are recomputed from the catalog and the generator; nothing the client sends is trusted. Placing
 * an order rotates the session (PLAN.md sec 5.6), which also empties the cart.
 */
@Service
public class OrderService {

  private final CartService cart;
  private final ProductRepository products;
  private final OrderRepository orders;
  private final PuzzleService puzzles;
  private final PricingService pricing;
  private final ObjectMapper json;

  public OrderService(
      CartService cart,
      ProductRepository products,
      OrderRepository orders,
      PuzzleService puzzles,
      PricingService pricing,
      ObjectMapper json) {
    this.cart = cart;
    this.products = products;
    this.orders = orders;
    this.puzzles = puzzles;
    this.pricing = pricing;
    this.json = json;
  }

  public record CustomerDetails(
      String customerName,
      String email,
      String addressLine,
      String city,
      String postalCode,
      String country) {}

  @Transactional
  public CustomerOrder place(
      SessionContext session, CustomerDetails details, Storefront storefront) {
    byte[] sessionHash =
        session
            .current()
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.FORBIDDEN, "session_required"));
    List<CartService.StoredItem> items = cart.items(sessionHash);
    if (items.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "cart_empty");
    }
    CustomerOrder order =
        new CustomerOrder(
            storefront,
            details.customerName(),
            details.email(),
            details.addressLine(),
            details.city(),
            details.postalCode(),
            details.country());
    long total = 0;
    for (CartService.StoredItem item : items) {
      OrderItem entity = toOrderItem(item);
      order.addItem(entity);
      total += entity.getUnitPriceCents() * entity.getQuantity();
    }
    order.setTotalCents(total);
    // New session ID; the old row and its cart are deleted. The order belongs to the new session.
    order.setOwnerSessionHash(session.rotate());
    return orders.save(order);
  }

  private OrderItem toOrderItem(CartService.StoredItem item) {
    if (item.productId() != null) {
      Product product =
          products
              .findById(item.productId())
              .orElseThrow(
                  () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown_product"));
      // The unit's own seed (PLAN.md section 8.8). The order keeps the resolved spec, so the
      // operator cuts this exact puzzle.
      CustomPuzzleRequest.Choice choice =
          json.readValue(item.customSpecJson(), CustomPuzzleRequest.class).resolve();
      return new OrderItem(
          product.getId(),
          product.getName(),
          product.getMaterial().name(),
          item.quantity(),
          product.getPriceCents(),
          json.writeValueAsString(PuzzleRequest.of(choice.spec())),
          choice.preset().unitsPerItem());
    }
    Material material = CartService.parseMaterial(item.material());
    CustomPuzzleRequest.Choice choice =
        json.readValue(item.customSpecJson(), CustomPuzzleRequest.class).resolve();
    PuzzleSpec spec = choice.spec();
    GeneratedPuzzle puzzle = puzzles.generate(spec); // regenerate: the cached count is display-only
    int pieces = puzzle.pieceCount();
    // The order keeps the resolved spec, so the operator cuts this exact puzzle even if the preset
    // table changes later.
    return new OrderItem(
        null,
        CartService.customName(choice, pieces),
        material.name(),
        item.quantity(),
        pricing.priceCents(choice.preset(), choice.difficulty(), material),
        json.writeValueAsString(PuzzleRequest.of(spec)),
        choice.preset().unitsPerItem());
  }
}
