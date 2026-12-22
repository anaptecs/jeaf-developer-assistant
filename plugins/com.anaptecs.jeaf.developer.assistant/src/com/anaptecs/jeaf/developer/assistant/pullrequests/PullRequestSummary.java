package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;

/**
 * Status of a pull request that is shown in the list.
 *
 * @param approvedBy Reviewers who approved the pull request.
 * @param changesRequestedBy Reviewers who requested changes.
 * @param builds Builds of all commits or <code>null</code> if they could not be loaded.
 */
record PullRequestSummary(List<Label> labels, List<String> approvedBy, List<String> changesRequestedBy, Builds builds,
    int comments) {

  /**
   * Summary that could not be loaded.
   */
  static final PullRequestSummary EMPTY = new PullRequestSummary(List.of(), List.of(), List.of(), null, 0);

  /**
   * @param color Hexadecimal RGB value like 0366d6.
   */
  record Label(String name, String color) {
  }

  /**
   * @param count Number of builds, jobs of the same build are not counted separately.
   * @param latest Result of the newest commit with builds: successful, failed or running, <code>null</code> if there are
   *        no builds.
   */
  record Builds(int count, CheckState latest) {
    static final Builds NONE = new Builds(0, null);
  }
}
