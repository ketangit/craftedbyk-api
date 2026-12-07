package com.craftedbyk.api.session;

import java.time.Instant;

/** A stored session. {@code idHash} is SHA-256 of the cookie value; the raw value is never kept. */
public record WebSession(byte[] idHash, Instant createdAt, Instant lastSeenAt, Instant expiresAt) {}
