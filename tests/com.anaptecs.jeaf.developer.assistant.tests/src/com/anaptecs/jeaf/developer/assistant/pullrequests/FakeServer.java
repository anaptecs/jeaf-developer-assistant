package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Function;

import com.sun.net.httpserver.HttpServer;

/**
 * Local HTTP server that simulates the APIs of GitHub and Bitbucket.
 */
final class FakeServer implements AutoCloseable {
  record Request(String method, String resource, String authorization, String body) {
  }

  /**
   * @return Requests that changed something, without reading requests.
   */
  List<Request> requests( String method ) {
    return requests.stream().filter(request -> method.equals(request.method())).toList();
  }

  record Response(int status, String body, String location) {
    Response( int status, String body ) {
      this(status, body, null);
    }

    static Response redirect( String location ) {
      return new Response(307, "", location);
    }

    static Response ok( String body ) {
      return new Response(200, body);
    }
  }

  final List<Request> requests = new CopyOnWriteArrayList<>();

  private final HttpServer server;

  private final ExecutorService executor = Executors.newCachedThreadPool();

  FakeServer( Function<Request, Response> handler ) throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(executor);
    server.createContext("/", exchange -> {
      Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
          exchange.getRequestHeaders().getFirst("Authorization"),
          new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      requests.add(request);
      Response response = handler.apply(request);
      byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
      if (response.location() != null) {
        exchange.getResponseHeaders().set("Location", response.location());
      }
      exchange.sendResponseHeaders(response.status(), response.status() == 204 ? -1 : body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.start();
  }

  URI uri( ) {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
  }

  @Override
  public void close( ) {
    server.stop(0);
    executor.shutdownNow();
  }
}
