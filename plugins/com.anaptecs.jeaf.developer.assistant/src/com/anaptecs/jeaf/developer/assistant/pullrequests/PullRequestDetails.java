package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Builds;

/**
 * Details of a pull request that are only loaded when it is opened.
 *
 * @param headCommit Last commit of the source branch.
 * @param targetCommit Last commit of the target branch, empty if it is unknown.
 * @param myReview Review of the user or <code>null</code> if the user has neither approved nor requested changes.
 * @param mergeOptions <code>null</code> if the options could not be loaded.
 * @param unloadedBuilds Earlier commits whose builds are only loaded on demand, newest first.
 * @param commits Commits, newest first.
 * @param people Author, reviewers and authors of comments, without teams and deleted accounts.
 * @param reviewStarted <code>true</code> if the user has collected comments that are not visible to others yet.
 * @param problems Messages about details that are missing or incomplete.
 */
record PullRequestDetails(RichText description, String headCommit, String targetCommit, List<Reviewer> reviewers,
    ReviewStatus myReview, Mergeability mergeability, MergeOptions mergeOptions, List<Check> checks,
    Map<String, Builds> unloadedBuilds, List<CommentThread> threads, List<Commit> commits, List<Person> people,
    boolean reviewStarted, List<String> problems) {

  /**
   * @return <code>true</code> if the pull request is neither merged nor closed.
   */
  boolean open( ) {
    return mergeability.state() != MergeState.MERGED && mergeability.state() != MergeState.CLOSED;
  }

  PullRequestDetails withMergeability( Mergeability newMergeability ) {
    return new PullRequestDetails(description, headCommit, targetCommit, reviewers, myReview, newMergeability,
        mergeOptions, checks, unloadedBuilds, threads, commits, people, reviewStarted, problems);
  }

  /**
   * @return Hints that don't prevent the merge.
   */
  List<String> mergeWarnings( ) {
    List<String> warnings = new ArrayList<>(mergeability.reasons());
    String reviewersWithChanges = reviewers.stream()
        .filter(reviewer -> reviewer.status() == ReviewStatus.CHANGES_REQUESTED).map(Reviewer::name)
        .collect(Collectors.joining(", "));
    if (!reviewersWithChanges.isEmpty()) {
      warnings.add("Changes requested by " + reviewersWithChanges + ".");
    }
    return warnings;
  }

  record Reviewer(User user, ReviewStatus status) {
    String name( ) {
      return user.name();
    }
  }

  /**
   * Reviewers are shown in this order.
   */
  enum ReviewStatus {
    APPROVED("Approved"), CHANGES_REQUESTED("Changes requested"), COMMENTED("Commented"), DISMISSED("Review dismissed"),
    PENDING("Review pending");

    final String label;

    ReviewStatus( String label ) {
      this.label = label;
    }
  }

  /**
   * @param reasons Explain why the pull request can't be merged.
   */
  record Mergeability(MergeState state, List<String> reasons) {
  }

  enum MergeState {
    MERGEABLE("Can be merged"), BLOCKED("Can't be merged yet"), CONFLICTS("Has conflicts with the target branch"),
    UNKNOWN("Unknown"), MERGED("Merged"), CLOSED("Closed"),
    /**
     * Loaded separately, see {@link PullRequestServer#loadMergeability}.
     */
    CHECKING("Checking...");

    final String label;

    MergeState( String label ) {
      this.label = label;
    }
  }

  /**
   * Build or other check.
   *
   * @param url Page with the result, may be empty.
   * @param job Same value for all builds of the same job.
   * @param finished <code>null</code> if it is unknown or the build is still running.
   * @param earlier <code>true</code> if the build doesn't belong to the last commit.
   */
  record Check(String name, CheckState state, String url, String job, Instant finished, boolean earlier) {
    /**
     * Running builds are first, because they will finish last. Skipped ones are last, because they have no result.
     */
    static final Comparator<Check> NEWEST_FIRST =
        Comparator.comparing(( Check check ) -> check.state() == CheckState.SKIPPED)
            .thenComparing(check -> check.state() != CheckState.RUNNING)
            .thenComparing(Check::finished, Comparator.nullsLast(Comparator.reverseOrder()));
  }

  enum CheckState {
    SUCCESSFUL("Successful"), FAILED("Failed"), RUNNING("Running"), CANCELLED("Cancelled"), SKIPPED("Skipped"),
    UNKNOWN("Unknown");

    final String label;

    CheckState( String label ) {
      this.label = label;
    }
  }

  /**
   * @return Number of comments that are not visible to others yet.
   */
  long drafts( ) {
    return threads.stream().flatMap(thread -> thread.comments().stream()).filter(Comment::draft).count();
  }

  /**
   * @param anchor <code>null</code> for comments on the whole pull request.
   * @param comments Comment followed by its replies.
   */
  record CommentThread(String id, Anchor anchor, boolean resolved, List<Comment> comments) {
  }

  /**
   * Version of a file.
   */
  enum Side {
    OLD, NEW
  }

  /**
   * Commented lines.
   *
   * @param startLine First line, same as the last one if only one line is commented.
   * @param line Last line or 0 if the whole file is commented.
   * @param outdated <code>true</code> if the line is no longer part of the changes.
   */
  record Anchor(String path, Side startSide, int startLine, Side side, int line, boolean outdated) {
    String fileName( ) {
      return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * @return Folder or an empty string.
     */
    String folder( ) {
      return path.substring(0, Math.max(0, path.lastIndexOf('/')));
    }

    boolean isRange( ) {
      return startLine != line || startSide != side;
    }

    String lines( ) {
      return isRange() ? startLine + "-" + line : String.valueOf(line);
    }
  }

  /**
   * GitHub distinguishes them when they are changed, on Bitbucket all comments are {@link #GENERAL}.
   */
  enum CommentKind {
    /**
     * Comment on the whole pull request.
     */
    GENERAL,
    /**
     * Text of a review on GitHub.
     */
    REVIEW,
    /**
     * Comment on lines or a file.
     */
    LINE
  }

  /**
   * @param own <code>true</code> if the user is the author.
   * @param draft <code>true</code> if the comment is not visible to others yet.
   */
  record Comment(String id, CommentKind kind, User author, boolean own, boolean draft, Instant created, RichText text) {
    /**
     * GitHub doesn't delete submitted reviews.
     */
    boolean canBeDeleted( ) {
      return own && kind != CommentKind.REVIEW;
    }
  }

  /**
   * @param id Abbreviated ID.
   */
  record Commit(String id, String message, User author, Instant created, String url) {
  }
}
