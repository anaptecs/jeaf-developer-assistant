package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.SubMonitor;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;

/**
 * Loads pull requests from the servers and changes them there.
 */
final class PullRequestLoader {
  private static final int CANCEL_INTERVAL_MILLIS = 200;

  private record ServerResult(List<PullRequest> pullRequests, List<String> problems) {
  }

  private final Logins logins;

  private final URI gitHubAPI;

  private final JsonClient client = new JsonClient();

  PullRequestLoader( Logins logins, URI gitHubAPI ) {
    this.logins = logins;
    this.gitHubAPI = gitHubAPI;
  }

  /**
   * Loads the open pull requests from all servers at the same time. A problem with one server doesn't affect the
   * others.
   */
  LoadResult load( WorkspaceRepositories workspace, IProgressMonitor monitor ) throws InterruptedException {
    Map<URI, List<RemoteRepository>> servers = workspace.repositories().keySet().stream()
        .collect(Collectors.groupingBy(RemoteRepository::server, LinkedHashMap::new, Collectors.toList()));
    List<PullRequest> pullRequests = new ArrayList<>();
    List<String> problems = new ArrayList<>();
    SubMonitor progress = SubMonitor.convert(monitor, servers.size());
    ExecutorService executor = Executors.newCachedThreadPool();
    try {
      List<Future<ServerResult>> results = new ArrayList<>();
      servers.forEach((server, repositories) -> results.add(executor.submit(( ) -> load(server, repositories))));
      for (Future<ServerResult> future : results) {
        ServerResult result = get(future, progress);
        pullRequests.addAll(result.pullRequests());
        problems.addAll(result.problems());
        progress.worked(1);
      }
    }
    finally {
      executor.shutdownNow();
    }
    workspace.unsupportedRemotes()
        .forEach(remote -> problems.add(remote + ": Only GitHub and Bitbucket Data Center are supported."));
    // A moved repository may be part of the workspace with its old and its new address
    Set<String> urls = new HashSet<>();
    pullRequests.removeIf(pullRequest -> !urls.add(pullRequest.webURL()));
    pullRequests.sort(Comparator.comparing(PullRequest::created).reversed());
    return new LoadResult(pullRequests, problems, workspace);
  }

  private static ServerResult get( Future<ServerResult> future, IProgressMonitor monitor ) throws InterruptedException {
    while (true) {
      if (monitor.isCanceled()) {
        throw new OperationCanceledException();
      }
      try {
        return future.get(CANCEL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
      }
      catch (TimeoutException e) {
        // Check again whether loading was cancelled
      }
      catch (ExecutionException e) {
        throw new IllegalStateException(e.getCause());
      }
    }
  }

  private ServerResult load( URI server, List<RemoteRepository> repositories ) throws InterruptedException {
    List<PullRequest> pullRequests = new ArrayList<>();
    List<String> problems = new ArrayList<>();
    String host = server.getHost();
    try {
      Optional<ServerLogin> login;
      // User may be asked for the password of the secure storage, but only once
      synchronized (logins) {
        login = logins.find(server);
      }
      if (login.isPresent()) {
        pullRequests.addAll(connect(server, repositories.get(0).serverType()).load(repositories, login.get(),
            problem -> problems.add(host + ": " + problem)));
      }
      else {
        problems.add(host + ": No login stored in EGit for " + server + ".");
      }
    }
    // Runtime exceptions are caused by answers with an unexpected structure
    catch (IOException | RuntimeException e) {
      ILog.of(PullRequestLoader.class).error("Unable to load pull requests from " + server, e);
      problems.add(host + ": " + (e.getMessage() != null ? e.getMessage() : e.toString()));
    }
    return new ServerResult(pullRequests, problems);
  }

  /**
   * @return Picture of the author.
   */
  byte[] loadPicture( PullRequest pullRequest ) throws IOException, InterruptedException {
    return client.getPicture(URI.create(pullRequest.authorPicture()));
  }

  PullRequestDetails loadDetails( PullRequest pullRequest ) throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    return connect(repository.server(), repository.serverType()).loadDetails(pullRequest,
        logins.get(repository.server()));
  }

  Mergeability loadMergeability( PullRequest pullRequest ) throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    return connect(repository.server(), repository.serverType()).loadMergeability(pullRequest,
        logins.get(repository.server()));
  }

  List<Check> loadBuilds( PullRequest pullRequest, Collection<String> commits )
    throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    return connect(repository.server(), repository.serverType()).loadBuilds(commits, logins.get(repository.server()));
  }

  List<Person> findPeople( PullRequest pullRequest, String query ) throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    return connect(repository.server(), repository.serverType()).findPeople(pullRequest, query,
        logins.get(repository.server()));
  }

  String uploadPicture( PullRequest pullRequest, byte[] png ) throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    return connect(repository.server(), repository.serverType()).uploadPicture(pullRequest, png,
        logins.get(repository.server()));
  }

  interface Change {
    void run( PullRequestServer server, ServerLogin login ) throws IOException, InterruptedException;
  }

  void change( PullRequest pullRequest, Change change ) throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    change.run(connect(repository.server(), repository.serverType()), logins.get(repository.server()));
  }

  private PullRequestServer connect( URI server, ServerType type ) {
    return switch (type) {
      case GITHUB -> new GitHubServer(client, gitHubAPI);
      case BITBUCKET_DATA_CENTER -> new BitbucketServer(client, server);
    };
  }
}
