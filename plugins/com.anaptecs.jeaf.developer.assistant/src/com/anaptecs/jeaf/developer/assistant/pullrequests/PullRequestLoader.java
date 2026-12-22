package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.core.runtime.SubMonitor;

import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;

/**
 * Loads pull requests from the servers and changes them there.
 */
final class PullRequestLoader {
  private final Logins logins;

  private final URI gitHubAPI;

  private final JsonClient client = new JsonClient();

  PullRequestLoader( Logins logins, URI gitHubAPI ) {
    this.logins = logins;
    this.gitHubAPI = gitHubAPI;
  }

  /**
   * Loads the open pull requests from all servers. A problem with one server doesn't affect the others.
   */
  LoadResult load( WorkspaceRepositories workspace, IProgressMonitor monitor ) throws InterruptedException {
    Map<URI, List<RemoteRepository>> servers = workspace.repositories().keySet().stream()
        .collect(Collectors.groupingBy(RemoteRepository::server, LinkedHashMap::new, Collectors.toList()));
    List<PullRequest> pullRequests = new ArrayList<>();
    List<String> problems = new ArrayList<>();
    SubMonitor progress = SubMonitor.convert(monitor, servers.size());
    for (Map.Entry<URI, List<RemoteRepository>> server : servers.entrySet()) {
      if (progress.isCanceled()) {
        throw new OperationCanceledException();
      }
      String host = server.getKey().getHost();
      progress.subTask(host);
      try {
        Optional<ServerLogin> login = logins.find(server.getKey());
        if (login.isPresent()) {
          pullRequests.addAll(connect(server.getKey(), server.getValue().get(0).serverType())
              .load(server.getValue(), login.get(), problem -> problems.add(host + ": " + problem)));
        }
        else {
          problems.add(host + ": No login stored in EGit for " + server.getKey() + ".");
        }
      }
      // Runtime exceptions are caused by answers with an unexpected structure
      catch (IOException | RuntimeException e) {
        ILog.of(PullRequestLoader.class).error("Unable to load pull requests from " + server.getKey(), e);
        problems.add(host + ": " + (e.getMessage() != null ? e.getMessage() : e.toString()));
      }
      progress.worked(1);
    }
    workspace.unsupportedRemotes()
        .forEach(remote -> problems.add(remote + ": Only GitHub and Bitbucket Data Center are supported."));
    // A moved repository may be part of the workspace with its old and its new address
    Set<String> urls = new HashSet<>();
    pullRequests.removeIf(pullRequest -> !urls.add(pullRequest.webURL()));
    pullRequests.sort(Comparator.comparing(PullRequest::created).reversed());
    return new LoadResult(pullRequests, problems, workspace);
  }

  /**
   * @return Picture of the author.
   */
  byte[] loadPicture( PullRequest pullRequest ) throws IOException, InterruptedException {
    URI server = pullRequest.repository().server();
    return client.getPicture(URI.create(pullRequest.authorPicture()), server, logins.get(server).asBasic());
  }

  PullRequestDetails loadDetails( PullRequest pullRequest ) throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    return connect(repository.server(), repository.serverType()).loadDetails(pullRequest,
        logins.get(repository.server()));
  }

  void review( PullRequest pullRequest, String headCommit, ReviewAction action, String comment )
    throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    connect(repository.server(), repository.serverType()).review(pullRequest, headCommit, action, comment,
        logins.get(repository.server()));
  }

  void merge( PullRequest pullRequest, String headCommit, MergeRequest request )
    throws IOException, InterruptedException {
    RemoteRepository repository = pullRequest.repository();
    connect(repository.server(), repository.serverType()).merge(pullRequest, headCommit, request,
        logins.get(repository.server()));
  }

  private PullRequestServer connect( URI server, ServerType type ) {
    return switch (type) {
      case GITHUB -> new GitHubServer(client, gitHubAPI);
      case BITBUCKET_DATA_CENTER -> new BitbucketServer(client, server);
    };
  }
}
