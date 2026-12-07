package com.craftedbyk.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;

import com.craftedbyk.api.security.TurnstileVerificationService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.context.WebApplicationContext;

/**
 * Full application with the real security filter chain. Turnstile's network call is replaced: only
 * {@link TestBrowser#TURNSTILE_OK} verifies (the filter itself is real).
 */
@SpringBootTest
public abstract class ApiTestBase {

  @Autowired protected WebApplicationContext context;

  @MockitoBean protected TurnstileVerificationService turnstile;

  @BeforeEach
  void acceptTestTurnstileToken() {
    given(turnstile.verify(eq(TestBrowser.TURNSTILE_OK), any())).willReturn(true);
  }

  /** A browser on https://craftedbyk.com that already holds the CSRF cookie. */
  protected TestBrowser browser() throws Exception {
    return new TestBrowser(context).fetchCsrf();
  }
}
