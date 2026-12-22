package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;

class GitHubServerTest {
  private static final ServerLogin LOGIN = new ServerLogin("user", "token");

  private static final String NO_REVIEWS =
      "{\"data\":{\"search\":{\"pageInfo\":{\"hasNextPage\":false,\"endCursor\":null},\"nodes\":[]}}}";

  private final List<String> problems = new ArrayList<>();

  @Test
  void pullRequestsOfSeveralRepositories( ) throws Exception {
    String reviews = "{\"data\":{\"search\":{\"pageInfo\":{\"hasNextPage\":false,\"endCursor\":null},"
        + "\"nodes\":[{\"url\":\"https://github.com/anaptecs/b/pull/2\"}]}}}";
    try (FakeServer server = new FakeServer(request -> Response.ok(request.body().contains("review-requested")
        ? reviews : "{\"data\":{\"r0\":" + repository(null, pullRequest("a", 1, true, "\"author\":null"))
            + ",\"r1\":" + repository(null, pullRequest("b", 2, false, "\"author\":{\"login\":\"jane\"}")) + "}}"))) {
      List<PullRequest> pullRequests = load(server, "a", "b");

      assertEquals(2, pullRequests.size());
      assertEquals(new PullRequest(repository("b"), 2, "Title 2", "jane", "feature/x", "main",
          Instant.parse("2026-12-20T10:15:00Z"), false, false, "https://github.com/anaptecs/b/pull/2", false, true),
          pullRequests.get(1));
      assertTrue(pullRequests.get(0).createdByMe());
      assertFalse(pullRequests.get(0).waitingForMyReview());
      assertEquals("", pullRequests.get(0).author());
      assertEquals(List.of(), problems);
      assertEquals(2, server.requests.size());
      assertTrue(server.requests.stream().allMatch(request -> "Bearer token".equals(request.authorization())));
    }
  }

  @Test
  void furtherPages( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> {
      if (request.body().contains("review-requested")) {
        return Response.ok(NO_REVIEWS);
      }
      // Second request only contains the repository with a further page
      return Response.ok(request.body().contains("page2")
          ? "{\"data\":{\"r0\":" + repository(null, pullRequest("b", 3, false, "\"author\":null")) + "}}"
          : "{\"data\":{\"r0\":" + repository(null, pullRequest("a", 1, false, "\"author\":null")) + ",\"r1\":"
              + repository("page2", pullRequest("b", 2, false, "\"author\":null")) + "}}");
    })) {
      assertEquals(List.of("anaptecs/a#1", "anaptecs/b#2", "anaptecs/b#3"), load(server, "a", "b").stream()
          .map(pullRequest -> pullRequest.repository().fullName() + "#" + pullRequest.number()).toList());
      assertEquals(3, server.requests.size());
    }
  }

  @Test
  void repositoryWithoutAccess( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(request.body().contains("review-requested")
        ? NO_REVIEWS : "{\"data\":{\"r0\":null,\"r1\":" + repository(null, pullRequest("b", 2, false, "\"author\":null"))
            + "},\"errors\":[{\"path\":[\"r0\"],\"message\":\"Could not resolve to a Repository.\"}]}"))) {
      assertEquals(1, load(server, "a", "b").size());
      assertEquals(List.of("anaptecs/a: Could not resolve to a Repository."), problems);
    }
  }

  @Test
  void rejectedRequests( ) throws Exception {
    assertEquals("Login stored in EGit was rejected (HTTP 401).",
        errorFor(new Response(401, "{\"message\":\"Bad credentials\"}")));
    assertEquals("Server answered with HTTP 403: Token has no access.",
        errorFor(new Response(403, "{\"message\":\"Token has no access.\"}")));
    assertEquals("Missing scope.",
        errorFor(Response.ok("{\"data\":{\"search\":null},\"errors\":[{\"path\":[\"search\"],\"message\":\"Missing scope.\"}]}")));
    assertEquals("Server did not answer with JSON.", errorFor(Response.ok("<html>Login</html>")));
  }

  private String errorFor( Response response ) throws Exception {
    try (FakeServer server = new FakeServer(request -> response)) {
      return assertThrows(IOException.class, ( ) -> load(server, "a")).getMessage();
    }
  }

  private List<PullRequest> load( FakeServer server, String... names ) throws Exception {
    return new GitHubServer(new JsonClient(), server.uri())
        .load(List.of(names).stream().map(GitHubServerTest::repository).toList(), LOGIN, problems::add);
  }

  private static RemoteRepository repository( String name ) {
    return new RemoteRepository(ServerType.GITHUB, URI.create("https://github.com"), "anaptecs", name);
  }

  static String repository( String nextPage, String pullRequest ) {
    return "{\"pullRequests\":{\"pageInfo\":{\"hasNextPage\":" + (nextPage != null) + ",\"endCursor\":"
        + (nextPage != null ? "\"" + nextPage + "\"" : "null") + "},\"nodes\":[" + pullRequest + "]}}";
  }

  static String pullRequest( String repository, int number, boolean createdByMe, String author ) {
    return "{\"number\":" + number + ",\"title\":\"Title " + number + "\",\"url\":\"https://github.com/anaptecs/"
        + repository + "/pull/" + number + "\",\"isDraft\":false,\"isCrossRepository\":false,\"updatedAt\":\"2026-12-20T10:15:00Z\","
        + "\"headRefName\":\"feature/x\",\"baseRefName\":\"main\",\"viewerDidAuthor\":" + createdByMe + "," + author
        + "}";
  }
}
