package com.tomaseu.nexoraxen;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/** Small web server that serves the current pack at /(sha1).zip */
final class PackServer {
    record Pack(byte[] data, String hash) {}

    private final Supplier<Pack> pack;
    private HttpServer http;
    private ExecutorService pool;

    PackServer(Supplier<Pack> pack) {
        this.pack = pack;
    }

    void start(int port) throws IOException {
        http = HttpServer.create(new InetSocketAddress(port), 0);
        pool = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "NexoRaxen-pack-server");
            t.setDaemon(true);
            return t;
        });
        http.setExecutor(pool);
        http.createContext("/", this::handle);
        http.start();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            Pack current = pack.get();
            if (current == null || !exchange.getRequestURI().getPath().equals("/" + current.hash() + ".zip")) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            if (exchange.getRequestMethod().equalsIgnoreCase("HEAD")) {
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, current.data().length);
            exchange.getResponseBody().write(current.data());
        } finally {
            exchange.close();
        }
    }

    void stop() {
        if (http != null) http.stop(0);
        if (pool != null) pool.shutdownNow();
    }
}
