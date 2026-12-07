package com.craftedbyk.api.shop;

import com.craftedbyk.api.session.SessionContext;
import com.craftedbyk.api.session.SessionCookies;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Orders (PLAN.md sec 3.2, 5.6). Checkout is a mock in Milestone 1: orders stay PENDING_PAYMENT.
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

  private final OrderService orderService;
  private final OrderRepository orders;

  public OrderController(OrderService orderService, OrderRepository orders) {
    this.orderService = orderService;
    this.orders = orders;
  }

  /** Customer details only; the items come from the session cart. */
  public record OrderRequest(
      @NotBlank @Size(max = 200) String customerName,
      @NotBlank @Email @Size(max = 320) String email,
      @NotBlank @Size(max = 500) String addressLine,
      @NotBlank @Size(max = 200) String city,
      @NotBlank @Size(max = 32) String postalCode,
      @NotBlank @Size(max = 64) String country) {}

  public record OrderConfirmation(String orderRef, String status, long totalCents, int itemCount) {}

  /** What anyone holding the ref may see. */
  public record OrderStatusView(String orderRef, String status) {}

  public record OrderItemView(String name, String material, int quantity, long unitPriceCents) {}

  /** Full details, only for the session that placed the order. */
  public record OrderView(
      String orderRef,
      String status,
      Instant createdAt,
      String customerName,
      String email,
      String addressLine,
      String city,
      String postalCode,
      String country,
      long totalCents,
      List<OrderItemView> items) {}

  @PostMapping
  public ResponseEntity<OrderConfirmation> create(
      @Valid @RequestBody OrderRequest body, HttpServletRequest request) {
    CustomerOrder order =
        orderService.place(
            SessionContext.of(request),
            new OrderService.CustomerDetails(
                body.customerName(),
                body.email(),
                body.addressLine(),
                body.city(),
                body.postalCode(),
                body.country()),
            Storefront.fromOrigin(request.getHeader(HttpHeaders.ORIGIN)));
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, SessionCookies.NO_STORE)
        .body(
            new OrderConfirmation(
                order.getPublicRef(),
                order.getStatus(),
                order.getTotalCents(),
                order.getItems().size()));
  }

  @GetMapping("/{ref}")
  public ResponseEntity<Object> get(@PathVariable String ref, HttpServletRequest request) {
    if (!CustomerOrder.isWellFormedRef(ref)) {
      throw notFound();
    }
    CustomerOrder order = orders.findByPublicRef(ref).orElseThrow(OrderController::notFound);
    boolean owner = SessionContext.of(request).current().map(order::isOwnedBy).orElse(false);
    Object body =
        owner ? fullView(order) : new OrderStatusView(order.getPublicRef(), order.getStatus());
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, SessionCookies.NO_STORE)
        .body(body);
  }

  private static OrderView fullView(CustomerOrder o) {
    return new OrderView(
        o.getPublicRef(),
        o.getStatus(),
        o.getCreatedAt(),
        o.getCustomerName(),
        o.getEmail(),
        o.getAddressLine(),
        o.getCity(),
        o.getPostalCode(),
        o.getCountry(),
        o.getTotalCents(),
        o.getItems().stream()
            .map(i ->
                new OrderItemView(
                    i.getName(), i.getMaterial(), i.getQuantity(), i.getUnitPriceCents()))
            .toList());
  }

  private static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "order_not_found");
  }
}
