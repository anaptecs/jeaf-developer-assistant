package com.anaptecs.jeaf.developer.assistant.pullrequests;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;

/**
 * Comment on lines of a file.
 *
 * @param previousPath Path before the file was moved, otherwise the same as the path.
 * @param draft <code>true</code> if others should not see the comment until the review is finished.
 */
record NewComment(Anchor anchor, String previousPath, String text, boolean draft) {
}
