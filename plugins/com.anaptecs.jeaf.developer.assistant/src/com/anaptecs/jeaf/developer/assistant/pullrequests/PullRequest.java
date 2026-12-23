package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.time.Instant;

/**
 * Open pull request.
 *
 * @param sourceCommit Last commit of the source branch when the list was loaded.
 * @param targetCommit Last commit of the target branch when the list was loaded, empty if it is unknown.
 * @param fromFork <code>true</code> if the source branch is part of another repository.
 * @param waitingForMyReview <code>true</code> if the user is a reviewer who has not reviewed the pull request yet.
 * @param authorPicture Address of the picture, empty if there is none.
 */
record PullRequest(RemoteRepository repository, int number, String title, String author, String sourceBranch,
    String targetBranch, String sourceCommit, String targetCommit, Instant updated, boolean draft, boolean fromFork, String webURL,
    boolean createdByMe, boolean waitingForMyReview, Instant created, String authorPicture,
    PullRequestSummary summary) {
}
