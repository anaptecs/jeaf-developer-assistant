package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/**
 * API of a server.
 */
interface PullRequestServer {
  /**
   * @param repositories Repositories of the server.
   * @param login Login of the user.
   * @param problems Receives messages about repositories that can't be read.
   * @return Open pull requests of the repositories.
   * @throws IOException If no pull requests can be read from the server at all.
   */
  List<PullRequest> load( List<RemoteRepository> repositories, ServerLogin login, Consumer<String> problems )
    throws IOException, InterruptedException;

  /**
   * @throws IOException If the pull request can't be read. Problems with single details are part of the result.
   */
  PullRequestDetails loadDetails( PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException;
}
