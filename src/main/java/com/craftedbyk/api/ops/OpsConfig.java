package com.craftedbyk.api.ops;

import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(OpsProperties.class)
public class OpsConfig {

  @Bean
  OpsAccess opsAccess(OpsProperties props, Environment env, Clock clock) {
    return OpsAccess.create(props, env.matchesProfiles("local"), clock);
  }

  /** Google's keys are fetched on the first sign-in, not at start-up. */
  @Bean
  OpsGoogle opsGoogle(OpsProperties props, RestClient.Builder builder) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofSeconds(5));
    factory.setReadTimeout(Duration.ofSeconds(5));
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withJwkSetUri(props.googleJwksUri())
            .jwsAlgorithm(SignatureAlgorithm.RS256)
            .build();
    decoder.setJwtValidator(JwtValidators.createDefault());
    return new OpsGoogle(props, builder.clone().requestFactory(factory).build(), decoder);
  }
}
