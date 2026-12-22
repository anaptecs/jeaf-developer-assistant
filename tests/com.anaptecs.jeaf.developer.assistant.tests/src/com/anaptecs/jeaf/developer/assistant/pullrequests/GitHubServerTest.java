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
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;

class GitHubServerTest {
  private static final ServerLogin LOGIN = new ServerLogin("user", "token");

  static final String DETAILS = """
      { "data": { "repository": { "pullRequest": {
        "createdAt": "2026-12-19T08:00:00Z", "bodyHTML": "<p><b>Important</b> change</p>",
        "mergeable": "MERGEABLE", "mergeStateStatus": "BLOCKED",
        "reviewRequests": { "nodes": [ { "requestedReviewer": { "login": "anna" } }, { "requestedReviewer": {} } ] },
        "latestOpinionatedReviews": { "nodes": [
          { "state": "APPROVED", "author": { "login": "anna" } },
          { "state": "CHANGES_REQUESTED", "author": { "login": "ben" } } ] },
        "reviews": { "totalCount": 3, "nodes": [
          { "state": "COMMENTED", "bodyHTML": "", "createdAt": "2026-12-20T10:00:00Z", "author": { "login": "jane" } },
          { "state": "COMMENTED", "bodyHTML": "", "createdAt": "2026-12-20T10:00:00Z", "author": { "login": "ben" } },
          { "state": "COMMENTED", "bodyHTML": "<p>Last</p>", "createdAt": "2026-12-21T10:00:00Z",
            "author": { "login": "carl" } } ] },
        "comments": { "totalCount": 1, "nodes": [
          { "bodyHTML": "<p>First</p>", "createdAt": "2026-12-19T09:00:00Z", "author": null } ] },
        "reviewThreads": { "totalCount": 1, "nodes": [
          { "isResolved": true, "isOutdated": false, "path": "src/A.java", "line": 12,
            "comments": { "totalCount": 2, "nodes": [
              { "bodyHTML": "<p>Why?</p>", "createdAt": "2026-12-20T09:00:00Z", "author": { "login": "ben" } },
              { "bodyHTML": "<p>Fixed</p>", "createdAt": "2026-12-20T10:00:00Z", "author": { "login": "jane" } } ] } } ] },
        "commits": { "totalCount": 120, "nodes": [
          { "commit": { "abbreviatedOid": "aaa", "messageHeadline": "First", "authoredDate": "2026-12-19T07:00:00Z",
            "url": "https://github.com/anaptecs/a/commit/aaa", "author": { "name": "Jane Doe", "user": { "login": "jane" } } } },
          { "commit": { "abbreviatedOid": "bbb", "messageHeadline": "Second", "authoredDate": "2026-12-20T07:00:00Z",
            "url": "https://github.com/anaptecs/a/commit/bbb", "author": { "name": "Jane Doe", "user": null } } } ] },
        "lastCommit": { "nodes": [ { "commit": { "statusCheckRollup": { "contexts": { "totalCount": 3, "nodes": [
          { "name": "build", "conclusion": "FAILURE", "detailsUrl": "https://ci.example.org/1" },
          { "name": "lint", "conclusion": null, "detailsUrl": null },
          { "context": "license", "state": "SUCCESS", "targetUrl": "https://ci.example.org/2" } ] } } } } ] }
      } } } }
      """;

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

  @Test
  void details( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(DETAILS))) {
      PullRequestDetails details = loadDetails(server);

      assertTrue(server.requests.get(0).body().contains("\"owner\":\"anaptecs\",\"name\":\"a\",\"number\":7"));
      assertEquals(Instant.parse("2026-12-19T08:00:00Z"), details.created());
      assertEquals("<p><b>Important</b> change</p>", details.description());
      // Review of "anna" was requested again, replies of the author don't count
      assertEquals(List.of(new Reviewer("anna", ReviewStatus.PENDING), new Reviewer("ben", ReviewStatus.CHANGES_REQUESTED),
          new Reviewer("carl", ReviewStatus.COMMENTED), new Reviewer("Team", ReviewStatus.PENDING)), details.reviewers());
      assertEquals(new Mergeability(MergeState.BLOCKED, List.of("Required reviews or checks are missing.")),
          details.mergeability());
      assertEquals(List.of(new Check("build", CheckState.FAILED, "https://ci.example.org/1"),
          new Check("lint", CheckState.RUNNING, ""), new Check("license", CheckState.SUCCESSFUL, "https://ci.example.org/2")),
          details.checks());
      // Sorted by date
      assertEquals(List.of(":1", "src/A.java:12:2:resolved", ":1"), details.threads().stream().map(thread -> thread.location()
          + ":" + thread.comments().size() + (thread.resolved() ? ":resolved" : "")).toList());
      assertEquals(new Comment("ghost", Instant.parse("2026-12-19T09:00:00Z"), "<p>First</p>"),
          details.threads().get(0).comments().get(0));
      // Newest first
      assertEquals(List.of("bbb", "aaa"), details.commits().stream().map(Commit::id).toList());
      assertEquals(List.of("Jane Doe", "jane"), details.commits().stream().map(Commit::author).toList());
      assertEquals(List.of("Only 2 of 120 entries are shown (commits)."), details.problems());
    }
  }

  @Test
  void detailsWithoutAccess( ) throws Exception {
    String checks = "\"lastCommit\":{\"nodes\":[{\"commit\":{\"statusCheckRollup\":null}}]}";
    try (FakeServer server = new FakeServer(request -> Response.ok("{\"data\":{\"repository\":{\"pullRequest\":{"
        + "\"createdAt\":\"2026-12-19T08:00:00Z\",\"bodyHTML\":\"\"," + checks + "}}},"
        + "\"errors\":[{\"message\":\"Resource not accessible\"},{\"message\":\"Resource not accessible\"}]}"))) {
      PullRequestDetails details = loadDetails(server);
      assertEquals(List.of("Resource not accessible"), details.problems());
      assertEquals(List.of(), details.checks());
      assertEquals(MergeState.UNKNOWN, details.mergeability().state());
    }
    try (FakeServer server = new FakeServer(request -> Response.ok("{\"data\":{\"repository\":null},"
        + "\"errors\":[{\"path\":[\"repository\"],\"message\":\"Could not resolve to a Repository.\"}]}"))) {
      assertEquals("Could not resolve to a Repository.",
          assertThrows(IOException.class, ( ) -> loadDetails(server)).getMessage());
    }
  }

  private static PullRequestDetails loadDetails( FakeServer server ) throws Exception {
    return new GitHubServer(new JsonClient(), server.uri()).loadDetails(PullRequestBranchTest.pullRequest(false), LOGIN);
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
