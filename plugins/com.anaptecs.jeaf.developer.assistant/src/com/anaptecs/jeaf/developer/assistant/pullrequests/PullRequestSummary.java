package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;

/**
 * Status of a pull request that is shown in the list.
 *
 * @param approvedBy Reviewers who approved the pull request.
 * @param changesRequestedBy Reviewers who requested changes.
 * @param checks Results of builds and other checks of the last commit or <code>null</code> if they could not be loaded.
 */
record PullRequestSummary(List<Label> labels, List<String> approvedBy, List<String> changesRequestedBy, Checks checks,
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

  record Checks(int successful, int failed, int running) {
    int total( ) {
      return successful + failed + running;
    }
  }
}
