package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;

class PullRequestLoaderTest {
  private static final Logins LOGIN = server -> Optional.of(new ServerLogin("user", "secret"));

  @Test
  void problemOfOneServerDoesNotAffectOthers( ) throws Exception {
    try (FakeServer bitbucket = new FakeServer(BitbucketServerTest::answer);
        FakeServer gitHub = new FakeServer(request -> new Response(401, ""))) {
      LoadResult result = new PullRequestLoader(LOGIN, gitHub.uri()).load(workspace(bitbucket), new NullProgressMonitor());

      assertEquals(1, result.pullRequests().size());
      assertEquals(2, result.workspace().repositories().size());
      assertEquals(
          List.of("github.com: Login stored in EGit was rejected (HTTP 401).",
              "https://gitlab.com/a/b.git: Only GitHub and Bitbucket Data Center are supported."),
          result.problems());
    }
  }

  @Test
  void missingLogin( ) throws Exception {
    try (FakeServer bitbucket = new FakeServer(BitbucketServerTest::answer)) {
      Logins onlyBitbucket = server -> "github.com".equals(server.getHost()) ? Optional.empty() : LOGIN.find(server);
      LoadResult result =
          new PullRequestLoader(onlyBitbucket, GitHubServer.API).load(workspace(bitbucket), new NullProgressMonitor());

      assertEquals(1, result.pullRequests().size());
      assertEquals("github.com: No login stored in EGit for https://github.com.", result.problems().get(0));
    }
  }

  @Test
  void unexpectedAnswer( ) throws Exception {
    try (FakeServer bitbucket = new FakeServer(request -> Response.ok("{}"))) {
      LoadResult result = new PullRequestLoader(LOGIN, GitHubServer.API).load(
          new WorkspaceRepositories(Map.of(repository(bitbucket), List.of()), Set.of()), new NullProgressMonitor());
      assertEquals(0, result.pullRequests().size());
      assertEquals(1, result.problems().size());
    }
  }

  @Test
  void repositoryWithOldAndNewAddress( ) throws Exception {
    try (FakeServer bitbucket = new FakeServer(request -> request.resource().contains("/repos/old-hub/")
        ? Response.redirect(request.resource().replace("old-hub", "hub")) : BitbucketServerTest.answer(request))) {
      RemoteRepository oldAddress =
          new RemoteRepository(ServerType.BITBUCKET_DATA_CENTER, bitbucket.uri(), "team", "old-hub");
      LoadResult result = new PullRequestLoader(LOGIN, GitHubServer.API).load(
          new WorkspaceRepositories(Map.of(repository(bitbucket), List.of(), oldAddress, List.of()), Set.of()),
          new NullProgressMonitor());
      assertEquals(1, result.pullRequests().size());
      assertEquals(List.of(), result.problems());
    }
  }

  @Test
  void pictureFromAnotherServer( ) throws Exception {
    try (FakeServer other = new FakeServer(request -> Response.ok("picture"));
        FakeServer bitbucket = new FakeServer(request -> Response.redirect(other.uri() + "/jane.png"))) {
      PullRequest pullRequest = new PullRequest(repository(bitbucket), 1, "Title", "Jane", "feature/x", "main",
          Instant.EPOCH, false, false, "https://git.example.org/pr/1", false, false, Instant.EPOCH,
          bitbucket.uri() + "/avatar.png", PullRequestSummary.EMPTY);
      assertEquals("picture", new String(new PullRequestLoader(LOGIN, GitHubServer.API).loadPicture(pullRequest)));
      assertEquals("Basic dXNlcjpzZWNyZXQ=", bitbucket.requests.get(0).authorization());
      // Login must not be sent to the other server
      assertNull(other.requests.get(0).authorization());
    }
  }

  private static WorkspaceRepositories workspace( FakeServer bitbucket ) {
    Map<RemoteRepository, List<LocalRepository>> repositories = new LinkedHashMap<>();
    repositories.put(new RemoteRepository(ServerType.GITHUB, URI.create("https://github.com"), "anaptecs", "a"), List.of());
    repositories.put(repository(bitbucket), List.of());
    return new WorkspaceRepositories(repositories, Set.of("https://gitlab.com/a/b.git"));
  }

  private static RemoteRepository repository( FakeServer bitbucket ) {
    return new RemoteRepository(ServerType.BITBUCKET_DATA_CENTER, bitbucket.uri(), "team", "hub");
  }
}
