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
import java.util.stream.Collectors;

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

class BitbucketServerTest {
  private static final ServerLogin LOGIN = new ServerLogin("user", "secret");

  private static final String PULL_REQUEST = "/rest/api/1.0/projects/team/repos/jobs/pull-requests/1";

  private static final MergeMethod SQUASH = new MergeMethod("squash", "Squash", MessageType.WITHOUT_SUBJECT, "");

  private static final MergeMethod FAST_FORWARD =
      new MergeMethod("ff-only", "Fast-forward only", MessageType.NONE, "");

  private static final Check EARLIER_BUILD = new Check("Build #0", CheckState.FAILED, "https://ci.example.org/0", "0",
      Instant.ofEpochMilli(1765000000000L), true);

  private final List<String> problems = new ArrayList<>();

  @Test
  void pullRequests( ) throws Exception {
    try (FakeServer server = new FakeServer(BitbucketServerTest::answer)) {
      List<PullRequest> pullRequests = load(server, "jobs", "missing", "hub");

      assertEquals(List.of("team/jobs#1", "team/jobs#2", "team/hub#1"), pullRequests.stream()
          .map(pullRequest -> pullRequest.repository().fullName() + "#" + pullRequest.number()).toList());
      PullRequest first = pullRequests.get(0);
      assertEquals(new PullRequest(first.repository(), 1, "Title 1", "Jane Doe", "feature/x", "develop", "commit1", "target",
          Instant.ofEpochMilli(1766000000000L), false, false, "https://git.example.org/pr/10/1", true, false,
          Instant.ofEpochMilli(1765000000000L), server.uri() + "/users/jane/avatar.png?s=64", new PullRequestSummary(
              List.of(), List.of("Anna"), List.of("Ben"), new Builds(9, CheckState.RUNNING), 2)), first);
      assertEquals(Builds.NONE, pullRequests.get(1).summary().builds());
      assertEquals(List.of("[\"commit1\",\"commit1b\",\"commit1a\",\"commit2\"]"), server.requests("POST").stream().map(Request::body).toList());
      // Same ID as in repository "jobs", but only this one is waiting for a review
      assertEquals(List.of(false, false, true), pullRequests.stream().map(PullRequest::waitingForMyReview).toList());
      assertEquals(List.of(true, false, false), pullRequests.stream().map(PullRequest::createdByMe).toList());
      assertEquals(List.of("team/missing: Server answered with HTTP 404: Repository does not exist."), problems);
      // user:secret
      assertTrue(server.requests.stream().allMatch(request -> "Basic dXNlcjpzZWNyZXQ=".equals(request.authorization())));
    }
  }

  @Test
  void missingBuilds( ) throws Exception {
    try (FakeServer server = new FakeServer(
        request -> "POST".equals(request.method()) ? new Response(403, "") : answer(request))) {
      List<PullRequest> pullRequests = load(server, "jobs");
      assertEquals(2, pullRequests.size());
      assertNull(pullRequests.get(0).summary().builds());
      assertEquals(List.of("Builds are missing: Server answered with HTTP 403."), problems);
    }
  }

  @Test
  void redirectToLoginPage( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> new Response(302, ""))) {
      IOException error = assertThrows(IOException.class, ( ) -> load(server, "jobs"));
      assertEquals("Server answered with HTTP 302.", error.getMessage());
      assertEquals(1, server.requests.size());
    }
  }

  @Test
  void pullRequestFromFork( ) throws Exception {
    try (FakeServer server = new FakeServer(
        request -> "POST".equals(request.method()) ? Response.ok("{}") : page(null, pullRequest(99, 10, 1)))) {
      assertTrue(load(server, "jobs").get(0).fromFork());
    }
  }

  @Test
  void movedRepository( ) throws Exception {
    // Location with and without the parameters of the request
    for (boolean withParameters : new boolean[] { true, false }) {
      try (FakeServer server = new FakeServer(request -> {
        String resource = request.resource();
        return resource.contains("/repos/old-jobs/")
            ? Response.redirect(withParameters ? resource.replace("old-jobs", "jobs")
                : resource.replace("old-jobs", "jobs").replaceAll("\\?.*", ""))
            : answer(request);
      })) {
        assertEquals(List.of(1, 2), load(server, "old-jobs").stream().map(PullRequest::number).toList());
        assertEquals(List.of(), problems);
      }
    }
  }

  @Test
  void redirectToAnotherServer( ) throws Exception {
    try (FakeServer other = new FakeServer(BitbucketServerTest::answer);
        FakeServer server = new FakeServer(request -> request.resource().contains("/repos/")
            ? Response.redirect(other.uri() + "/jobs") : answer(request))) {
      assertEquals(List.of(), load(server, "jobs"));
      assertTrue(problems.get(0).startsWith("team/jobs: Server redirects to another server: " + other.uri() + "/jobs"));
      // Login must not be sent to the other server
      assertEquals(List.of(), other.requests);
    }
  }

  @Test
  void endlessPaging( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> page(0, pullRequest(10, 1)))) {
      assertEquals("Server always returns the same page.",
          assertThrows(IOException.class, ( ) -> load(server, "jobs")).getMessage());
    }
  }

  @Test
  void details( ) throws Exception {
    try (FakeServer server = new FakeServer(BitbucketServerTest::answerDetails)) {
      PullRequestDetails details = loadDetails(server);

      String picture = server.uri() + "/users/anna/avatar.png?s=64";
      assertEquals(List.of(new Reviewer(new User("Anna", picture), ReviewStatus.APPROVED), new Reviewer(new User("Ben", ""), ReviewStatus.CHANGES_REQUESTED),
          new Reviewer(new User("Carl", ""), ReviewStatus.PENDING)), details.reviewers());
      assertEquals(MergeState.CHECKING, details.mergeability().state());
      assertTrue(server.requests.stream().noneMatch(request -> request.resource().endsWith("/merge")));
      assertEquals(new Mergeability(MergeState.BLOCKED, List.of("You need 2 approvals.")),
          new BitbucketServer(new JsonClient(), server.uri()).loadMergeability(pullRequest(server), LOGIN));
      assertEquals(List.of(new Check("Build #1", CheckState.SUCCESSFUL, "https://ci.example.org/1", "1",
          Instant.ofEpochMilli(1766000000000L), false),
          new Check("sonar", CheckState.RUNNING, "https://ci.example.org/2", "sonar", null, false)), details.checks());
      // Only loaded on demand
      assertEquals(Map.of("older", new Builds(1, CheckState.FAILED)), details.unloadedBuilds());
      assertTrue(server.requests.stream().noneMatch(request -> request.resource().contains("/commits/older")));
      assertEquals(List.of(EARLIER_BUILD), new BitbucketServer(new JsonClient(), server.uri())
          .loadBuilds(details.unloadedBuilds().keySet(), LOGIN));
      // Oldest first, reply is only part of the thread
      assertEquals(List.of(new CommentThread("1", null, false, List.of(comment(1, "Ben", "General"))),
          new CommentThread("2", new Anchor("src/A.java", Side.NEW, 12, Side.NEW, 12, false), true,
              List.of(comment(2, "Anna", "Why?"), comment(3, "Jane", "Because"), comment(4, "Anna", "OK")))),
          details.threads());
      assertEquals(List.of(new Person("jane", "Jane Doe", ""), new Person("anna", "Anna", picture), new Person("User", "Ben", ""),
          new Person("carl", "Carl", ""), new Person("dora", "Dora", "")), details.people());
      // Otherwise Bitbucket doesn't return the addresses of the pictures
      for (String resource : List.of("", "/activities", "/review", "/commits")) {
        assertTrue(server.requests.stream().anyMatch(request -> request.resource().startsWith(PULL_REQUEST + resource + "?avatarSize=64")),
            resource);
      }
      assertFalse(details.reviewStarted());
      assertEquals(List.of(new Commit("abc", "Subject", new User("Jane Doe", "https://avatars.example.org/jane"), Instant.ofEpochMilli(1766000000000L),
          "https://git.example.org/pr/1/commits/abcdef")), details.commits().subList(0, 1));
      assertEquals(List.of("[\"older\",\"oldest\"]"), server.requests("POST").stream().map(Request::body).toList());
      assertEquals(List.of(), details.problems());
      assertEquals("abcdef", details.headCommit());
      assertEquals("fedcba", details.targetCommit());
      assertEquals(ReviewStatus.CHANGES_REQUESTED, details.myReview());
      // Default comes first, disabled strategies are missing
      assertEquals(new MergeOptions(List.of(SQUASH, FAST_FORWARD), BranchDeletion.OPTIONAL), details.mergeOptions());
    }
  }

  @Test
  void lastCommitWithoutBuilds( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> request.resource().contains("/commits/abcdef?") ? page(null, "")
        : request.resource().endsWith("/commits/stats")
            ? Response.ok("{ \"oldest\": { \"successful\": 2 }, \"older\": { \"failed\": 1 } }")
            : answerDetails(request))) {
      PullRequestDetails details = loadDetails(server);
      assertEquals(List.of(EARLIER_BUILD), details.checks());
      assertEquals(Map.of("oldest", new Builds(2, CheckState.SUCCESSFUL)), details.unloadedBuilds());
      assertEquals(List.of(), details.problems());
      assertEquals("Server answered with HTTP 404.", assertThrows(IOException.class,
          ( ) -> new BitbucketServer(new JsonClient(), server.uri()).loadBuilds(List.of("older", "oldest"), LOGIN))
              .getMessage());
    }
  }

  @Test
  void mergedPullRequest( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> request.resource().endsWith("/merge") ? new Response(409, "")
        : request.resource().startsWith("/rest/api/1.0/projects/team/repos/jobs/pull-requests/1?avatarSize=64")
            ? Response.ok(answerDetails(request).body().replace("\"OPEN\"", "\"MERGED\"")) : answerDetails(request))) {
      PullRequestDetails details = loadDetails(server);
      assertEquals(MergeState.MERGED, details.mergeability().state());
      assertEquals(List.of(), details.problems());
    }
  }

  @Test
  void reviews( ) throws Exception {
    try (FakeServer server = new FakeServer(BitbucketServerTest::answerDetails)) {
      BitbucketServer bitbucket = new BitbucketServer(new JsonClient(), server.uri());
      bitbucket.review(pullRequest(server), "abcdef", ReviewAction.APPROVE, "", false, LOGIN);
      bitbucket.review(pullRequest(server), "abcdef", ReviewAction.REQUEST_CHANGES, "", false, LOGIN);
      bitbucket.review(pullRequest(server), "abcdef", ReviewAction.WITHDRAW, "", false, LOGIN);
      assertEquals(PullRequestServer.NEW_COMMITS, assertThrows(IOException.class,
          ( ) -> bitbucket.review(pullRequest(server), "older", ReviewAction.APPROVE, "", false, LOGIN)).getMessage());

      assertEquals(List.of("{\"status\":\"APPROVED\",\"lastReviewedCommit\":\"abcdef\"}",
          "{\"status\":\"NEEDS_WORK\",\"lastReviewedCommit\":\"abcdef\"}", "{\"status\":\"UNAPPROVED\"}"),
          server.requests("PUT").stream().map(Request::body).toList());
      // Other users with a similar name must not be used
      assertTrue(server.requests("PUT").stream()
          .allMatch(request -> request.resource().equals(PULL_REQUEST + "/participants/user_slug")));
    }
  }

  @Test
  void reviewsWithComment( ) throws Exception {
    try (FakeServer server = new FakeServer(BitbucketServerTest::answerDetails)) {
      BitbucketServer bitbucket = new BitbucketServer(new JsonClient(), server.uri());
      bitbucket.review(pullRequest(server), "abcdef", ReviewAction.APPROVE, "Nice", false, LOGIN);
      bitbucket.review(pullRequest(server), "older", ReviewAction.COMMENT, "Why?", false, LOGIN);
      assertEquals(List.of("/participants/user_slug {\"status\":\"APPROVED\",\"lastReviewedCommit\":\"abcdef\"}"),
          changes(server, "PUT"));
      assertEquals(List.of("/comments {\"text\":\"Nice\"}", "/comments {\"text\":\"Why?\"}"), changes(server, "POST"));
    }
    // Comment is sent with the next try
    try (FakeServer server = new FakeServer(request -> "PUT".equals(request.method())
        ? new Response(409, "{\"errors\":[{\"message\":\"Not allowed.\"}]}") : answerDetails(request))) {
      assertThrows(IOException.class, ( ) -> new BitbucketServer(new JsonClient(), server.uri())
          .review(pullRequest(server), "abcdef", ReviewAction.APPROVE, "Nice", false, LOGIN));
      assertEquals(List.of(), server.requests("POST"));
    }
  }

  @Test
  void people( ) throws Exception {
    try (FakeServer server = new FakeServer(
        request -> page(null, "{ \"name\": \"jane\", \"displayName\": \"Jane Doe\" }"))) {
      assertEquals(List.of(new Person("jane", "Jane Doe", "")),
          new BitbucketServer(new JsonClient(), server.uri()).findPeople(pullRequest(server), "Jane D", LOGIN));
      assertEquals("/rest/api/1.0/users?filter=Jane%20D&limit=10&avatarSize=64", server.requests.get(0).resource());
    }
  }

  @Test
  void collectedComments( ) throws Exception {
    String draft = "\"state\": \"PENDING\", \"createdDate\": 1766000000000,"
        + " \"author\": { \"name\": \"user\", \"displayName\": \"Ben\" } }";
    try (FakeServer server = new FakeServer(request -> request.resource().startsWith(PULL_REQUEST + "/review?avatarSize=64&")
        ? page(null, "{ \"id\": 7, \"text\": \"Reply\", \"parent\": { \"id\": 3 }, " + draft
            + ", { \"id\": 8, \"text\": \"New\", \"anchor\": { \"path\": { \"components\": [ \"src\", \"B.java\" ] },"
            + " \"line\": 5, \"fileType\": \"TO\", \"multilineMarker\": { \"startLine\": 3, \"startLineType\": \"REMOVED\" } }, "
            + draft)
        : answerDetails(request))) {
      PullRequestDetails details = loadDetails(server);
      assertEquals(List.of("1", "2,3,4,7", "8"), details.threads().stream()
          .map(thread -> thread.comments().stream().map(Comment::id).collect(Collectors.joining(","))).toList());
      assertEquals(new Comment("7", CommentKind.GENERAL, new User("Ben", ""), true, true, Instant.ofEpochMilli(1766000000000L),
          new RichText("Reply", "")),
          details.threads().get(1).comments().get(3));
      assertEquals(new Anchor("src/B.java", Side.OLD, 3, Side.NEW, 5, false), details.threads().get(2).anchor());
      assertTrue(details.reviewStarted());
      assertEquals(2, details.drafts());

      BitbucketServer bitbucket = new BitbucketServer(new JsonClient(), server.uri());
      bitbucket.review(pullRequest(server), "abcdef", ReviewAction.APPROVE, "", true, LOGIN);
      bitbucket.review(pullRequest(server), "older", ReviewAction.COMMENT, "", true, LOGIN);
      assertEquals(List.of("/review?version=3 {}",
          "/participants/user_slug {\"status\":\"APPROVED\",\"lastReviewedCommit\":\"abcdef\"}", "/review?version=3 {}"),
          changes(server, "PUT"));
    }
  }

  @Test
  void newComments( ) throws Exception {
    try (FakeServer server = new FakeServer(BitbucketServerTest::answerDetails)) {
      BitbucketServer bitbucket = new BitbucketServer(new JsonClient(), server.uri());
      PullRequest pullRequest = pullRequest(server);
      bitbucket.addComment(pullRequest, "abcdef", new NewComment(
          new Anchor("src/a b/A.java", Side.NEW, 5, Side.NEW, 5, false), "src/a b/A.java", "Text", false), LOGIN);
      bitbucket.addComment(pullRequest, "abcdef", new NewComment(
          new Anchor("src/a b/A.java", Side.OLD, 4, Side.NEW, 6, false), "src/Old.java", "Text", true), LOGIN);
      assertEquals(PullRequestServer.NEW_COMMITS, assertThrows(IOException.class, ( ) -> bitbucket.addComment(pullRequest,
          "older", new NewComment(new Anchor("A", Side.NEW, 5, Side.NEW, 5, false), "A", "Text", false), LOGIN))
              .getMessage());
      bitbucket.reply(pullRequest, "2", "Text", false, LOGIN);
      bitbucket.reply(pullRequest, "2", "Text", true, LOGIN);

      String anchor = "\"anchor\":{\"diffType\":\"EFFECTIVE\",\"path\":\"src/a b/A.java\",";
      assertEquals(List.of(
          "/comments {\"text\":\"Text\"," + anchor + "\"line\":5,\"lineType\":\"ADDED\",\"fileType\":\"TO\"}}",
          "/comments {\"text\":\"Text\",\"state\":\"PENDING\"," + anchor + "\"srcPath\":\"src/Old.java\",\"line\":6,"
              + "\"lineType\":\"CONTEXT\",\"fileType\":\"TO\",\"multilineMarker\":{\"startLine\":4,\"startLineType\":\"REMOVED\"}}}",
          "/comments {\"text\":\"Text\",\"parent\":{\"id\":2}}",
          "/comments {\"text\":\"Text\",\"state\":\"PENDING\",\"parent\":{\"id\":2}}"), changes(server, "POST"));
    }
  }

  @Test
  void changesOfComments( ) throws Exception {
    try (FakeServer server = new FakeServer(BitbucketServerTest::answerDetails)) {
      BitbucketServer bitbucket = new BitbucketServer(new JsonClient(), server.uri());
      PullRequest pullRequest = pullRequest(server);
      bitbucket.editComment(pullRequest, CommentKind.GENERAL, "2", "Text", LOGIN);
      bitbucket.resolve(pullRequest, "2", true, LOGIN);
      // Task
      bitbucket.resolve(pullRequest, "9", true, LOGIN);
      bitbucket.resolve(pullRequest, "9", false, LOGIN);
      bitbucket.deleteComment(pullRequest, CommentKind.GENERAL, "2", LOGIN);
      assertEquals(List.of("/comments/2 {\"text\":\"Text\",\"version\":5}",
          "/comments/2 {\"threadResolved\":true,\"version\":5}", "/comments/9 {\"state\":\"RESOLVED\",\"version\":5}",
          "/comments/9 {\"state\":\"OPEN\",\"version\":5}"), changes(server, "PUT"));
      assertEquals(List.of("/comments/2?version=5 "), changes(server, "DELETE"));
    }
  }

  /**
   * @return Resources relative to the pull request with the content.
   */
  private static List<String> changes( FakeServer server, String method ) {
    return server.requests(method).stream()
        .map(request -> request.resource().replace(PULL_REQUEST, "") + " " + request.body()).toList();
  }

  @Test
  void merge( ) throws Exception {
    try (FakeServer server = new FakeServer(BitbucketServerTest::answerDetails)) {
      BitbucketServer bitbucket = new BitbucketServer(new JsonClient(), server.uri());
      bitbucket.merge(pullRequest(server), "abcdef", new MergeRequest(SQUASH, "Text\n", true), LOGIN);
      bitbucket.merge(pullRequest(server), "abcdef", new MergeRequest(FAST_FORWARD, "", false), LOGIN);
      assertEquals(PullRequestServer.NEW_COMMITS, assertThrows(IOException.class,
          ( ) -> bitbucket.merge(pullRequest(server), "older", new MergeRequest(SQUASH, "", true), LOGIN)).getMessage());

      assertEquals(List.of("{\"strategyId\":\"squash\",\"message\":\"Text\"}", "{\"strategyId\":\"ff-only\"}"),
          server.requests("POST").stream().map(Request::body).toList());
      assertTrue(server.requests("POST").stream()
          .allMatch(request -> request.resource().equals(PULL_REQUEST + "/merge?version=3")));
      // Source branch is part of a fork
      assertEquals(List.of("/rest/branch-utils/1.0/projects/%7Ejane/repos/jobs-fork/branches"
          + " {\"name\":\"refs/heads/feature/x\",\"endPoint\":\"abcdef\"}"),
          server.requests("DELETE").stream().map(request -> request.resource() + " " + request.body()).toList());
    }
  }

  @Test
  void failedMerge( ) throws Exception {
    String error = "{\"errors\":[{\"message\":\"Not allowed.\"}]}";
    MergeRequest request = new MergeRequest(SQUASH, "", true);
    try (FakeServer server = new FakeServer(
        r -> "POST".equals(r.method()) ? new Response(409, error) : answerDetails(r))) {
      assertEquals("Server answered with HTTP 409: Not allowed.", assertThrows(IOException.class,
          ( ) -> new BitbucketServer(new JsonClient(), server.uri()).merge(pullRequest(server), "abcdef", request, LOGIN))
              .getMessage());
      assertEquals(List.of(), server.requests("DELETE"));
    }
    try (FakeServer server = new FakeServer(
        r -> "DELETE".equals(r.method()) ? new Response(400, error) : answerDetails(r))) {
      assertEquals("The pull request was merged, but its source branch was not deleted: "
          + "Server answered with HTTP 400: Not allowed.", assertThrows(IOException.class,
              ( ) -> new BitbucketServer(new JsonClient(), server.uri()).merge(pullRequest(server), "abcdef", request,
                  LOGIN)).getMessage());
    }
  }

  @Test
  void detailsWithoutBuilds( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> request.resource().startsWith("/rest/build-status")
        ? new Response(403, "") : answerDetails(request))) {
      PullRequestDetails details = loadDetails(server);
      assertEquals(List.of("Builds: Server answered with HTTP 403."), details.problems());
      assertEquals(2, details.threads().size());
    }
  }

  private static Comment comment( int id, String author, String text ) {
    return new Comment(String.valueOf(id), CommentKind.GENERAL, new User(author, ""), false, false,
        Instant.ofEpochMilli(1766000000000L), new RichText(text, ""));
  }

  private static PullRequestDetails loadDetails( FakeServer server ) throws Exception {
    return new BitbucketServer(new JsonClient(), server.uri()).loadDetails(pullRequest(server), LOGIN);
  }

  private static PullRequest pullRequest( FakeServer server ) {
    return new PullRequest(new RemoteRepository(ServerType.BITBUCKET_DATA_CENTER, server.uri(), "team", "jobs"), 1,
        "Title", "Jane Doe", "feature/x", "develop", "", "", Instant.EPOCH, false, false, "https://git.example.org/pr/1", false,
        false, Instant.EPOCH, "", PullRequestSummary.EMPTY);
  }

  static Response answerDetails( Request request ) {
    String pullRequest = PULL_REQUEST;
    if ("DELETE".equals(request.method())) {
      return new Response(204, "");
    }
    if (request.resource().equals("/rest/build-status/1.0/commits/stats")) {
      return Response.ok("{ \"older\": { \"failed\": 1 }, \"oldest\": { \"failed\": 0 } }");
    }
    if (!"GET".equals(request.method())) {
      return Response.ok("{}");
    }
    if (request.resource().startsWith("/rest/api/1.0/users?filter=user&")) {
      return page(null, "{ \"name\": \"user2\", \"slug\": \"user2\" }, { \"name\": \"User\", \"slug\": \"user_slug\" }");
    }
    if (request.resource().equals("/rest/api/1.0/projects/team/repos/jobs/settings/pull-requests")) {
      return Response.ok("""
          { "mergeConfig": { "defaultStrategy": { "id": "squash" }, "strategies": [
            { "id": "no-ff", "name": "Merge commit", "enabled": false },
            { "id": "ff-only", "name": "Fast-forward only", "enabled": true },
            { "id": "squash", "name": "Squash", "enabled": true } ] } }
          """);
    }
    String resource = request.resource().replaceFirst("[?](avatarSize=64)?(&limit=100&start=0)?$", "");
    if (resource.equals(pullRequest)) {
      return Response.ok("""
          { "createdDate": 1766000000000, "description": "**Important** <b>change</b>\\n[link](javascript:alert)",
            "state": "OPEN", "version": 3, "fromRef": { "id": "refs/heads/feature/x", "latestCommit": "abcdef",
              "repository": { "slug": "jobs-fork", "project": { "key": "~jane" } } }, "toRef": { "latestCommit": "fedcba" }, "reviewers": [
              { "user": { "name": "anna", "displayName": "Anna", "avatarUrl": "/users/anna/avatar.png?s=64" }, "status": "APPROVED" },
              { "user": { "name": "User", "displayName": "Ben" }, "status": "NEEDS_WORK" },
              { "user": { "name": "carl", "displayName": "Carl" }, "status": "UNAPPROVED" } ],
            "author": { "user": { "name": "jane", "displayName": "Jane Doe" } },
            "participants": [ { "user": { "name": "dora", "displayName": "Dora" }, "status": "UNAPPROVED" } ] }
          """);
    }
    if (resource.equals(pullRequest + "/merge")) {
      return Response.ok("""
          { "canMerge": false, "conflicted": false, "vetoes": [
            { "summaryMessage": "Not enough approvals", "detailedMessage": "You need 2 approvals." } ] }
          """);
    }
    if (resource.equals("/rest/build-status/1.0/commits/abcdef")) {
      return page(null, """
          { "state": "SUCCESSFUL", "key": "1", "name": "Build #1", "url": "https://ci.example.org/1",
            "dateAdded": 1766000000000 },
          { "state": "INPROGRESS", "key": "sonar", "url": "https://ci.example.org/2" }
          """);
    }
    if (resource.equals("/rest/build-status/1.0/commits/older")) {
      return page(null, "{ \"state\": \"FAILED\", \"key\": \"0\", \"name\": \"Build #0\", \"url\": \"https://ci.example.org/0\","
          + " \"dateAdded\": 1765000000000 }");
    }
    if (resource.equals(pullRequest + "/activities")) {
      return page(null, activity("ADDED", "", comment(3, "Jane", "Because", "")) + ","
          + activity("DELETED", "", comment(5, "Anna", "Deleted", "")) + ","
          + "{ \"action\": \"APPROVED\" },"
          + activity("ADDED", "\"commentAnchor\": { \"path\": \"src/A.java\", \"line\": 12, \"orphaned\": false },",
              comment(2, "Anna", "Why?", comment(3, "Jane", "Because", comment(4, "Anna", "OK", ""))))
          + "," + activity("ADDED", "", comment(1, "Ben", "General", "")));
    }
    if (resource.equals(pullRequest + "/review")) {
      return page(null, "");
    }
    if (resource.startsWith(pullRequest + "/comments/")) {
      return Response.ok("{ \"version\": 5, \"severity\": \"" + (resource.endsWith("/9") ? "BLOCKER" : "NORMAL") + "\" }");
    }
    if (resource.startsWith(pullRequest + "/diff/src/a%20b/A.java?contextLines=0&withComments=false&srcPath=src")) {
      return Response.ok("""
          { "diffs": [ { "hunks": [ { "segments": [
            { "type": "REMOVED", "lines": [ { "source": 4, "destination": 5 } ] },
            { "type": "ADDED", "lines": [ { "source": 5, "destination": 5 } ] } ] } ] } ] }
          """);
    }
    if (resource.equals(pullRequest + "/commits")) {
      return page(null, "{ \"id\": \"abcdef\", \"displayId\": \"abc\", \"message\": \"Subject\\n\\nBody\","
          + " \"author\": { \"name\": \"Jane Doe\", \"avatarUrl\": \"https://avatars.example.org/jane\" }, \"authorTimestamp\": 1766000000000 }," + commit("older") + "," + commit("oldest"));
    }
    return new Response(404, "");
  }

  private static String commit( String id ) {
    return "{ \"id\": \"" + id + "\", \"displayId\": \"" + id + "\", \"message\": \"Subject\","
        + " \"author\": { \"name\": \"Jane Doe\" }, \"authorTimestamp\": 1765000000000 }";
  }

  private static String activity( String commentAction, String anchor, String comment ) {
    return "{ \"action\": \"COMMENTED\", \"commentAction\": \"" + commentAction + "\"," + anchor + " \"comment\": "
        + comment + " }";
  }

  private static String comment( int id, String author, String text, String reply ) {
    return "{ \"id\": " + id + ", \"text\": \"" + text + "\", \"createdDate\": 1766000000000, \"threadResolved\": "
        + (id == 2) + ", \"author\": { \"displayName\": \"" + author + "\" }, \"comments\": [" + reply + "] }";
  }

  static Response answer( Request request ) {
    String resource = request.resource();
    if (resource.equals("/rest/build-status/1.0/commits/stats")) {
      // Failed build of an older commit doesn't matter
      return Response.ok("{\"commit1b\":{\"successful\":2,\"failed\":0,\"inProgress\":1},"
          + "\"commit1a\":{\"successful\":3,\"failed\":1,\"cancelled\":1,\"inProgress\":1,\"unknown\":0}}");
    }
    if (resource.contains("/commits?")) {
      return page(null, resource.contains("/2/") ? "{\"id\":\"commit2\"}"
          : "{\"id\":\"commit1\"},{\"id\":\"commit1b\"},{\"id\":\"commit1a\"}");
    }
    if (resource.contains("role=AUTHOR")) {
      return page(null, pullRequest(10, 1));
    }
    if (resource.contains("role=REVIEWER&participantStatus=UNAPPROVED")) {
      return page(null, pullRequest(20, 1));
    }
    if (resource.startsWith("/rest/api/1.0/projects/team/repos/jobs/pull-requests?state=OPEN")) {
      return resource.endsWith("start=0") ? page(25, pullRequest(10, 1))
          : resource.endsWith("start=25") ? page(null, pullRequest(10, 2)) : new Response(400, "");
    }
    if (resource.startsWith("/rest/api/1.0/projects/team/repos/hub/pull-requests?state=OPEN")) {
      return page(null, pullRequest(20, 1));
    }
    return new Response(404, "{\"errors\":[{\"message\":\"Repository does not exist.\"}]}");
  }

  private static Response page( Integer nextPageStart, String pullRequest ) {
    return Response.ok("{\"values\":[" + pullRequest + "],\"isLastPage\":" + (nextPageStart == null)
        + ",\"nextPageStart\":" + nextPageStart + "}");
  }

  private static String pullRequest( int repositoryID, int id ) {
    return pullRequest(repositoryID, repositoryID, id);
  }

  private static String pullRequest( int sourceRepositoryID, int repositoryID, int id ) {
    return "{\"id\":" + id + ",\"title\":\"Title " + id + "\",\"createdDate\":1765000000000,\"updatedDate\":1766000000000,"
        + "\"properties\":{\"commentCount\":2},\"reviewers\":["
        + "{\"user\":{\"displayName\":\"Anna\"},\"status\":\"APPROVED\"},{\"user\":{\"displayName\":\"Ben\"},\"status\":\"NEEDS_WORK\"}],"
        + "\"author\":{\"user\":{\"name\":\"jane\",\"displayName\":\"Jane Doe\",\"avatarUrl\":\"/users/jane/avatar.png?s=64\"}},"
        + "\"fromRef\":{\"latestCommit\":\"commit" + id + "\",\"displayId\":\"feature/x\",\"repository\":{\"id\":" + sourceRepositoryID + "}},\"toRef\":{\"latestCommit\":\"target\",\"displayId\":\"develop\",\"repository\":{\"id\":"
        + repositoryID + "}},\"links\":{\"self\":[{\"href\":\"https://git.example.org/pr/" + repositoryID + "/" + id
        + "\"}]}}";
  }

  private List<PullRequest> load( FakeServer server, String... names ) throws Exception {
    URI uri = server.uri();
    return new BitbucketServer(new JsonClient(), uri).load(List.of(names).stream()
        .map(name -> new RemoteRepository(ServerType.BITBUCKET_DATA_CENTER, uri, "team", name)).toList(), LOGIN,
        problems::add);
  }
}
