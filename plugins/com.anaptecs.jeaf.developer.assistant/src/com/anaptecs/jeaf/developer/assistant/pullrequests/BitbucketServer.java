package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * REST API of Bitbucket Data Center. One request per repository is needed, therefore some of them are sent in parallel.
 */
final class BitbucketServer implements PullRequestServer {
  private static final int PARALLEL_REQUESTS = 6;

  private final JsonClient client;

  private final URI server;

  BitbucketServer( JsonClient client, URI server ) {
    this.client = client;
    this.server = server;
  }

  @Override
  public List<PullRequest> load( List<RemoteRepository> repositories, ServerLogin login, Consumer<String> problems )
    throws IOException, InterruptedException {
    // Also shows whether the login works, before the requests for the repositories are sent.
    Set<String> createdByMe = keys(loadPages("dashboard/pull-requests?state=OPEN&role=AUTHOR", login));
    Set<String> waitingForMyReview =
        keys(loadPages("dashboard/pull-requests?state=OPEN&role=REVIEWER&participantStatus=UNAPPROVED", login));

    ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS);
    try {
      List<Callable<List<JsonObject>>> requests = new ArrayList<>();
      for (RemoteRepository repository : repositories) {
        requests.add(( ) -> loadPages("projects/" + encode(repository.owner()) + "/repos/" + encode(repository.name())
            + "/pull-requests?state=OPEN", login));
      }
      List<Future<List<JsonObject>>> responses = executor.invokeAll(requests);

      List<PullRequest> pullRequests = new ArrayList<>();
      for (int i = 0; i < repositories.size(); i++) {
        RemoteRepository repository = repositories.get(i);
        try {
          for (JsonObject pullRequest : responses.get(i).get()) {
            pullRequests.add(toPullRequest(repository, pullRequest, createdByMe, waitingForMyReview));
          }
        }
        catch (ExecutionException e) {
          if (!(e.getCause() instanceof IOException)) {
            throw new IOException(repository.fullName() + ": " + e.getCause(), e.getCause());
          }
          problems.accept(repository.fullName() + ": " + e.getCause().getMessage());
        }
      }
      return pullRequests;
    }
    finally {
      executor.shutdownNow();
    }
  }

  private List<JsonObject> loadPages( String resource, ServerLogin login ) throws IOException, InterruptedException {
    List<JsonObject> values = new ArrayList<>();
    int start = 0;
    boolean lastPage;
    do {
      JsonObject page = client.get(URI.create(server + "/rest/api/1.0/" + resource + "&limit=100&start=" + start),
          login.asBasic());
      for (JsonElement value : page.getAsJsonArray("values")) {
        values.add(value.getAsJsonObject());
      }
      lastPage = page.get("isLastPage").getAsBoolean();
      if (!lastPage) {
        int nextStart = page.get("nextPageStart").getAsInt();
        if (nextStart <= start) {
          throw new IOException("Server always returns the same page.");
        }
        start = nextStart;
      }
    }
    while (!lastPage);
    return values;
  }

  private static String encode( String pathSegment ) {
    return URLEncoder.encode(pathSegment, StandardCharsets.UTF_8).replace("+", "%20");
  }

  private static Set<String> keys( List<JsonObject> pullRequests ) {
    Set<String> keys = new HashSet<>();
    pullRequests.forEach(pullRequest -> keys.add(key(pullRequest)));
    return keys;
  }

  /**
   * IDs of pull requests are only unique within their repository.
   */
  private static String key( JsonObject pullRequest ) {
    return repositoryID(pullRequest, "toRef") + "#" + pullRequest.get("id").getAsInt();
  }

  private static int repositoryID( JsonObject pullRequest, String ref ) {
    return pullRequest.getAsJsonObject(ref).getAsJsonObject("repository").get("id").getAsInt();
  }

  private static PullRequest toPullRequest( RemoteRepository repository, JsonObject pullRequest,
      Set<String> createdByMe, Set<String> waitingForMyReview ) {
    String key = key(pullRequest);
    // Drafts are supported since Bitbucket 8.18
    boolean draft = pullRequest.has("draft") && pullRequest.get("draft").getAsBoolean();
    boolean fromFork = repositoryID(pullRequest, "fromRef") != repositoryID(pullRequest, "toRef");
    return new PullRequest(repository, pullRequest.get("id").getAsInt(), pullRequest.get("title").getAsString(),
        pullRequest.getAsJsonObject("author").getAsJsonObject("user").get("displayName").getAsString(),
        pullRequest.getAsJsonObject("fromRef").get("displayId").getAsString(),
        pullRequest.getAsJsonObject("toRef").get("displayId").getAsString(),
        Instant.ofEpochMilli(pullRequest.get("updatedDate").getAsLong()), draft, fromFork,
        pullRequest.getAsJsonObject("links").getAsJsonArray("self").get(0).getAsJsonObject().get("href").getAsString(),
        createdByMe.contains(key), waitingForMyReview.contains(key));
  }
}
