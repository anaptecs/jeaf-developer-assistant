package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Request;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.BranchDeletion;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeMethod;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MessageType;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentKind;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Builds;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Label;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class GitHubServerTest {
  private static final ServerLogin LOGIN = new ServerLogin("user", "token");

  private static final PullRequest PULL_REQUEST = PullRequestBranchTest.pullRequest(false);

  private static final MergeMethod SQUASH =
      new MergeMethod("SQUASH", "Squash and merge", MessageType.COMPLETE, "Title (#7)");

  static final String DETAILS = """
      { "data": { "viewer": { "login": "ben" }, "repository": {
        "viewerDefaultMergeMethod": "SQUASH", "mergeCommitAllowed": true, "squashMergeAllowed": true,
        "rebaseMergeAllowed": false, "deleteBranchOnMerge": false, "pullRequest": {
        "createdAt": "2026-12-19T08:00:00Z", "body": "**Important** change", "bodyHTML": "<p><b>Important</b> change</p>", "state": "OPEN",
        "headRefOid": "abcdef", "baseRef": { "target": { "oid": "fedcba" } }, "headRepository": { "viewerPermission": "WRITE" },
        "mergeHeadline": "Merge pull request #7", "mergeBody": "Title", "squashHeadline": "Title (#7)", "squashBody": "",
        "mergeable": "MERGEABLE", "mergeStateStatus": "BLOCKED",
        "reviewRequests": { "nodes": [ { "requestedReviewer": { "login": "anna", "avatarUrl": "https://avatars.example.org/anna" } }, { "requestedReviewer": {} } ] },
        "latestOpinionatedReviews": { "nodes": [
          { "state": "APPROVED", "author": { "login": "anna" } },
          { "state": "CHANGES_REQUESTED", "author": { "login": "ben", "avatarUrl": "https://avatars.example.org/ben" } } ] },
        "reviews": { "totalCount": 3, "nodes": [
          { "id": "R1", "state": "COMMENTED", "body": "", "bodyHTML": "", "createdAt": "2026-12-20T10:00:00Z", "author": { "login": "jane" } },
          { "id": "R2", "state": "COMMENTED", "body": "", "bodyHTML": "", "createdAt": "2026-12-20T10:00:00Z", "author": { "login": "ben" } },
          { "id": "R3", "state": "COMMENTED", "body": "Last", "bodyHTML": "<p>Last</p>", "createdAt": "2026-12-21T10:00:00Z",
            "viewerDidAuthor": false, "author": { "login": "carl" } } ] },
        "comments": { "totalCount": 1, "nodes": [
          { "id": "I1", "body": "First", "bodyHTML": "<p>First</p>", "createdAt": "2026-12-19T09:00:00Z",
            "viewerDidAuthor": false, "author": null } ] },
        "reviewThreads": { "totalCount": 1, "nodes": [
          { "id": "T1", "isResolved": true, "isOutdated": false, "path": "src/A.java", "line": 12, "startLine": 12,
            "originalLine": 10, "originalStartLine": 10, "diffSide": "RIGHT", "startDiffSide": null,
            "comments": { "totalCount": 2, "nodes": [
              { "id": "C1", "state": "SUBMITTED", "body": "Why?", "bodyHTML": "<p>Why?</p>",
                "createdAt": "2026-12-20T09:00:00Z", "viewerDidAuthor": true, "author": { "login": "ben", "avatarUrl": "https://avatars.example.org/ben" } },
              { "id": "C2", "state": "SUBMITTED", "body": "Fixed", "bodyHTML": "<p>Fixed</p>",
                "createdAt": "2026-12-20T10:00:00Z", "viewerDidAuthor": false, "author": { "login": "jane" } } ] } } ] },
        "pendingReviews": { "nodes": [] },
        "commits": { "totalCount": 120, "nodes": [
          { "commit": { "abbreviatedOid": "aaa", "messageHeadline": "First", "authoredDate": "2026-12-19T07:00:00Z",
            "url": "https://github.com/anaptecs/a/commit/aaa", "author": { "name": "Jane Doe", "user": { "login": "jane", "avatarUrl": "https://avatars.example.org/jane" } },
            "status": { "contexts": [ { "context": "license", "state": "SUCCESS", "targetUrl": null, "createdAt": "2026-12-19T07:10:00Z" } ] },
            "checkSuites": { "nodes": [ { "status": "QUEUED", "conclusion": null, "app": { "slug": "dependabot" } },
              { "status": "COMPLETED", "conclusion": "FAILURE", "updatedAt": "2026-12-19T07:05:00Z",
                "app": { "slug": "github-actions", "name": "GitHub Actions" },
                "workflowRun": { "runNumber": 3, "url": "https://ci.example.org/3", "workflow": { "name": "Maven" } } } ] } } },
          { "commit": { "abbreviatedOid": "bbb", "messageHeadline": "Second", "authoredDate": "2026-12-20T07:00:00Z",
            "url": "https://github.com/anaptecs/a/commit/bbb", "author": { "name": "Jane Doe", "user": null } } } ] },
        "lastCommit": { "nodes": [ { "commit": { "statusCheckRollup": { "contexts": { "totalCount": 3, "nodes": [
          { "name": "build", "conclusion": "FAILURE", "detailsUrl": "https://ci.example.org/1",
            "completedAt": "2026-12-20T08:00:00Z", "checkSuite": { "workflowRun": { "event": "push", "workflow": { "name": "Maven" } } } },
          { "name": "lint", "conclusion": null, "detailsUrl": null, "completedAt": null, "checkSuite": { "workflowRun": null } },
          { "context": "license", "state": "SUCCESS", "targetUrl": "https://ci.example.org/2",
            "createdAt": "2026-12-20T09:00:00Z" } ] } } } } ] }
      } } } }
      """;

  private static final String NO_REVIEWS =
      "{\"data\":{\"search\":{\"pageInfo\":{\"hasNextPage\":false,\"endCursor\":null},\"nodes\":[]}}}";

  /**
   * Second pull request is not accessible.
   */
  private static final String SUMMARIES = """
      { "data": { "nodes": [ null, { "id": "b2", "totalCommentsCount": 5,
        "labels": { "nodes": [ { "name": "bug", "color": "d73a4a" } ] },
        "latestOpinionatedReviews": { "nodes": [
          { "state": "APPROVED", "author": { "login": "anna" } },
          { "state": "CHANGES_REQUESTED", "author": { "login": "ben" } },
          { "state": "DISMISSED", "author": { "login": "carl" } } ] },
        "commits": { "nodes": [
          { "commit": { "statusCheckRollup": { "state": "FAILURE" }, "status": { "contexts": [ { "context": "license" } ] },
            "checkSuites": { "nodes": [ { "status": "COMPLETED", "conclusion": "FAILURE", "app": { "slug": "github-actions" } } ] } } },
          { "commit": { "statusCheckRollup": { "state": "SUCCESS" }, "status": null, "checkSuites": { "nodes": [
            { "status": "COMPLETED", "conclusion": "SUCCESS", "app": { "slug": "github-actions" } },
            { "status": "QUEUED", "conclusion": null, "app": { "slug": "dependabot" } } ] } } },
          { "commit": { "statusCheckRollup": null, "status": null, "checkSuites": { "nodes": [] } } } ] } } ] } }
      """;

  private final List<String> problems = new ArrayList<>();

  @Test
  void pullRequestsOfSeveralRepositories( ) throws Exception {
    String reviews = "{\"data\":{\"search\":{\"pageInfo\":{\"hasNextPage\":false,\"endCursor\":null},"
        + "\"nodes\":[{\"url\":\"https://github.com/anaptecs/b/pull/2\"}]}}}";
    try (FakeServer server = new FakeServer(request -> Response.ok(request.body().contains("nodes(ids") ? SUMMARIES
        : request.body().contains("review-requested") ? reviews : "{\"data\":{\"r0\":" + repository(null, pullRequest("a", 1, true, "\"author\":null"))
            + ",\"r1\":" + repository(null, pullRequest("b", 2, false, "\"author\":{\"login\":\"jane\",\"avatarUrl\":\"https://avatars.example.org/1\"}"))
            + "}}"))) {
      List<PullRequest> pullRequests = load(server, "a", "b");

      assertEquals(2, pullRequests.size());
      assertEquals(new PullRequest(repository("b"), 2, "Title 2", "jane", "feature/x", "main", "head", "base",
          Instant.parse("2026-12-20T10:15:00Z"), false, false, "https://github.com/anaptecs/b/pull/2", false, true,
          Instant.parse("2026-12-19T10:15:00Z"), "https://avatars.example.org/1", new PullRequestSummary(
              List.of(new Label("bug", "d73a4a")), List.of("anna"), List.of("ben"), new Builds(3, CheckState.SUCCESSFUL), 5)),
          pullRequests.get(1));
      assertTrue(pullRequests.get(0).createdByMe());
      assertFalse(pullRequests.get(0).waitingForMyReview());
      assertEquals("", pullRequests.get(0).author());
      // Branch was deleted
      assertEquals("", pullRequests.get(0).targetCommit());
      assertEquals(PullRequestSummary.EMPTY, pullRequests.get(0).summary());
      assertEquals(List.of(), problems);
      assertEquals(3, server.requests.size());
      assertTrue(server.requests.get(2).body().contains("\"ids\":[\"a1\",\"b2\"]"));
      assertTrue(server.requests.stream().allMatch(request -> "Bearer token".equals(request.authorization())));
    }
  }

  @Test
  void missingSummaries( ) throws Exception {
    String list = "{\"data\":{\"r0\":" + repository(null, IntStream.rangeClosed(1, 26)
        .mapToObj(number -> pullRequest("b", number, false, "\"author\":null")).collect(Collectors.joining(","))) + "}}";
    // Only one of two requests fails
    try (FakeServer server = new FakeServer(request -> request.body().contains("nodes(ids")
        ? request.body().contains("\"b2\"") ? Response.ok(SUMMARIES) : new Response(502, "")
        : Response.ok(request.body().contains("review-requested") ? NO_REVIEWS : list))) {
      List<PullRequest> pullRequests = load(server, "b");
      assertEquals(26, pullRequests.size());
      assertEquals(5, pullRequests.get(1).summary().comments());
      assertEquals(1, pullRequests.stream().filter(pullRequest -> pullRequest.summary().builds() != null).count());
      assertEquals(List.of("Some labels, reviews, builds or comments are missing: Server answered with HTTP 502."),
          problems);
    }
  }

  @Test
  void summariesWithoutAccess( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(request.body().contains("nodes(ids")
        ? SUMMARIES.replaceFirst("\\{", "{ \"errors\": [ { \"message\": \"Resource not accessible\" } ],")
        : request.body().contains("review-requested") ? NO_REVIEWS
            : "{\"data\":{\"r0\":" + repository(null, pullRequest("b", 2, false, "\"author\":null")) + "}}"))) {
      assertEquals(List.of("anna"), load(server, "b").get(0).summary().approvedBy());
      assertEquals(List.of("Some labels, reviews, builds or comments are missing: Resource not accessible"), problems);
    }
  }

  @Test
  void pullRequestsWithoutBuilds( ) throws Exception {
    AtomicReference<String> summaries = new AtomicReference<>("{ \"data\": { \"nodes\": [ { \"id\": \"b2\","
        + " \"labels\": { \"nodes\": [] }, \"latestOpinionatedReviews\": { \"nodes\": [] }, \"totalCommentsCount\": 0,"
        + " \"commits\": { \"nodes\": [ { \"commit\": { \"statusCheckRollup\": null } } ] } } ] } }");
    try (FakeServer server = new FakeServer(request -> Response.ok(request.body().contains("nodes(ids") ? summaries.get()
        : request.body().contains("review-requested") ? NO_REVIEWS
            : "{\"data\":{\"r0\":" + repository(null, pullRequest("b", 2, false, "\"author\":null")) + "}}"))) {
      assertEquals(Builds.NONE, load(server, "b").get(0).summary().builds());
      // Builds may be missing because of the error
      summaries.updateAndGet(json -> json.replaceFirst("\\{", "{ \"errors\": [ { \"message\": \"No access\" } ],"));
      assertNull(load(server, "b").get(0).summary().builds());
    }
  }

  @Test
  void manyRepositories( ) throws Exception {
    String[] names = IntStream.range(0, 9).mapToObj(i -> "repository" + i).toArray(String[]::new);
    try (FakeServer server = new FakeServer(request -> {
      String body = request.body();
      if (body.contains("nodes(ids") || body.contains("review-requested")) {
        return Response.ok(body.contains("nodes(ids") ? SUMMARIES : NO_REVIEWS);
      }
      List<String> requested = Stream.of(names).filter(name -> body.contains(name + "\\\"")).toList();
      return Response.ok("{\"data\":{" + IntStream.range(0, requested.size()).mapToObj(i -> "\"r" + i + "\":"
          + repository(null, pullRequest(requested.get(i), 1, false, "\"author\":null"))).collect(Collectors.joining(","))
          + "}}");
    })) {
      assertEquals(List.of(names),
          load(server, names).stream().map(pullRequest -> pullRequest.repository().name()).toList());
      // Two for the repositories
      assertEquals(4, server.requests.size());
    }
  }

  @Test
  void furtherPages( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> {
      if (request.body().contains("nodes(ids")) {
        return Response.ok(SUMMARIES);
      }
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
      assertEquals(4, server.requests.size());
    }
  }

  @Test
  void repositoryWithoutAccess( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(request.body().contains("nodes(ids") ? SUMMARIES
        : request.body().contains("review-requested") ? NO_REVIEWS : "{\"data\":{\"r0\":null,\"r1\":" + repository(null, pullRequest("b", 2, false, "\"author\":null"))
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
      assertEquals(new RichText("**Important** change", "<p><b>Important</b> change</p>"), details.description());
      // Review of "anna" was requested again, replies of the author don't count
      assertEquals(List.of(new Reviewer(new User("anna", "https://avatars.example.org/anna"), ReviewStatus.PENDING), new Reviewer(new User("ben", "https://avatars.example.org/ben"),
          ReviewStatus.CHANGES_REQUESTED),
          new Reviewer(new User("carl", ""), ReviewStatus.COMMENTED), new Reviewer(new User("Team", ""), ReviewStatus.PENDING)), details.reviewers());
      assertEquals(new Mergeability(MergeState.BLOCKED, List.of("Required reviews or checks are missing.")),
          details.mergeability());
      assertEquals(List.of(new Check("build", CheckState.FAILED, "https://ci.example.org/1", "build/Maven/push", Instant.parse("2026-12-20T08:00:00Z"), false),
          new Check("lint", CheckState.RUNNING, "", "lint", null, false), new Check("license", CheckState.SUCCESSFUL,
              "https://ci.example.org/2", "license", Instant.parse("2026-12-20T09:00:00Z"), false),
          new Check("Maven #3", CheckState.FAILED, "https://ci.example.org/3", "Maven #3", Instant.parse("2026-12-19T07:05:00Z"), true),
          new Check("license", CheckState.SUCCESSFUL, "", "license", Instant.parse("2026-12-19T07:10:00Z"), true)),
          details.checks());
      // Sorted by date
      assertEquals(List.of("1", "2:resolved", "1"), details.threads().stream().map(thread -> thread.comments().size() + (thread.resolved() ? ":resolved" : "")).toList());
      assertEquals(new Comment("I1", CommentKind.GENERAL, new User("ghost", ""), false, false, Instant.parse("2026-12-19T09:00:00Z"),
          new RichText("First", "<p>First</p>")),
          details.threads().get(0).comments().get(0));
      assertEquals(new CommentThread("T1", new Anchor("src/A.java", Side.NEW, 12, Side.NEW, 12, false), true,
          List.of(new Comment("C1", CommentKind.LINE, new User("ben", "https://avatars.example.org/ben"), true, false, Instant.parse("2026-12-20T09:00:00Z"),
              new RichText("Why?", "<p>Why?</p>")),
              new Comment("C2", CommentKind.LINE, new User("jane", ""), false, false, Instant.parse("2026-12-20T10:00:00Z"),
                  new RichText("Fixed", "<p>Fixed</p>")))),
          details.threads().get(1));
      assertEquals(CommentKind.REVIEW, details.threads().get(2).comments().get(0).kind());
      // Neither the team nor the deleted account
      assertEquals(List.of("jane", "anna", "ben", "carl"), details.people().stream().map(Person::login).toList());
      assertEquals("https://avatars.example.org/anna", details.people().get(1).picture());
      assertFalse(details.reviewStarted());
      // Newest first
      assertEquals(List.of("bbb", "aaa"), details.commits().stream().map(Commit::id).toList());
      assertEquals(List.of(new User("Jane Doe", ""), new User("jane", "https://avatars.example.org/jane")), details.commits().stream().map(Commit::author).toList());
      assertEquals(List.of("Only 2 of 120 entries are shown (commits)."), details.problems());
      assertEquals("abcdef", details.headCommit());
      assertEquals("fedcba", details.targetCommit());
      assertEquals(Map.of(), details.unloadedBuilds());
      assertEquals(ReviewStatus.CHANGES_REQUESTED, details.myReview());
      assertEquals(List.of("Required reviews or checks are missing.", "Changes requested by ben."),
          details.mergeWarnings());
      // Default comes first
      assertEquals(new MergeOptions(List.of(SQUASH,
          new MergeMethod("MERGE", "Create a merge commit", MessageType.COMPLETE, "Merge pull request #7\n\nTitle")),
          BranchDeletion.OPTIONAL), details.mergeOptions());
      assertEquals(1, server.requests.size());
    }
  }

  @Test
  void branchDeletion( ) throws Exception {
    assertEquals(BranchDeletion.AUTOMATIC,
        branchDeletion(DETAILS.replace("\"deleteBranchOnMerge\": false", "\"deleteBranchOnMerge\": true")));
    assertEquals(BranchDeletion.NOT_POSSIBLE,
        branchDeletion(DETAILS.replace("\"viewerPermission\": \"WRITE\"", "\"viewerPermission\": \"READ\"")));
  }

  private static BranchDeletion branchDeletion( String details ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(details))) {
      return loadDetails(server).mergeOptions().branchDeletion();
    }
  }

  @Test
  void mergeabilityIsCheckedInTheBackground( ) throws Exception {
    AtomicInteger checks = new AtomicInteger();
    try (FakeServer server = new FakeServer(request -> Response.ok(request.body().contains("createdAt")
        ? DETAILS.replace("\"mergeable\": \"MERGEABLE\"", "\"mergeable\": \"UNKNOWN\"")
        : checks.incrementAndGet() == 1 ? state("UNKNOWN", "abcdef").replace("\"MERGEABLE\"", "\"UNKNOWN\"")
            : state("CLEAN", "abcdef")))) {
      assertEquals(MergeState.CHECKING, loadDetails(server).mergeability().state());
      assertEquals(1, server.requests.size());
      assertEquals(new Mergeability(MergeState.MERGEABLE, List.of()),
          new GitHubServer(new JsonClient(), server.uri()).loadMergeability(PULL_REQUEST, LOGIN));
      assertEquals(2, checks.get());
    }
  }

  @Test
  void mergedPullRequest( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(DETAILS
        .replace("\"state\": \"OPEN\"", "\"state\": \"MERGED\"").replace("\"mergeable\": \"MERGEABLE\"", "\"mergeable\": \"UNKNOWN\"")))) {
      PullRequestDetails details = loadDetails(server);
      assertEquals(MergeState.MERGED, details.mergeability().state());
      assertFalse(details.open());
      assertEquals(1, server.requests.size());
    }
  }

  @Test
  void reviews( ) throws Exception {
    assertEquals(List.of("addPullRequestReview {\"event\":\"APPROVE\",\"pullRequestId\":\"PR\",\"commitOID\":\"abcdef\"}"),
        review(ReviewAction.APPROVE, "abcdef", ""));
    assertEquals(
        List.of("addPullRequestReview {\"event\":\"REQUEST_CHANGES\",\"body\":\"Too long\","
            + "\"pullRequestId\":\"PR\",\"commitOID\":\"abcdef\"}"),
        review(ReviewAction.REQUEST_CHANGES, "abcdef", "Too long"));
    assertEquals(
        List.of("addPullRequestReview {\"event\":\"COMMENT\",\"body\":\"Nice\","
            + "\"pullRequestId\":\"PR\",\"commitOID\":\"abcdef\"}"),
        review(ReviewAction.COMMENT, "abcdef", "Nice"));
    // Own review and not the one of another user
    assertEquals(List.of("dismissPullRequestReview {\"pullRequestReviewId\":\"R2\",\"message\":\"Review withdrawn\"}"),
        review(ReviewAction.WITHDRAW, "abcdef", ""));
    assertEquals(List.of(PullRequestServer.NEW_COMMITS), review(ReviewAction.APPROVE, "older", ""));
  }

  @Test
  void comments( ) throws Exception {
    Anchor line = new Anchor("src/A.java", Side.NEW, 5, Side.NEW, 5, false);
    Anchor range = new Anchor("src/A.java", Side.OLD, 3, Side.NEW, 5, false);
    String lineThread = "\"path\":\"src/A.java\",\"line\":5,\"side\":\"RIGHT\",";
    assertEquals(List.of("addPullRequestReview {\"pullRequestId\":\"PR\",\"commitOID\":\"abcdef\",\"event\":\"COMMENT\","
        + "\"threads\":[{" + lineThread + "\"body\":\"Text\"}]}"), comment(line, false, "abcdef"));
    assertEquals(List.of("addPullRequestReviewThread {" + lineThread
        + "\"startLine\":3,\"startSide\":\"LEFT\",\"body\":\"Text\",\"pullRequestId\":\"PR\"}"),
        comment(range, true, "abcdef"));
    assertEquals(List.of(PullRequestServer.NEW_COMMITS), comment(line, true, "older"));
    assertEquals("GitHub doesn't accept comments on this line.", change(server -> server.addComment(PULL_REQUEST, "abcdef",
        new NewComment(line, "src/A.java", "Text", true), LOGIN), state("CLEAN", "abcdef"), null, null, "\"thread\":null").get(1));
  }

  private static List<String> comment( Anchor anchor, boolean draft, String headCommit ) throws Exception {
    return change(server -> server.addComment(PULL_REQUEST, headCommit,
        new NewComment(anchor, "src/A.java", "Text", draft), LOGIN), "CLEAN", null, null);
  }

  @Test
  void changesOfComments( ) throws Exception {
    assertEquals(List.of("addPullRequestReviewThreadReply {\"pullRequestReviewThreadId\":\"T1\",\"body\":\"Text\"}"),
        change(server -> server.reply(PULL_REQUEST, "T1", "Text", false, LOGIN), "CLEAN", null, null));
    // Needs a review, otherwise the reply would be visible immediately
    String reply = "addPullRequestReviewThreadReply {\"pullRequestReviewThreadId\":\"T1\",\"body\":\"Text\",\"pullRequestReviewId\":";
    assertEquals(List.of("addPullRequestReview {\"pullRequestId\":\"PR\",\"commitOID\":\"abcdef\"}", reply + "\"NEW\"}"),
        change(server -> server.reply(PULL_REQUEST, "T1", "Text", true, LOGIN), "CLEAN", null, null));
    assertEquals(List.of(reply + "\"PENDING\"}"),
        changeWithReview(server -> server.reply(PULL_REQUEST, "T1", "Text", true, LOGIN)));
    assertEquals(List.of("updatePullRequestReviewComment {\"pullRequestReviewCommentId\":\"C1\",\"body\":\"Text\"}"),
        change(server -> server.editComment(PULL_REQUEST, CommentKind.LINE, "C1", "Text", LOGIN), "CLEAN", null, null));
    assertEquals(List.of("updateIssueComment {\"id\":\"I1\",\"body\":\"Text\"}"),
        change(server -> server.editComment(PULL_REQUEST, CommentKind.GENERAL, "I1", "Text", LOGIN), "CLEAN", null, null));
    assertEquals(List.of("updatePullRequestReview {\"pullRequestReviewId\":\"R1\",\"body\":\"Text\"}"),
        change(server -> server.editComment(PULL_REQUEST, CommentKind.REVIEW, "R1", "Text", LOGIN), "CLEAN", null, null));
    assertEquals(List.of("deletePullRequestReviewComment {\"id\":\"C1\"}"),
        change(server -> server.deleteComment(PULL_REQUEST, CommentKind.LINE, "C1", LOGIN), "CLEAN", null, null));
    assertEquals(List.of("deleteIssueComment {\"id\":\"I1\"}"),
        change(server -> server.deleteComment(PULL_REQUEST, CommentKind.GENERAL, "I1", LOGIN), "CLEAN", null, null));
    assertEquals(List.of("resolveReviewThread {\"threadId\":\"T1\"}"),
        change(server -> server.resolve(PULL_REQUEST, "T1", true, LOGIN), "CLEAN", null, null));
    assertEquals(List.of("unresolveReviewThread {\"threadId\":\"T1\"}"),
        change(server -> server.resolve(PULL_REQUEST, "T1", false, LOGIN), "CLEAN", null, null));
  }

  /**
   * Simulates a repository in which the user has write access.
   */
  static Response upload( Request request ) {
    return request.resource().startsWith("/user-attachments/") ? new Response(201, "{\"url\":\"https://example.org/1\"}")
        : permission("WRITE");
  }

  private static Response permission( String permission ) {
    return Response.ok("{\"data\":{\"repository\":{\"databaseId\":42,\"viewerPermission\":\"" + permission + "\"}}}");
  }

  @Test
  void screenshots( ) throws Exception {
    byte[] png = "PNG".getBytes();
    try (FakeServer server = new FakeServer(GitHubServerTest::upload)) {
      GitHubServer gitHub = new GitHubServer(new JsonClient(), server.uri());
      assertEquals("https://example.org/1", gitHub.uploadPicture(PULL_REQUEST, png, LOGIN));
      assertEquals(new Request("POST",
          "/user-attachments/assets?name=screenshot.png&content_type=image/png&repository_id=42", LOGIN.asBearer(), "PNG"),
          server.requests.get(1));
      assertEquals("GitHub only accepts screenshots up to 10 MB.",
          assertThrows(IOException.class, ( ) -> gitHub.uploadPicture(PULL_REQUEST, new byte[10_000_001], LOGIN)).getMessage());
      assertEquals(2, server.requests.size());
    }
    try (FakeServer server = new FakeServer(request -> permission("READ"))) {
      assertEquals("Without write access to the repository, screenshots can only be added on the website.",
          uploadError(server));
      assertEquals(1, server.requests.size());
    }
    try (FakeServer server = new FakeServer(request -> request.resource().startsWith("/user-attachments/")
        ? new Response(422, "{\"message\":\"Not allowed\"}") : permission("ADMIN"))) {
      assertEquals("Server answered with HTTP 422: Not allowed", uploadError(server));
    }
  }

  private static String uploadError( FakeServer server ) {
    return assertThrows(IOException.class, ( ) -> new GitHubServer(new JsonClient(), server.uri())
        .uploadPicture(PULL_REQUEST, "PNG".getBytes(), LOGIN)).getMessage();
  }

  @Test
  void people( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok("""
        { "data": { "repository": { "mentionableUsers": { "nodes": [
          { "login": "jane", "name": "Jane Doe", "avatarUrl": "https://avatars.example.org/jane" }, { "login": "janet", "name": null } ] } } } }
        """))) {
      assertEquals(List.of(new Person("jane", "Jane Doe", "https://avatars.example.org/jane"), new Person("janet", "", "")),
          new GitHubServer(new JsonClient(), server.uri()).findPeople(PULL_REQUEST, "jan", LOGIN));
      assertTrue(server.requests.get(0).body()
          .contains("\"variables\":{\"owner\":\"anaptecs\",\"name\":\"a\",\"query\":\"jan\"}"));
    }
  }

  @Test
  void collectedComments( ) throws Exception {
    assertEquals(List.of("submitPullRequestReview {\"event\":\"APPROVE\",\"pullRequestReviewId\":\"PENDING\"}"),
        changeWithReview(server -> server.review(PULL_REQUEST, "abcdef", ReviewAction.APPROVE, "", true, LOGIN)));
    // Comments can also be sent if there are new commits
    assertEquals(List.of("submitPullRequestReview {\"event\":\"COMMENT\",\"pullRequestReviewId\":\"PENDING\"}"),
        changeWithReview(server -> server.review(PULL_REQUEST, "older", ReviewAction.COMMENT, "", true, LOGIN)));
    assertEquals(
        List.of("submitPullRequestReview {\"event\":\"APPROVE\",\"body\":\"Nice\",\"pullRequestReviewId\":\"PENDING\"}"),
        changeWithReview(server -> server.review(PULL_REQUEST, "abcdef", ReviewAction.APPROVE, "Nice", true, LOGIN)));
    assertEquals(List.of("There is no comment."), review(ReviewAction.COMMENT, "abcdef", ""));

    try (FakeServer server = new FakeServer(request -> Response.ok(withReview(DETAILS)
        .replaceFirst("\"SUBMITTED\"", "\"PENDING\"").replace("\"isOutdated\": false", "\"isOutdated\": true")
        .replace("\"line\": 12, \"startLine\": 12", "\"line\": null, \"startLine\": null")
        .replace("\"originalStartLine\": 10", "\"originalStartLine\": 8")
        .replace("\"startDiffSide\": null", "\"startDiffSide\": \"LEFT\"")))) {
      PullRequestDetails details = loadDetails(server);
      assertTrue(details.reviewStarted());
      assertEquals(1, details.drafts());
      assertEquals(new Anchor("src/A.java", Side.OLD, 8, Side.NEW, 10, true), details.threads().get(1).anchor());
      assertEquals("8-10", details.threads().get(1).anchor().lines());
    }
  }

  private static List<String> changeWithReview( Change change ) throws Exception {
    return change(change, withReview(state("CLEAN", "abcdef")), null, null, "\"thread\":null");
  }

  private static String withReview( String response ) {
    return response.replace("\"pendingReviews\": { \"nodes\": [] }",
        "\"pendingReviews\": { \"nodes\": [ { \"id\": \"PENDING\" } ] }");
  }

  @Test
  void merge( ) throws Exception {
    String merge = "mergePullRequest {\"pullRequestId\":\"PR\",\"expectedHeadOid\":\"abcdef\",\"mergeMethod\":\"SQUASH\"";
    assertEquals(List.of(merge + ",\"commitHeadline\":\"Subject\",\"commitBody\":\"Text\\nMore\"}",
        "deleteRef {\"refId\":\"REF\"}"), merge("CLEAN", new MergeRequest(SQUASH, "Subject\n\nText\nMore\n", true)));
    assertEquals(List.of(merge + ",\"commitHeadline\":\"Subject\",\"commitBody\":\"\"}"),
        merge("UNSTABLE", new MergeRequest(SQUASH, "Subject", false)));
    // Default message of GitHub
    assertEquals(List.of(merge + "}"), merge("CLEAN", new MergeRequest(SQUASH, " \n", false)));
    assertEquals(List.of("mergePullRequest {\"pullRequestId\":\"PR\",\"expectedHeadOid\":\"abcdef\",\"mergeMethod\":\"REBASE\"}"),
        merge("CLEAN", new MergeRequest(new MergeMethod("REBASE", "Rebase", MessageType.NONE, ""), "", false)));
  }

  @Test
  void rulesAreNotBypassed( ) throws Exception {
    assertEquals(List.of("The pull request was not merged. Can't be merged yet. Required reviews or checks are missing."),
        merge("BLOCKED", new MergeRequest(SQUASH, "", true)));
  }

  @Test
  void failedMerge( ) throws Exception {
    String error = "{\"data\":{\"mergePullRequest\":null},\"errors\":[{\"path\":[\"mergePullRequest\"],\"message\":\"Not allowed.\"}]}";
    MergeRequest request = new MergeRequest(SQUASH, "", true);
    // Branch must not be deleted
    assertEquals(List.of("mergePullRequest", "Not allowed."),
        change(server -> server.merge(PULL_REQUEST, "abcdef", request, LOGIN), "CLEAN", "mergePullRequest", error).stream()
            .map(text -> text.replaceFirst(" \\{.*", "")).toList());
    assertEquals(
        List.of("mergePullRequest", "deleteRef",
            "The pull request was merged, but its source branch was not deleted: Not allowed."),
        change(server -> server.merge(PULL_REQUEST, "abcdef", request, LOGIN), "CLEAN", "deleteRef", error).stream()
            .map(text -> text.replaceFirst(" \\{.*", "")).toList());
  }

  private interface Change {
    void run( GitHubServer server ) throws Exception;
  }

  private static List<String> review( ReviewAction action, String headCommit, String comment ) throws Exception {
    return change(server -> server.review(PULL_REQUEST, headCommit, action, comment, false, LOGIN), "CLEAN", null, null);
  }

  private static List<String> merge( String mergeState, MergeRequest request ) throws Exception {
    return change(server -> server.merge(PULL_REQUEST, "abcdef", request, LOGIN), mergeState, null, null);
  }

  /**
   * @param failing Mutation that is answered with the error or <code>null</code>.
   * @return Mutations with their input, followed by the message of the exception.
   */
  private static List<String> change( Change change, String mergeState, String failing, String error ) throws Exception {
    return change(change, state(mergeState, "abcdef"), failing, error, "\"thread\":{\"id\":\"T\"}");
  }

  /**
   * @param state Answer to all queries.
   * @param thread Created thread as part of the answer.
   */
  private static List<String> change( Change change, String state, String failing, String error, String thread )
    throws Exception {
    List<String> result = new ArrayList<>();
    try (FakeServer server = new FakeServer(request -> {
      JsonObject body = JsonParser.parseString(request.body()).getAsJsonObject();
      String query = body.get("query").getAsString();
      if (!query.startsWith("mutation")) {
        return Response.ok(state);
      }
      String mutation = query.replaceFirst("(?s).*?\\{ (\\w+).*", "$1");
      result.add(mutation + " " + body.getAsJsonObject("variables").get("input"));
      return Response.ok(mutation.equals(failing) ? error : "{\"data\":{\"" + mutation + "\":{\"clientMutationId\":null,"
          + thread + ",\"pullRequestReview\":{\"id\":\"NEW\"}}}}");
    })) {
      change.run(new GitHubServer(new JsonClient(), server.uri()));
    }
    catch (IOException e) {
      result.add(e.getMessage());
    }
    return result;
  }

  static String state( String mergeState, String headCommit ) {
    return """
        { "data": { "viewer": { "login": "ben" }, "repository": { "pullRequest": {
          "id": "PR", "state": "OPEN", "mergeable": "MERGEABLE", "mergeStateStatus": "%s", "headRefOid": "%s",
          "headRef": { "id": "REF" }, "pendingReviews": { "nodes": [] }, "latestOpinionatedReviews": { "nodes": [
            { "id": "R1", "state": "APPROVED", "author": { "login": "anna" } },
            { "id": "R2", "state": "APPROVED", "author": { "login": "ben" } } ] } } } } }
        """.formatted(mergeState, headCommit);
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
    return new GitHubServer(new JsonClient(), server.uri()).loadDetails(PULL_REQUEST, LOGIN);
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
    return "{\"id\":\"" + repository + number + "\",\"createdAt\":\"2026-12-19T10:15:00Z\",\"number\":" + number + ",\"title\":\"Title " + number + "\",\"url\":\"https://github.com/anaptecs/"
        + repository + "/pull/" + number + "\",\"isDraft\":false,\"isCrossRepository\":false,\"updatedAt\":\"2026-12-20T10:15:00Z\","
        + "\"headRefName\":\"feature/x\",\"baseRefName\":\"main\",\"headRefOid\":\"head\",\"baseRef\":"
        + (createdByMe ? "null" : "{\"target\":{\"oid\":\"base\"}}") + ",\"viewerDidAuthor\":" + createdByMe + "," + author
        + "}";
  }
}
