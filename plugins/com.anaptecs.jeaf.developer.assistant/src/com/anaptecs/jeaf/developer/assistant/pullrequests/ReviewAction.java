package com.anaptecs.jeaf.developer.assistant.pullrequests;

enum ReviewAction {
  APPROVE, REQUEST_CHANGES,
  /**
   * Only publishes the collected comments.
   */
  COMMENT,
  /**
   * Takes back an approval or requested changes.
   */
  WITHDRAW
}
