package com.loadbalancer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

public class LoadBalancerServer {

    private final List<BackendServer> backendServers =
            new ArrayList<>();

    private LoadBalancingStrategy strategy;

    private int port;

    private final HttpClient httpClient =
            HttpClient.newHttpClient();

    public LoadBalancerServer() throws IOException {
        loadConfiguration();
    }

    /**
     * Loads the load balancer configuration from
     * config.properties.
     */
    private void loadConfiguration() throws IOException {

        Properties properties = new Properties();

        try (InputStream input =
                     LoadBalancerServer.class
                             .getClassLoader()
                             .getResourceAsStream("config.properties")) {

            if (input == null) {
                throw new IOException(
                        "config.properties not found");
            }

            properties.load(input);
        }

        // Load port
        port = Integer.parseInt(
                properties.getProperty(
                        "loadbalancer.port",
                        "7070"));

        // Load algorithm
        String algorithm =
                properties.getProperty(
                        "loadbalancer.algorithm",
                        "round-robin");

        // Load backend servers
        int backendNumber = 1;

        while (true) {

            String backendUrl =
                    properties.getProperty(
                            "backend." + backendNumber);

            if (backendUrl == null) {
                break;
            }

            backendServers.add(
                    new BackendServer(backendUrl));

            backendNumber++;
        }

        if (backendServers.isEmpty()) {
            throw new IllegalStateException(
                    "No backend servers configured");
        }

        // Select load balancing strategy
        if (algorithm.equalsIgnoreCase("round-robin")) {

            strategy = new RoundRobinStrategy();

        } else if (algorithm.equalsIgnoreCase("random")) {

            strategy = new RandomStrategy();

        } else {

            throw new IllegalArgumentException(
                    "Unsupported load balancing algorithm: "
                            + algorithm);
        }

        System.out.println(
                "======================================");

        System.out.println(
                "Java Load Balancer Configuration");

        System.out.println(
                "Algorithm: " + algorithm);

        System.out.println(
                "Port: " + port);

        System.out.println(
                "Backend Servers:");

        for (BackendServer server : backendServers) {
            System.out.println(
                    "  - " + server.getUrl());
        }

        System.out.println(
                "======================================");
    }

    /**
     * Starts the HTTP server.
     */
    public void start() throws IOException {

        HttpServer server =
                HttpServer.create(
                        new InetSocketAddress(port),
                        0);

        server.createContext(
                "/",
                this::handleRequest);

        server.setExecutor(null);

        System.out.println(
                "Java Load Balancer started on port "
                        + port);

        server.start();
    }

    /**
     * Handles incoming client requests.
     */
    private void handleRequest(
            HttpExchange exchange) {

        BackendServer backend =
                strategy.selectServer(
                        backendServers);

        System.out.println();
        System.out.println(
                "Incoming Request: "
                        + exchange.getRequestMethod()
                        + " "
                        + exchange.getRequestURI());

        System.out.println(
                "Selected Backend: "
                        + backend.getUrl());

        try {

            /*
             * Construct the backend URL.
             *
             * Example:
             *
             * backend URL:
             * http://backend1:7070
             *
             * request URI:
             * /
             *
             * final URL:
             * http://backend1:7070/
             */
            String targetUrl =
                    backend.getUrl()
                            + exchange.getRequestURI();

            // Build request for backend
            HttpRequest.Builder requestBuilder =
                    HttpRequest.newBuilder()
                            .uri(URI.create(targetUrl));

            // Copy request headers
            copyRequestHeaders(
                    exchange,
                    requestBuilder);

            String method =
                    exchange.getRequestMethod();

            /*
             * GET and DELETE normally don't contain
             * request bodies.
             */
            if (method.equalsIgnoreCase("GET")
                    || method.equalsIgnoreCase("DELETE")) {

                requestBuilder.method(
                        method,
                        HttpRequest.BodyPublishers.noBody());

            } else {

                /*
                 * For POST, PUT, PATCH etc.,
                 * forward the request body.
                 */
                byte[] requestBody =
                        exchange.getRequestBody()
                                .readAllBytes();

                requestBuilder.method(
                        method,
                        HttpRequest.BodyPublishers
                                .ofByteArray(requestBody));
            }

            /*
             * Send request to selected backend.
             */
            HttpResponse<byte[]> response =
                    httpClient.send(
                            requestBuilder.build(),
                            HttpResponse.BodyHandlers
                                    .ofByteArray());

            System.out.println(
                    "Backend Response Status: "
                            + response.statusCode());

            /*
             * Copy backend response headers
             * to the client response.
             */
            copyResponseHeaders(
                    response,
                    exchange);

            byte[] responseBody =
                    response.body();

            /*
             * Send backend status code and response
             * body back to the original client.
             */
            exchange.sendResponseHeaders(
                    response.statusCode(),
                    responseBody.length);

            try (OutputStream output =
                         exchange.getResponseBody()) {

                output.write(responseBody);
            }

        } catch (InterruptedException e) {

            /*
             * Restore the interrupted status of
             * the current thread.
             */
            Thread.currentThread().interrupt();

            System.err.println(
                    "Request processing was interrupted.");

            sendErrorResponse(
                    exchange,
                    502,
                    "Load balancer request interrupted");

        } catch (IOException e) {

            e.printStackTrace();

            sendErrorResponse(
                    exchange,
                    502,
                    "Load balancer error: "
                            + e.getMessage());

        } finally {

            exchange.close();
        }
    }

    /**
     * Copies HTTP request headers from the client
     * to the backend request.
     */
    private void copyRequestHeaders(
            HttpExchange exchange,
            HttpRequest.Builder builder) {

        exchange.getRequestHeaders()
                .forEach((key, values) -> {

                    for (String value : values) {

                        try {

                            builder.header(
                                    key,
                                    value);

                        } catch (IllegalArgumentException ignored) {

                            /*
                             * Some restricted headers
                             * cannot be manually set by
                             * Java HttpClient.
                             */
                        }
                    }
                });
    }

    /**
     * Copies HTTP response headers from the backend
     * to the client response.
     */
    private void copyResponseHeaders(
            HttpResponse<byte[]> response,
            HttpExchange exchange) {

        response.headers()
                .map()
                .forEach((key, values) -> {

                    for (String value : values) {

                        exchange.getResponseHeaders()
                                .add(
                                        key,
                                        value);
                    }
                });
    }

    /**
     * Sends an error response to the client.
     */
    private void sendErrorResponse(
            HttpExchange exchange,
            int statusCode,
            String message) {

        try {

            byte[] errorBytes =
                    message.getBytes(
                            StandardCharsets.UTF_8);

            exchange.sendResponseHeaders(
                    statusCode,
                    errorBytes.length);

            try (OutputStream output =
                         exchange.getResponseBody()) {

                output.write(errorBytes);
            }

        } catch (IOException ignored) {

            System.err.println(
                    "Unable to send error response.");
        }
    }
}