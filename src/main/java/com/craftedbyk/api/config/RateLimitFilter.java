package com.craftedbyk.api.config;

import com.craftedbyk.api.security.ClientIpResolver;
import com.craftedbyk.api.security.JsonErrors;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * In-memory, per-client token-bucket rate limiter for {@code /api/**}. CPU-heavy endpoints (puzzle
 * generation, the operator SVG and order lookup, placing an order, adding an item to the cart,
 * which may run the generator) get a tighter budget than reads.
 *
 * <p>Keyed on {@link ClientIpResolver} ({@code X-Client-IP} from the gateway Worker), so one
 * visitor can't exhaust another's budget. With {@code max_instances = 1} in Milestone 1 the
 * in-memory buckets are global. When more clients are tracked than {@code maxTrackedClients}, idle
 * (full) buckets are dropped; if that isn't enough, the map is reset rather than grow without
 * bound.
 *
 * <p>Constructed in {@code SecurityConfig}, not a bean, so it isn't registered twice.
 */
public class RateLimitFilter extends OncePerRequestFilter {

  private static final long WINDOW_NANOS = 60_000_000_000L;

  private final ClientIpResolver ipResolver;
  private final RateLimitProperties props;
  private final LongSupplier nanoClock;
  private final ConcurrentHashMap<String, Bucket> heavyBuckets = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, Bucket> generalBuckets = new ConcurrentHashMap<>();

  public RateLimitFilter(ClientIpResolver ipResolver, RateLimitProperties props) {
    this(ipResolver, props, System::nanoTime);
  }

  RateLimitFilter(ClientIpResolver ipResolver, RateLimitProperties props, LongSupplier nanoClock) {
    this.ipResolver = ipResolver;
    this.props = props;
    this.nanoClock = nanoClock;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getRequestURI().startsWith("/api/");
  }

  static boolean isHeavy(HttpServletRequest request) {
    String path = request.getRequestURI();
    String method = request.getMethod();
    return ("POST".equals(method)
            && (path.startsWith("/api/puzzle/")
                || path.startsWith("/api/ops/")
                || path.equals("/api/orders")))
        || ("GET".equals(method)
            && (path.startsWith("/api/ops/") || path.startsWith("/api/puzzle/")))
        || ("PUT".equals(method) && path.equals("/api/cart/items"));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    boolean heavy = isHeavy(request);
    int capacity = heavy ? props.heavyPerMinute() : props.generalPerMinute();
    ConcurrentHashMap<String, Bucket> buckets = heavy ? heavyBuckets : generalBuckets;
    long now = nanoClock.getAsLong();
    if (buckets.size() >= props.maxTrackedClients()) {
      prune(buckets, capacity, now);
    }
    Bucket bucket =
        buckets.computeIfAbsent(ipResolver.resolve(request), k -> new Bucket(capacity, now));
    if (!bucket.tryConsume(capacity, now)) {
      response.setHeader("Retry-After", "60");
      JsonErrors.write(response, 429, "rate_limited");
      return;
    }
    chain.doFilter(request, response);
  }

  private void prune(ConcurrentHashMap<String, Bucket> buckets, int capacity, long now) {
    buckets.values().removeIf(b -> b.isFull(capacity, now));
    if (buckets.size() >= props.maxTrackedClients()) {
      buckets.clear();
    }
  }

  /** Lazily refilled token bucket; one token per request, refilled over one minute. */
  private static final class Bucket {
    private double tokens;
    private long lastRefillNanos;

    Bucket(int capacity, long now) {
      this.tokens = capacity;
      this.lastRefillNanos = now;
    }

    private void refill(int capacity, long now) {
      double refill = (now - lastRefillNanos) / (double) WINDOW_NANOS * capacity;
      if (refill > 0) {
        tokens = Math.min(capacity, tokens + refill);
        lastRefillNanos = now;
      }
    }

    synchronized boolean tryConsume(int capacity, long now) {
      refill(capacity, now);
      if (tokens >= 1.0) {
        tokens -= 1.0;
        return true;
      }
      return false;
    }

    synchronized boolean isFull(int capacity, long now) {
      refill(capacity, now);
      return tokens >= capacity;
    }
  }
}
