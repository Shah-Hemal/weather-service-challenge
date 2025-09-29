package org.lotlinx.interview.handlers.impl;

import static org.lotlinx.interview.Constants.GLOBAL_SLEEP_TIME;

import io.vertx.core.*;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.rxjava3.ext.web.client.WebClient;
// import io.vertx.ext.web.client.WebClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.lotlinx.interview.handlers.CacheEntry;
import org.lotlinx.interview.handlers.interfaces.OpenWeatherHandler;
import org.lotlinx.interview.util.WebClientHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OpenWeatherHandlerImpl implements OpenWeatherHandler {
  private static final Logger log = LoggerFactory.getLogger(OpenWeatherHandlerImpl.class);

  private final WebClient webClient;

  private static final String apiHost = "api.openweathermap.org";
  private static final String appId = System.getenv("OPENWEATHER_API_KEY");

  private final Vertx vertx;

  // Cache with a 10-minute Time-To-Live (TTL)
  private static final long CACHE_TTL_MS = 10 * 60 * 1000;
  private final Map<String, CacheEntry> weatherCache = new ConcurrentHashMap<>();

  public OpenWeatherHandlerImpl(Vertx vertx, WebClient webClient) {
    this.vertx = vertx;
    this.webClient = webClient;
  }

  @Override
  public Future<JsonObject> GetCurrentAirPollution(double LAT, double LON)
      throws InterruptedException {
    Promise<JsonObject> openWeatherResultPromise = Promise.promise();

    // Below is route is old, I am using the updated.
    // String url = "/data/2.5/air_pollution";
    String url = "/data/3.0/onecall";

    JsonObject response = new JsonObject();

    MultiMap queryParams = MultiMap.caseInsensitiveMultiMap();
    queryParams.add("lat", String.valueOf(LAT));
    queryParams.add("lon", String.valueOf(LON));
    queryParams.add("appId", String.valueOf(appId));
    Thread.sleep(GLOBAL_SLEEP_TIME);

    Promise<JsonObject> promise = Promise.promise();

    WebClientHelper.sendHttpRequest(
        HttpMethod.GET,
        apiHost,
        url,
        response,
        MultiMap.caseInsensitiveMultiMap(),
        queryParams,
        vertx,
        ar -> {
          if (ar.succeeded()) {
            openWeatherResultPromise.complete(ar.result());
          } else {
            openWeatherResultPromise.fail(ar.cause());
          }
        });

    return openWeatherResultPromise.future();
  }

  @Override
  public Future<JsonObject> getCurrentWeatherForCities(JsonArray cities) {
    Promise<JsonObject> promise = Promise.promise();

    // Create a list of Futures. Each Future represents the complex operation
    // (Geocode -> Get Weather) for one city.
    List<Future> cityWeatherFutures =
        cities.stream()
            .map(cityName -> getWeatherForSingleCity((String) cityName))
            .collect(Collectors.toList());

    // CompositeFuture to wait for all the individual city operations to complete.
    // This is how Vert.x handles "fan-out/fan-in" asynchronous patterns.
    CompositeFuture.all(cityWeatherFutures)
        .onSuccess(
            ar -> {
              // Once all are complete, combine the results into a single JSON object.
              JsonObject finalResponse = new JsonObject();
              ar.list()
                  .forEach(
                      cityResult -> {
                        // Each result is a JsonObject like {"Winnipeg": {weatherData}}. We merge
                        // them.
                        JsonObject result = (JsonObject) cityResult;
                        finalResponse.mergeIn(result);
                      });
              promise.complete(finalResponse);
            })
        .onFailure(promise::fail);

    return promise.future();
  }

  /**
   * Helper method to get weather for one city. It performs the two-step API call: 1. Geocoding API
   * to get coordinates. 2. Current Weather API to get weather data.
   *
   * @return A Future containing a JsonObject like {"Winnipeg": {weather_data}}
   */
  private Future<JsonObject> getWeatherForSingleCity(String cityName) {
    Promise<JsonObject> promise = Promise.promise();

    // Check the cache first.
    CacheEntry cached = weatherCache.get(cityName.toLowerCase());

    if (cached != null && !cached.isExpired(CACHE_TTL_MS)) {
      log.info("Cache HIT for city: {}", cityName);
      // Complete the promise immediately with cached data
      promise.complete(cached.getData());
      return promise.future();
    }

    log.info("Cache MISS for city, API call proceeds for: {}", cityName);

    try {
      // URL-encode the city name to handle spaces and special characters.
      String encodedCityName = URLEncoder.encode(cityName, StandardCharsets.UTF_8);

      final String geocodingUri =
          String.format("/geo/1.0/direct?q=%s&limit=5&appid=%s", encodedCityName, appId);

      // --- Step A: Geocoding Call ---
      webClient
          .get(443, apiHost, geocodingUri)
          .ssl(true)
          .send()
          .subscribe(
              geoResponse -> {
                if (geoResponse.statusCode() != 200) {
                  String errorMsg = "Geocoding API failed with status " + geoResponse.statusCode();
                  promise.complete(
                      new JsonObject().put(cityName, new JsonObject().put("error", errorMsg)));
                  return;
                }

                JsonArray geoBody = geoResponse.bodyAsJsonArray();

                if (geoBody.isEmpty()) {
                  // To be safe, we complete with an empty object for this city.
                  // This prevents one bad city name from failing the entire request.
                  log.warn("City not found(empty Geo-coding response): {}", cityName);
                  promise.complete(
                      new JsonObject()
                          .put(cityName, new JsonObject().put("error", "City not found")));
                  return;
                }

                JsonObject cityInfo = geoBody.getJsonObject(0);

                JsonObject selectedGeoResult = null;

                // Iterate through all possible locations returned by the API
                for (Object obj : geoBody) {
                  if (obj instanceof JsonObject) {
                    JsonObject currentResult = (JsonObject) obj;
                    String foundCityName = currentResult.getString("name");

                    // If we find an exact (case-insensitive) match, we select it and stop
                    // searching.
                    if (foundCityName.equalsIgnoreCase(cityName)) {
                      selectedGeoResult = currentResult;
                      break; // Exit the loop once we have a perfect match
                    }
                  }
                }

                // After checking all results, if we didn't find a match, then it's an error.
                if (selectedGeoResult == null) {
                  log.warn(
                      "Could not find an exact match for city '{}' in the geocoding response.",
                      cityName);
                  promise.complete(
                      new JsonObject()
                          .put(
                              cityName,
                              new JsonObject().put("error", "City not found or ambiguous")));
                  return;
                }

                double lat = cityInfo.getDouble("lat");
                double lon = cityInfo.getDouble("lon");

                // --- Step B: Current Weather Call (Chained inside the first success) ---
                final String weatherUri =
                    String.format("/data/3.0/onecall?lat=%f&lon=%f&appid=%s", lat, lon, appId);
                webClient
                    .get(443, apiHost, weatherUri)
                    .ssl(true)
                    .send()
                    .subscribe(
                        weatherResponse -> {
                          if (weatherResponse.statusCode() == 200) {
                            // Success! Wrap the weather data in an object with the city name as the
                            // key.
                            JsonObject result =
                                new JsonObject().put(cityName, weatherResponse.bodyAsJsonObject());

                            // 2. Put the successful result into the cache.
                            weatherCache.put(cityName.toLowerCase(), new CacheEntry(result));

                            promise.complete(result);
                          } else {
                            promise.fail(
                                cityName
                                    + ": Current Weather API failed with status "
                                    + weatherResponse.statusCode());
                          }
                        },
                        promise::fail);
              },
              // failure handler for the outer (geocoding) call
              promise::fail);

      return promise.future();
    } catch (Exception e) {
      log.error("Failed to URL-encode city name: {}", cityName, e);
      promise.fail("Could not encode city name: " + cityName);
    }

    return promise.future();
  }
}