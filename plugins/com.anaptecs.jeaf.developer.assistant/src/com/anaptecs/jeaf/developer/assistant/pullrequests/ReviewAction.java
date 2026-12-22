package com.anaptecs.jeaf.developer.assistant.pullrequests;

enum ReviewAction {
  APPROVE, REQUEST_CHANGES,
  /**
   * Takes back an approval or requested changes.
   */
  WITHDRAW
}
