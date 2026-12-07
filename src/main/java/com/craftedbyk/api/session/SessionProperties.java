package com.craftedbyk.api.session;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Cookie-session lifetimes (PLAN.md sec 5.6). */
@ConfigurationProperties("app.session")
public record SessionProperties(
    Duration idleTimeout, Duration absoluteTimeout, Duration touchInterval, int purgeBatchSize) {}
