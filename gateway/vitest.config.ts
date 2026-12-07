import { defineConfig } from "vitest/config";

// Unit tests run in Node with injected fakes for fetch, the cache and the clock.
// Node 24 provides Web Crypto, fetch, Request/Response and Headers, the APIs the Worker uses.
export default defineConfig({
  test: {
    environment: "node",
    include: ["test/**/*.test.ts"],
  },
});
