package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * GraphQL API of GitHub. All repositories are read with one request, further requests are only needed for repositories
 * with more than 100 open pull requests.
 */
final class GitHubServer implements PullRequestServer {
  static final URI API = URI.create("https://api.github.com/graphql");

  private static final String PULL_REQUESTS = "pullRequests(states: OPEN, first: 100, after: %s) {"
      + " pageInfo { hasNextPage endCursor }"
      + " nodes { number title url isDraft updatedAt headRefName baseRefName isCrossRepository viewerDidAuthor author { login } } }";

  /**
   * Also contains the pull requests waiting for a team of the user.
   */
  private static final String REVIEW_REQUESTS = "query($after: String) {"
      + " search(query: \"is:pr is:open review-requested:@me\", type: ISSUE, first: 100, after: $after) {"
      + " pageInfo { hasNextPage endCursor } nodes { ... on PullRequest { url } } } }";

  private final JsonClient client;

  private final URI api;

  GitHubServer( JsonClient client, URI api ) {
    this.client = client;
    this.api = api;
  }

  @Override
  public List<PullRequest> load( List<RemoteRepository> repositories, ServerLogin login, Consumer<String> problems )
    throws IOException, InterruptedException {
    Set<String> reviewRequests = loadReviewRequests(login);
    List<PullRequest> pullRequests = new ArrayList<>();

    // Repositories with the cursor of their next page
    Map<RemoteRepository, String> pending = new LinkedHashMap<>();
    repositories.forEach(repository -> pending.put(repository, null));
    while (!pending.isEmpty()) {
      List<RemoteRepository> requested = new ArrayList<>(pending.keySet());
      JsonObject response = query(createQuery(pending), new JsonObject(), login);
      JsonObject data = response.getAsJsonObject("data");
      for (int i = 0; i < requested.size(); i++) {
        RemoteRepository repository = requested.get(i);
        pending.remove(repository);
        if (!(data.get(alias(i)) instanceof JsonObject repositoryData)) {
          problems.accept(repository.fullName() + ": " + errorMessage(response, alias(i)));
          continue;
        }
        JsonObject page = repositoryData.getAsJsonObject("pullRequests");
        for (JsonElement node : page.getAsJsonArray("nodes")) {
          pullRequests.add(toPullRequest(repository, node.getAsJsonObject(), reviewRequests));
        }
        String nextPage = nextPage(page);
        if (nextPage != null) {
          pending.put(repository, nextPage);
        }
      }
    }
    return pullRequests;
  }

  private Set<String> loadReviewRequests( ServerLogin login ) throws IOException, InterruptedException {
    Set<String> urls = new HashSet<>();
    String cursor = null;
    do {
      JsonObject variables = new JsonObject();
      variables.addProperty("after", cursor);
      JsonObject response = query(REVIEW_REQUESTS, variables, login);
      if (!(response.getAsJsonObject("data").get("search") instanceof JsonObject page)) {
        throw new IOException(errorMessage(response, "search"));
      }
      for (JsonElement node : page.getAsJsonArray("nodes")) {
        urls.add(node.getAsJsonObject().get("url").getAsString());
      }
      cursor = nextPage(page);
    }
    while (cursor != null);
    return urls;
  }

  private JsonObject query( String query, JsonObject variables, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject body = new JsonObject();
    body.addProperty("query", query);
    body.add("variables", variables);
    JsonObject response = client.post(api, login.asBearer(), body);
    if (!(response.get("data") instanceof JsonObject)) {
      throw new IOException(errorMessage(response, null));
    }
    return response;
  }

  private static String createQuery( Map<RemoteRepository, String> pending ) {
    StringBuilder query = new StringBuilder("query {");
    int index = 0;
    for (Map.Entry<RemoteRepository, String> entry : pending.entrySet()) {
      query.append(' ').append(alias(index++)).append(": repository(owner: ").append(quote(entry.getKey().owner()))
          .append(", name: ").append(quote(entry.getKey().name())).append(") { ")
          .append(PULL_REQUESTS.formatted(entry.getValue() == null ? "null" : quote(entry.getValue()))).append(" }");
    }
    return query.append(" }").toString();
  }

  private static String alias( int index ) {
    return "r" + index;
  }

  private static String quote( String value ) {
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  private static String nextPage( JsonObject page ) {
    JsonObject pageInfo = page.getAsJsonObject("pageInfo");
    return pageInfo.get("hasNextPage").getAsBoolean() ? pageInfo.get("endCursor").getAsString() : null;
  }

  /**
   * @param alias Field of the response or <code>null</code> for the first error.
   */
  private static String errorMessage( JsonObject response, String alias ) {
    if (response.get("errors") instanceof JsonArray errors) {
      for (JsonElement element : errors) {
        JsonObject error = element.getAsJsonObject();
        if (alias == null || error.get("path") instanceof JsonArray path && !path.isEmpty()
            && alias.equals(path.get(0).getAsString())) {
          return error.get("message").getAsString();
        }
      }
    }
    return "No access to the pull requests.";
  }

  private static PullRequest toPullRequest( RemoteRepository repository, JsonObject node,
      Set<String> reviewRequests ) {
    String url = node.get("url").getAsString();
    // Author is missing if the account was deleted
    String author = node.get("author") instanceof JsonObject user ? user.get("login").getAsString() : "";
    return new PullRequest(repository, node.get("number").getAsInt(), node.get("title").getAsString(), author,
        node.get("headRefName").getAsString(), node.get("baseRefName").getAsString(),
        Instant.parse(node.get("updatedAt").getAsString()), node.get("isDraft").getAsBoolean(),
        node.get("isCrossRepository").getAsBoolean(), url,
        node.get("viewerDidAuthor").getAsBoolean(), reviewRequests.contains(url));
  }
}
