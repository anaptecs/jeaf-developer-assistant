package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;

/**
 * @param pullRequests Open pull requests, latest update first.
 * @param problems Messages about servers and repositories whose pull requests are missing.
 * @param workspace Repositories that were requested.
 */
record LoadResult(List<PullRequest> pullRequests, List<String> problems, WorkspaceRepositories workspace) {
}
