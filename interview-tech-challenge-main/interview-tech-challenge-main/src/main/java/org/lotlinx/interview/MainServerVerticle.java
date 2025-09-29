package org.lotlinx.interview;

import static org.lotlinx.interview.handlers.impl.MainVerticleHandler.getQueryParameterDouble;

import io.vertx.core.AbstractVerticle;
import io.vertx.core.Promise;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.rxjava3.ext.web.client.WebClient;
import java.util.UUID;
import org.lotlinx.interview.handlers.impl.OpenWeatherHandlerImpl;
import org.lotlinx.interview.handlers.interfaces.OpenWeatherHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

public class MainServerVerticle extends AbstractVerticle {
  private static Logger log = LoggerFactory.getLogger(MainServerVerticle.class);
  private OpenWeatherHandler openWeatherHandler;

  @Override
  public void start(Promise<Void> startPromise) {

    // Recording start time when request is receieved.
    final long startTime = System.currentTimeMillis();

    // Create a Router to handle requests
    Router router = Router.router(vertx);

    // This BodyHandler is needed to read the body of POST, PUT, etc., requests.
    router.route().handler(BodyHandler.create());

    // Create an RxJava-wrapped Vertx instance from the core vertx instance we have.
    io.vertx.rxjava3.core.Vertx rxVertx = io.vertx.rxjava3.core.Vertx.newInstance(vertx);

    WebClient webClient = WebClient.create(rxVertx);

    OpenWeatherHandler openWeatherHandler = new OpenWeatherHandlerImpl(vertx, webClient);

    // Define a route for the "/hello" endpoint
    router
        .get("/hello")
        .handler(
            routingContext -> {
              log.info("Handler received request: " + routingContext.request().path());
              HttpServerResponse response = routingContext.response();
              response.putHeader("content-type", "text/plain");
              response.end("Hello from Lotlinx!");
            });
    // Define a route for the "/getCurrentAirPollution" endpoint
    router
        .get("/getCurrentAirPollution")
        .handler(
            routingContext -> {
              log.info(
                  "Handler received request: {} with Params: {}",
                  routingContext.request().path(),
                  routingContext.request().params());
              double latitude = getQueryParameterDouble("lat", routingContext);
              double longitude = getQueryParameterDouble("lon", routingContext);

              if (latitude == 0 || longitude == 0) {
                JsonObject error =
                    new JsonObject()
                        .put("error", "Missing required query parameters")
                        .put("required", new JsonArray().add("lat").add("lon"));

                routingContext
                    .response()
                    .setStatusCode(400) // 400 Bad Request is the correct HTTP status
                    .putHeader("content-type", "application/json")
                    .end(error.encodePrettily());
                return; // Stop processing
              }
              try {
                openWeatherHandler
                    .GetCurrentAirPollution(latitude, longitude)
                    .onComplete(
                        ar -> {
                          if (ar.succeeded()) {
                            log.info("Received response from GetCurrentAirPollution");
                            HttpServerResponse response = routingContext.response();
                            response.putHeader("content-type", "application/json");
                            response.end(Json.encodePrettily(ar.result()));
                          } else {
                            log.error("Error while processing request", ar.cause());
                            HttpServerResponse response = routingContext.response();
                            response.setStatusCode(500);
                            response.end(
                                new JsonObject().put("error", ar.cause().getMessage()).encode());
                          }
                        });
              } catch (InterruptedException e) {
                throw new RuntimeException(e);
              }
            });

    router
        .post("/getWeatherForCities")
        .handler(
            routingContext -> {
              MDC.put("traceId", UUID.randomUUID().toString().substring(0, 8));
              MDC.put("requestPath", routingContext.request().path());
              MDC.put("clientIp", routingContext.request().remoteAddress().host());
              MDC.put("httpMethod", routingContext.request().method().name());

              log.info("Handler received request: {}", routingContext.request().path());

              JsonArray cities;
              try {
                // The body is expected to be a JSON array of strings
                cities = routingContext.getBodyAsJsonArray();
              } catch (Exception e) {
                log.error("Failed to parse request body as JSON array", e);
                routingContext
                    .response()
                    .setStatusCode(400)
                    .end(
                        new JsonObject()
                            .put("error", "Invalid JSON format in request body.")
                            .encode());
                MDC.clear();
                return;
              }

              if (cities == null || cities.isEmpty()) {
                routingContext
                    .response()
                    .setStatusCode(400)
                    .end(
                        new JsonObject()
                            .put(
                                "error",
                                "Request body must be a non-empty JSON array of city names.")
                            .encode());
                MDC.clear();
                return;
              }

              openWeatherHandler
                  .getCurrentWeatherForCities(cities)
                  .onComplete(
                      ar -> {
                        try {
                          if (ar.succeeded()) {

                            final long duration = System.currentTimeMillis() - startTime;

                            MDC.put("durationMs", String.valueOf(duration));
                            MDC.put(
                                "responseStatusCode",
                                String.valueOf(routingContext.response().getStatusCode()));

                            log.info(
                                "Request for cities {} processed successfully in {} ms",
                                cities.encode(),
                                duration);

                            log.info(
                                "Successfully processed weather for cities: {}", cities.encode());
                            routingContext
                                .response()
                                .putHeader("content-type", "application/json")
                                .end(Json.encodePrettily(ar.result()));
                          } else {

                            final long duration = System.currentTimeMillis() - startTime;
                            log.error(
                                "Error processing request: Request for cities {} failed after {} ms",
                                cities.encode(),
                                duration,
                                ar.cause());

                            routingContext
                                .response()
                                .setStatusCode(500)
                                .end(
                                    new JsonObject()
                                        .put("error", ar.cause().getMessage())
                                        .encode());
                          }
                        } finally {
                          // Clear the MDC after the request is completely handled.
                          // This cleans the thread for the next request.
                          MDC.clear();
                        }
                      });
            });

    // Create the HTTP server and attach the router
    vertx
        .createHttpServer()
        .requestHandler(router)
        .listen(8080)
        .onSuccess(
            server -> {
              log.info("HTTP server started on port 8080");
              startPromise.complete();
            })
        .onFailure(startPromise::fail);
  }

  public static void main(String[] args) {
    Vertx vertx = Vertx.vertx();
    vertx.deployVerticle(new MainServerVerticle());
    log.info("MainServerVerticle started");
  }
}
