package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentKind;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;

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
   * @return Details, their merge state may still be {@link PullRequestDetails.MergeState#CHECKING}.
   * @throws IOException If the pull request can't be read. Problems with single details are part of the result.
   */
  PullRequestDetails loadDetails( PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException;

  /**
   * Waits until the server has checked whether the pull request can be merged. This may take several seconds.
   */
  Mergeability loadMergeability( PullRequest pullRequest, ServerLogin login ) throws IOException, InterruptedException;

  /**
   * @param commits See {@link PullRequestDetails#unloadedBuilds}.
   */
  List<Check> loadBuilds( Collection<String> commits, ServerLogin login ) throws IOException, InterruptedException;

  /**
   * @param headCommit Commit that was shown to the user, lines may be different in newer commits.
   */
  void addComment( PullRequest pullRequest, String headCommit, NewComment comment, ServerLogin login )
    throws IOException, InterruptedException;

  void reply( PullRequest pullRequest, String threadID, String text, boolean draft, ServerLogin login )
    throws IOException, InterruptedException;

  void editComment( PullRequest pullRequest, CommentKind kind, String commentID, String text, ServerLogin login )
    throws IOException, InterruptedException;

  void deleteComment( PullRequest pullRequest, CommentKind kind, String commentID, ServerLogin login )
    throws IOException, InterruptedException;

  /**
   * @param resolved <code>false</code> to open the thread again.
   */
  void resolve( PullRequest pullRequest, String threadID, boolean resolved, ServerLogin login )
    throws IOException, InterruptedException;

  /**
   * @param query Part of the login or name.
   * @return First users who match.
   */
  List<Person> findPeople( PullRequest pullRequest, String query, ServerLogin login )
    throws IOException, InterruptedException;

  /**
   * Stores a picture for a comment. It can't be deleted.
   *
   * @return Address of the picture.
   */
  String uploadPicture( PullRequest pullRequest, byte[] png, ServerLogin login )
    throws IOException, InterruptedException;

  /**
   * Changes the review of the user. Except when the review is withdrawn, collected comments are published.
   *
   * @param headCommit Commit that was shown to the user. Newer commits must not be reviewed without being noticed.
   * @param comment Comment on the whole pull request, may be empty. Not used if the review is withdrawn.
   * @param reviewStarted <code>true</code> if there are collected comments.
   */
  void review( PullRequest pullRequest, String headCommit, ReviewAction action, String comment, boolean reviewStarted,
      ServerLogin login ) throws IOException, InterruptedException;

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
