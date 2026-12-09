package com.craftedbyk.api.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.craftedbyk.api.ApiTestBase;
import com.craftedbyk.api.TestBrowser;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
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

  @Test
  void localProfileOpensTheOperatorSvgWithoutAccess() throws Exception {
    new TestBrowser(context)
        .origin("http://localhost:3000")
        .fetchCsrf()
        .perform(
            post("/api/ops/puzzle.svg")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"seed":42,"nonDeterministic":false,"ncols":8,"nrows":8,"tileRadius":6.0,
                     "frame":6.0,"frameCorner":4.0,"minPieceSize":4,"maxPieceSize":12,
                     "shape":"CIRCULAR"}
                    """))
        .andExpect(status().isOk());
  }
}
