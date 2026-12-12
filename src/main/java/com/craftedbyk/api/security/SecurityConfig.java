package com.craftedbyk.api.security;

import com.craftedbyk.api.config.RateLimitFilter;
import com.craftedbyk.api.config.RateLimitProperties;
import com.craftedbyk.api.config.SecurityHeadersFilter;
import com.craftedbyk.api.ops.OpsAccess;
import com.craftedbyk.api.session.SessionCookieFilter;
import com.craftedbyk.api.session.SessionProperties;
import com.craftedbyk.api.session.SessionService;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.client.RestClient;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * Spring Security for the API (PLAN.md sec 5.2).
 *
 * <ul>
 *   <li>Spring's own session is stateless (no {@code JSESSIONID}); the app's cookie session (sec
 *       5.6) is the only session. No form login, basic auth or logout.
 *   <li>CSRF double-submit: cookie {@code __Host-XSRF-TOKEN} must equal header {@code X-XSRF-TOKEN}
 *       on every non-GET request.
 *   <li>CORS with an exact origin regex; credentials only for the configured origins (sec 5.1).
 *   <li>Endpoints follow the sec 3.2 table (Milestone 1: no checkout or webhook); everything else
 *       is denied. The laser-operator endpoints {@code /api/ops/**} need an operator session
 *       ({@link OpsAccess}); without one they answer 401 {@code ops_sign_in}.
 *   <li>Filter order: CORS, CSRF, session cookie, rate limit, Turnstile. The custom filters are
 *       constructed here, not declared as beans, so the servlet container doesn't register them a
 *       second time.
 * </ul>
 */
@Configuration
@EnableConfigurationProperties({
  CorsProperties.class,
  TurnstileProperties.class,
  SessionProperties.class,
  RateLimitProperties.class
})
public class SecurityConfig {

  public static final String CSRF_COOKIE = "__Host-XSRF-TOKEN";
  public static final String CSRF_HEADER = "X-XSRF-TOKEN";

  /**
   * No users: the API has no login in M1. Declaring an empty store stops Spring Boot from creating
   * a default user and logging its generated password.
   */
  @Bean
  UserDetailsService noUsers() {
    return new InMemoryUserDetailsManager();
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  RestClient turnstileRestClient(RestClient.Builder builder, TurnstileProperties props) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(props.timeout());
    factory.setReadTimeout(props.timeout());
    return builder.clone().requestFactory(factory).build();
  }

  @Bean
  CorsConfigurationSource corsConfigurationSource(CorsProperties props) {
    Pattern pattern = Pattern.compile(props.allowedOriginRegex());
    Set<String> extra = new LinkedHashSet<>(props.extraOrigins());
    Set<String> credentialed = Set.copyOf(props.credentialedOrigins());
    CorsConfiguration withCredentials = new RegexCorsConfiguration(pattern, extra, true);
    CorsConfiguration withoutCredentials = new RegexCorsConfiguration(pattern, extra, false);
    return request -> {
      String origin = request.getHeader("Origin");
      return origin != null && credentialed.contains(origin) ? withCredentials : withoutCredentials;
    };
  }

  static CookieCsrfTokenRepository csrfTokenRepository() {
    CookieCsrfTokenRepository repo = CookieCsrfTokenRepository.withHttpOnlyFalse();
    repo.setCookieName(CSRF_COOKIE);
    repo.setHeaderName(CSRF_HEADER);
    repo.setCookiePath("/");
    repo.setCookieCustomizer(c -> c.secure(true).sameSite("Strict").path("/"));
    return repo;
  }

  @Bean
  SecurityFilterChain apiSecurity(
      HttpSecurity http,
      CorsConfigurationSource cors,
      CorsProperties corsProps,
      SessionService sessions,
      SessionProperties sessionProps,
      RateLimitProperties rateLimitProps,
      TurnstileVerificationService turnstile,
      OpsAccess opsAccess)
      throws Exception {
    ClientIpResolver ipResolver = new ClientIpResolver();
    SessionCookieFilter sessionFilter =
        new SessionCookieFilter(
            sessions, sessionProps, Set.copyOf(corsProps.credentialedOrigins()));
    RateLimitFilter rateLimitFilter = new RateLimitFilter(ipResolver, rateLimitProps);
    TurnstileFilter turnstileFilter = new TurnstileFilter(turnstile, ipResolver);

    http.cors(c -> c.configurationSource(cors))
        .csrf(c ->
            c.csrfTokenRepository(csrfTokenRepository())
                // plain double-submit: the SPA reads the raw cookie value
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .headers(h -> h.frameOptions(f -> f.deny()))
        .authorizeHttpRequests(a ->
            a.requestMatchers(HttpMethod.GET, "/api/products", "/api/products/*")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/session", "/api/cart", "/api/orders/*")
                .permitAll()
                .requestMatchers(HttpMethod.PUT, "/api/cart/items")
                .permitAll()
                .requestMatchers(HttpMethod.PATCH, "/api/cart/items/*")
                .permitAll()
                .requestMatchers(HttpMethod.DELETE, "/api/cart/items/*", "/api/cart")
                .permitAll()
                .requestMatchers(HttpMethod.POST, "/api/puzzle/generate", "/api/orders")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/puzzle/preview/*", "/api/puzzle/ref/*")
                .permitAll()
                .requestMatchers(HttpMethod.GET, "/api/ops/login", "/api/ops/callback")
                .permitAll()
                .requestMatchers(
                    HttpMethod.GET, "/api/ops/orders/*", "/api/ops/ref/*", "/api/ops/me")
                .access(opsAccess)
                .requestMatchers(
                    HttpMethod.POST,
                    "/api/ops/puzzle.svg",
                    "/api/ops/puzzle/geometry",
                    "/api/ops/logout")
                .access(opsAccess)
                .requestMatchers(HttpMethod.GET, "/api/actuator/health", "/api/actuator/health/**")
                .permitAll()
                .requestMatchers("/error")
                .permitAll()
                .anyRequest()
                .denyAll())
        .exceptionHandling(e ->
            e.authenticationEntryPoint(
                    (req, res, ex) -> {
                      // Operator endpoints without a valid session: the /ops page shows "Sign in".
                      if (req.getRequestURI().startsWith("/api/ops/")) {
                        JsonErrors.write(res, 401, "ops_sign_in");
                      } else {
                        JsonErrors.write(res, 403, "forbidden");
                      }
                    })
                .accessDeniedHandler((req, res, ex) ->
                    JsonErrors.write(res, 403, ex instanceof CsrfException ? "csrf" : "forbidden")))
        .addFilterBefore(new SecurityHeadersFilter(), CorsFilter.class)
        .addFilterAfter(sessionFilter, CsrfFilter.class)
        .addFilterAfter(rateLimitFilter, SessionCookieFilter.class)
        .addFilterAfter(turnstileFilter, RateLimitFilter.class);
    return http.build();
  }
}
