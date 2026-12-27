package com.anaptecs.jeaf.developer.assistant.pullrequests;

/**
 * User as shown next to a comment, commit or review.
 *
 * @param picture Address of the picture, empty if there is none.
 */
record User(String name, String picture) {
}
