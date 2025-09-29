package org.lotlinx.interview.handlers;

import io.vertx.core.json.JsonObject;

public class CacheEntry {
  private final JsonObject data;
  private final long timestamp;

  public CacheEntry(JsonObject data) {
    this.data = data;
    this.timestamp = System.currentTimeMillis();
  }

  public JsonObject getData() {
    return data;
  }

  public boolean isExpired(long ttlMillis) {
    return (System.currentTimeMillis() - this.timestamp) > ttlMillis;
  }
}
