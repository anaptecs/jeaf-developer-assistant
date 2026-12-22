package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;

/**
 * Possibilities to merge a pull request, as configured for its repository.
 *
 * @param methods Allowed merge methods, the default comes first.
 */
record MergeOptions(List<MergeMethod> methods, BranchDeletion branchDeletion) {

  /**
   * @param message Proposal for the commit message.
   */
  record MergeMethod(String id, String label, MessageType messageType, String message) {
  }

  enum MessageType {
    /**
     * First line is the subject.
     */
    COMPLETE,
    /**
     * Server creates the subject.
     */
    WITHOUT_SUBJECT,
    /**
     * No commit is created by the merge.
     */
    NONE
  }

  /**
   * Deletion of the source branch after the merge.
   */
  enum BranchDeletion {
    AUTOMATIC, OPTIONAL, NOT_POSSIBLE
  }

  /**
   * Decision of the user.
   *
   * @param message Commit message, the server creates it if it is blank.
   */
  record MergeRequest(MergeMethod method, String message, boolean deleteBranch) {
  }
}
