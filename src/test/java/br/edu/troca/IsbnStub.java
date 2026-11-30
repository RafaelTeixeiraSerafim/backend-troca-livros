package br.edu.troca;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

/** Local HTTP provider: tests never depend on Open Library availability. */
final class IsbnStub implements AutoCloseable {
  private final HttpServer server;
  private final ExecutorService executor = Executors.newCachedThreadPool();
  volatile String book;
  volatile String author;
  volatile int bookStatus;
  volatile int authorStatus;
  volatile long bookDelay;
  volatile long authorDelay;
  final AtomicInteger requests = new AtomicInteger();

  IsbnStub() {
    try {
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.setExecutor(executor);
      server.createContext("/", exchange -> {
        requests.incrementAndGet();
        boolean isAuthor = exchange.getRequestURI().getPath().startsWith("/authors/");
        String body = isAuthor ? author : book;
        int status = isAuthor ? authorStatus : bookStatus;
        long delay = isAuthor ? authorDelay : bookDelay;
        try {
          Thread.sleep(delay);
          byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(status, bytes.length);
          exchange.getResponseBody().write(bytes);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (IOException ignored) {
          // A timeout deliberately closes the client before this response.
        } finally {
          exchange.close();
        }
      });
      reset();
      server.start();
    } catch (IOException e) {
      executor.shutdownNow();
      throw new IllegalStateException(e);
    }
  }

  void reset() {
    book = "{\"title\":\"Cálculo - Volume 1\",\"authors\":[{\"key\":\"/authors/OL123A\"}]}";
    author = "{\"name\":\"James Stewart\"}";
    bookStatus = authorStatus = 200;
    bookDelay = authorDelay = 0;
    requests.set(0);
  }

  String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

  @Override
  public void close() {
    server.stop(0);
    executor.shutdownNow();
  }
}
