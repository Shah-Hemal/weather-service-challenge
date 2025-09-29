# Project Starter

## Build and Run Project

```
interview-tech-challenge> mvn clean package

interview-tech-challenge-main> sh ./localBuildAndRun.sh

...
[main] INFO org.lotlinx.interview.MainServerVerticle - MainVerticle started
[vert.x-eventloop-thread-0] INFO org.lotlinx.interview.MainServerVerticle - HTTP server started on port 8080
```

# Test Endpoint

```
➜  Workspace curl http://localhost:8080/hello
Hello from Lotlinx!
```

# Example Endpoint
```terminaloutput
 curl http://localhost:8080/getCurrentAirPollution\?latitude\=-1\&longitude\=-1
{
  "coord" : {
    "lon" : -1,
    "lat" : -1
  },
  "list" : [ {
    "main" : {
      "aqi" : 2
    },
    "components" : {
      "co" : 179.37,
      "no" : 0,
      "no2" : 0.01,
      "o3" : 83.25,
      "so2" : 0.16,
      "pm2_5" : 3.9,
      "pm10" : 10.88,
      "nh3" : 0.22
    },
    "dt" : 1757607978
  } ]
}%

```

# Changes Implemented:

Along with basic validations on input data you shall see:
* Weather Data for correct city names e.g. ["Toronto" , "Surat" , "Los Angeles"]
* Error message when city does not exists or mis-spelled.


1. Core Asynchronous Model: The service is built on Vert.x's foundational Promise and Future objects, using .subscribe() and .onFailure() callbacks to handle asynchronous results.

2. Concurrent Request Handling: Leverages CompositeFuture.all() to execute API calls for a list of cities in parallel, ensuring efficient and timely responses.

3. Two-Step Data Fetching: Implements a robust `Geocode then Fetch` pattern: it first translates a city name into geographic coordinates, then uses those coordinates to get precise weather data.

4. In-Memory Caching: A simple time-to-live (TTL) cache is implemented to reduce latency and minimize redundant API calls for frequently requested cities. As a future extention this could also be configured via some central `config.json` setup.

5. Structured Logging: Used the MDC (Mapped Diagnostic Context) to produce structured logs that include valuable context like request processing duration, type, Mrthod, client, status etc attributes that can be useful in capturing detailed request trace for future use.

6. Graceful Result Aggregation: After parallel operations conclude, results for each city are merged into a single, clean JsonObject before the final response is sent.

7. Error Isolation: The design handles geocoding failures (e.g., "City not found") for individual cities gracefully, preventing a single bad input from failing the entire batch request.

# How to Run:

1. Update your [`Open Weather`](https://openweathermap.org/api/one-call-3) api_key in the `envvars` file. 
2. Git bash run  `./localBuildAndRun.sh`
