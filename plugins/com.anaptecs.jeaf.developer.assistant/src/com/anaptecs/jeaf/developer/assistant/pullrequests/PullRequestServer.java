package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;

/**
 * API of a server.
 */
interface PullRequestServer {
  String NEW_COMMITS = "The source branch contains new commits. Open the pull request again to see them.";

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

  /**
   * Changes the review of the user.
   *
   * @param headCommit Commit that was shown to the user. Newer commits must not be reviewed without being noticed.
   * @param comment Comment, only used if changes are requested.
   */
  void review( PullRequest pullRequest, String headCommit, ReviewAction action, String comment, ServerLogin login )
    throws IOException, InterruptedException;

  /**
   * Merges the pull request if the server allows it. Permissions to bypass rules are not used.
   *
   * @param headCommit Commit that was shown to the user. Newer commits must not be merged without being noticed.
   */
  void merge( PullRequest pullRequest, String headCommit, MergeRequest request, ServerLogin login )
    throws IOException, InterruptedException;

  static void checkHeadCommit( String expected, String actual ) throws IOException {
    if (!expected.equals(actual)) {
      throw new IOException(NEW_COMMITS);
    }
  }

  static IOException branchNotDeleted( IOException cause ) {
    return new IOException("The pull request was merged, but its source branch was not deleted: " + cause.getMessage(),
        cause);
  }
}
