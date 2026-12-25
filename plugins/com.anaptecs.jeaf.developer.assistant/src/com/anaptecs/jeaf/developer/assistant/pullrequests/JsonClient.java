package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * Sends requests to the JSON APIs of the servers.
 */
final class JsonClient {
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

  private static final Duration UPLOAD_TIMEOUT = Duration.ofMinutes(3);

  private static final int MAX_REDIRECTS = 5;

  // Redirects are handled here, so that the login is never sent to another server.
  private final HttpClient client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();

  private static HttpRequest.Builder newRequest( ) {
    return HttpRequest.newBuilder().header("Accept", "application/json").timeout(REQUEST_TIMEOUT);
  }

  JsonObject get( URI uri, String authorization ) throws IOException, InterruptedException {
    return send(uri, newRequest().GET(), authorization);
  }

  JsonObject post( URI uri, String authorization, JsonElement body ) throws IOException, InterruptedException {
    return send(uri, newRequest().header("Content-Type", "application/json")
        .POST(BodyPublishers.ofString(body.toString())), authorization);
  }

  JsonObject put( URI uri, String authorization, JsonObject body ) throws IOException, InterruptedException {
    return send(uri, newRequest().header("Content-Type", "application/json")
        .PUT(BodyPublishers.ofString(body.toString())), authorization);
  }

  JsonObject delete( URI uri, String authorization ) throws IOException, InterruptedException {
    return send(uri, newRequest().DELETE(), authorization);
  }

  JsonObject delete( URI uri, String authorization, JsonObject body ) throws IOException, InterruptedException {
    return send(uri, newRequest().header("Content-Type", "application/json")
        .method("DELETE", BodyPublishers.ofString(body.toString())), authorization);
  }

  JsonObject upload( URI uri, String authorization, byte[] content ) throws IOException, InterruptedException {
    return send(uri, HttpRequest.newBuilder().header("Accept", "application/vnd.github+json").timeout(UPLOAD_TIMEOUT)
        .header("Content-Type", "application/octet-stream").POST(BodyPublishers.ofByteArray(content)), authorization);
  }

  /**
   * Loads a picture without login. Bitbucket rejects access tokens outside of its REST API.
   */
  byte[] getPicture( URI uri ) throws IOException, InterruptedException {
    URI currentURI = uri;
    for (int i = 0; i <= MAX_REDIRECTS; i++) {
      HttpResponse<byte[]> response = send(
          HttpRequest.newBuilder(currentURI).GET().timeout(REQUEST_TIMEOUT).build(), BodyHandlers.ofByteArray());
      if (response.statusCode() == 200) {
        return response.body();
      }
      Optional<String> location = response.headers().firstValue("Location");
      if (response.statusCode() / 100 != 3 || location.isEmpty()) {
        throw new IOException("Server answered with HTTP " + response.statusCode() + ".");
      }
      currentURI = currentURI.resolve(location.get());
    }
    throw new IOException("Too many redirects.");
  }

  private static boolean isSameServer( URI uri, URI server ) {
    return server.getScheme().equalsIgnoreCase(uri.getScheme()) && server.getHost().equalsIgnoreCase(uri.getHost())
        && server.getPort() == uri.getPort();
  }

  /**
   * @return Text or an empty string if there is no value.
   */
  static String text( JsonObject object, String name ) {
    return object.get(name) instanceof JsonPrimitive value ? value.getAsString() : "";
  }

  private JsonObject send( URI uri, HttpRequest.Builder request, String authorization )
    throws IOException, InterruptedException {
    request.header("Authorization", authorization);
    URI currentURI = uri;
    HttpResponse<String> response = send(request.uri(currentURI).build(), BodyHandlers.ofString());
    for (int i = 0; i < MAX_REDIRECTS && isRedirect(response); i++) {
      currentURI = redirectTarget(currentURI, response);
      response = send(request.uri(currentURI).build(), BodyHandlers.ofString());
    }
    return parse(response);
  }

  /**
   * Bitbucket redirects requests for repositories that were renamed or moved to another project.
   */
  private static boolean isRedirect( HttpResponse<?> response ) {
    return (response.statusCode() == 307 || response.statusCode() == 308)
        && response.headers().firstValue("Location").isPresent();
  }

  private static URI redirectTarget( URI uri, HttpResponse<?> response ) throws IOException {
    URI target;
    try {
      target = uri.resolve(response.headers().firstValue("Location").orElseThrow());
      // Keep paging and filters if the server only returns the new path
      if (target.getRawQuery() == null && uri.getRawQuery() != null) {
        target = URI.create(target + "?" + uri.getRawQuery());
      }
    }
    catch (IllegalArgumentException e) {
      throw new IOException("Server redirects to an invalid address.", e);
    }
    if (!isSameServer(target, uri)) {
      throw new IOException("Server redirects to another server: " + target);
    }
    return target;
  }

  private <T> HttpResponse<T> send( HttpRequest request, BodyHandler<T> handler )
    throws IOException, InterruptedException {
    try {
      return client.send(request, handler);
    }
    catch (HttpTimeoutException e) {
      throw new IOException("Server does not respond.", e);
    }
    catch (ConnectException e) {
      throw new IOException("Server can't be reached.", e);
    }
  }

  private static JsonObject parse( HttpResponse<String> response ) throws IOException {
    int status = response.statusCode();
    if (status == 401) {
      throw new IOException("Login stored in EGit was rejected (HTTP 401).");
    }
    if (status == 204) {
      return new JsonObject();
    }
    if (status != 200 && status != 201) {
      String details = errorMessage(response.body());
      throw new IOException("Server answered with HTTP " + status + (details.isEmpty() ? "." : ": " + details));
    }
    try {
      return JsonParser.parseString(response.body()).getAsJsonObject();
    }
    catch (JsonParseException | IllegalStateException e) {
      throw new IOException("Server did not answer with JSON.", e);
    }
  }

  /**
   * GitHub: { "message": ... }, Bitbucket: { "errors": [ { "message": ... } ] }
   */
  private static String errorMessage( String body ) {
    try {
      JsonElement json = JsonParser.parseString(body);
      if (json.isJsonObject()) {
        JsonObject error = json.getAsJsonObject();
        if (error.get("errors") instanceof JsonArray errors && !errors.isEmpty()
            && errors.get(0) instanceof JsonObject first) {
          error = first;
        }
        if (error.has("message") && error.get("message").isJsonPrimitive()) {
          return error.get("message").getAsString();
        }
      }
      return "";
    }
    catch (JsonParseException e) {
      // e.g. HTML page of a proxy
      return "";
    }
  }
}
