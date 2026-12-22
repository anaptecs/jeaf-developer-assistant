package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Request;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;

class BitbucketServerTest {
  private static final ServerLogin LOGIN = new ServerLogin("user", "secret");

  private final List<String> problems = new ArrayList<>();

  @Test
  void pullRequests( ) throws Exception {
    try (FakeServer server = new FakeServer(BitbucketServerTest::answer)) {
      List<PullRequest> pullRequests = load(server, "jobs", "missing", "hub");

      assertEquals(List.of("team/jobs#1", "team/jobs#2", "team/hub#1"), pullRequests.stream()
          .map(pullRequest -> pullRequest.repository().fullName() + "#" + pullRequest.number()).toList());
      PullRequest first = pullRequests.get(0);
      assertEquals(new PullRequest(first.repository(), 1, "Title 1", "Jane Doe", "feature/x", "develop",
          Instant.ofEpochMilli(1766000000000L), false, false, "https://git.example.org/pr/10/1", true, false), first);
      // Same ID as in repository "jobs", but only this one is waiting for a review
      assertEquals(List.of(false, false, true), pullRequests.stream().map(PullRequest::waitingForMyReview).toList());
      assertEquals(List.of(true, false, false), pullRequests.stream().map(PullRequest::createdByMe).toList());
      assertEquals(List.of("team/missing: Server answered with HTTP 404: Repository does not exist."), problems);
      // user:secret
      assertTrue(server.requests.stream().allMatch(request -> "Basic dXNlcjpzZWNyZXQ=".equals(request.authorization())));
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
    try (FakeServer server = new FakeServer(request -> page(null, pullRequest(99, 10, 1)))) {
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
                : "/rest/api/1.0/projects/team/repos/jobs/pull-requests")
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

  static Response answer( Request request ) {
    String resource = request.resource();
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
    return "{\"id\":" + id + ",\"title\":\"Title " + id + "\",\"updatedDate\":1766000000000,"
        + "\"author\":{\"user\":{\"name\":\"jane\",\"displayName\":\"Jane Doe\"}},"
        + "\"fromRef\":{\"displayId\":\"feature/x\",\"repository\":{\"id\":" + sourceRepositoryID + "}},\"toRef\":{\"displayId\":\"develop\",\"repository\":{\"id\":"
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
