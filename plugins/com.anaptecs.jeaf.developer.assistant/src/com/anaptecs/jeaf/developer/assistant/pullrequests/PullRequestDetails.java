package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Details of a pull request that are only loaded when it is opened.
 *
 * @param description Description as HTML.
 * @param headCommit Last commit of the source branch.
 * @param myReview Review of the user or <code>null</code> if the user has neither approved nor requested changes.
 * @param mergeOptions <code>null</code> if the options could not be loaded.
 * @param commits Commits, newest first.
 * @param problems Messages about details that are missing or incomplete.
 */
record PullRequestDetails(Instant created, String description, String headCommit, List<Reviewer> reviewers,
    ReviewStatus myReview, Mergeability mergeability, MergeOptions mergeOptions, List<Check> checks,
    List<CommentThread> threads, List<Commit> commits, List<String> problems) {

  /**
   * @return <code>true</code> if the pull request is neither merged nor closed.
   */
  boolean open( ) {
    return mergeability.state() != MergeState.MERGED && mergeability.state() != MergeState.CLOSED;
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

  record Reviewer(String name, ReviewStatus status) {
  }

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
    UNKNOWN("Unknown"), MERGED("Merged"), CLOSED("Closed");

    final String label;

    MergeState( String label ) {
      this.label = label;
    }
  }

  /**
   * Build or other check of the last commit.
   *
   * @param url Page with the result, may be empty.
   */
  record Check(String name, CheckState state, String url) {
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
   * @param location File and line, empty for comments on the whole pull request.
   * @param comments Comment followed by its replies.
   */
  record CommentThread(String location, boolean resolved, List<Comment> comments) {
  }

  /**
   * @param text Text as HTML.
   */
  record Comment(String author, Instant created, String text) {
  }

  /**
   * @param id Abbreviated ID.
   */
  record Commit(String id, String message, String author, Instant created, String url) {
  }
}
