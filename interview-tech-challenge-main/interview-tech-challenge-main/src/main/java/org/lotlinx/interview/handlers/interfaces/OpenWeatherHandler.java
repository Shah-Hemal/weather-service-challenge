package org.lotlinx.interview.handlers.interfaces;

import io.vertx.core.Future;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;

public interface OpenWeatherHandler {
  /**
   * Fetches the current weather for given longitude and latitude of a city.
   *
   * @param lat double : latitude of city.
   * @param lon double : longitude of city.
   * @return A Future containing a JsonObject that maps each city name to its weather data.
   */
  Future<JsonObject> GetCurrentAirPollution(double lat, double lon) throws InterruptedException;

  /**
   * Fetches the current weather for a list of cities.
   *
   * @param cities A JsonArray of city name strings.
   * @return A Future containing a JsonObject that maps each city name to its weather data.
   */
  Future<JsonObject> getCurrentWeatherForCities(JsonArray cities);
}
