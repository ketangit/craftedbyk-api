package com.craftedbyk.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Per-client request budgets per minute, and a cap on how many clients are tracked. */
@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(
    int heavyPerMinute, int generalPerMinute, int maxTrackedClients) {}
