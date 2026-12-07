package com.craftedbyk.api.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;

/** The {@code local} profile adds http://localhost:3000 (with credentials) for the dev server. */
@ActiveProfiles("local")
class LocalProfileTest extends ApiTestBase {

  @Test
  void localDevServerIsAllowedWithCredentials() throws Exception {
    new TestBrowser(context)
        .origin("http://localhost:3000")
        .perform(get("/api/products"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
        .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
  }
}
