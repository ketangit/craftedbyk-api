package com.craftedbyk.api.ops;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
@EnableConfigurationProperties(OpsProperties.class)
public class OpsConfig {

  @Bean
  OpsAccess opsAccess(OpsProperties props, Environment env) {
    return OpsAccess.create(props, env.matchesProfiles("local"));
  }
}
