package com.craftedbyk.api.shop;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Pattern;

@Entity
@Table(name = "orders")
public class CustomerOrder {

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final Pattern REF_FORMAT = Pattern.compile("^[A-Za-z0-9_-]{22}$");

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /**
   * Unguessable public handle (128 random bits, base64url). The sequential {@code id} is never
   * exposed. Holding the ref only reveals the status; full details need the owning session.
   */
  @Column(unique = true, nullable = false, updatable = false)
  private String publicRef;

  @Enumerated(EnumType.STRING)
  private Storefront storefront;

  /** SHA-256 of the session that placed the order (the post-rotation session). */
  private byte[] ownerSessionHash;

  private Instant createdAt;
  private String customerName;
  private String email;
  private String addressLine;
  private String city;
  private String postalCode;
  private String country;
  private String status;
  private long totalCents;

  @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
  @JoinColumn(name = "order_id", nullable = false)
  @OrderBy("id")
  private List<OrderItem> items = new ArrayList<>();

  protected CustomerOrder() {}

  public CustomerOrder(
      Storefront storefront,
      String customerName,
      String email,
      String addressLine,
      String city,
      String postalCode,
      String country) {
    this.publicRef = newRef();
    this.storefront = storefront;
    this.createdAt = Instant.now();
    this.customerName = customerName;
    this.email = email;
    this.addressLine = addressLine;
    this.city = city;
    this.postalCode = postalCode;
    this.country = country;
    // No payment provider in M1: an order starts unpaid and must NOT be auto-fulfilled. A real
    // payment integration calls markPaid() only after confirming payment (verified webhook, M2).
    this.status = "PENDING_PAYMENT";
  }

  static String newRef() {
    byte[] bytes = new byte[16];
    RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  /** Cheap format check before touching the database. */
  public static boolean isWellFormedRef(String ref) {
    return ref != null && REF_FORMAT.matcher(ref).matches();
  }

  /** Transition to PAID. Call only after a payment provider confirms payment. */
  public void markPaid() {
    this.status = "PAID";
  }

  public void addItem(OrderItem item) {
    items.add(item);
  }

  public void setTotalCents(long totalCents) {
    this.totalCents = totalCents;
  }

  public void setOwnerSessionHash(byte[] ownerSessionHash) {
    this.ownerSessionHash = ownerSessionHash == null ? null : ownerSessionHash.clone();
  }

  /** Constant-time comparison with a session hash; false when either is missing. */
  public boolean isOwnedBy(byte[] sessionHash) {
    return ownerSessionHash != null
        && sessionHash != null
        && MessageDigest.isEqual(ownerSessionHash, sessionHash);
  }

  public String getPublicRef() {
    return publicRef;
  }

  public Storefront getStorefront() {
    return storefront;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public String getCustomerName() {
    return customerName;
  }

  public String getEmail() {
    return email;
  }

  public String getAddressLine() {
    return addressLine;
  }

  public String getCity() {
    return city;
  }

  public String getPostalCode() {
    return postalCode;
  }

  public String getCountry() {
    return country;
  }

  public String getStatus() {
    return status;
  }

  public long getTotalCents() {
    return totalCents;
  }

  public List<OrderItem> getItems() {
    return items;
  }
}
