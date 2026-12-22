package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.time.Instant;
import java.util.List;

/**
 * Details of a pull request that are only loaded when it is opened.
 *
 * @param description Description as HTML.
 * @param commits Commits, newest first.
 * @param problems Messages about details that are missing or incomplete.
 */
record PullRequestDetails(Instant created, String description, List<Reviewer> reviewers, Mergeability mergeability,
    List<Check> checks, List<CommentThread> threads, List<Commit> commits, List<String> problems) {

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
    UNKNOWN("Unknown");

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
