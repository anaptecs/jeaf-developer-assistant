package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;

/**
 * @param latest Last build of every job, newest first.
 * @param earlier Builds of earlier commits and builds that were repeated.
 */
record SortedChecks(List<Check> latest, List<Check> earlier) {
  static SortedChecks create( List<Check> checks ) {
    Set<String> jobs = new HashSet<>();
    SortedChecks result = new SortedChecks(new ArrayList<>(), new ArrayList<>());
    checks.stream().sorted(Check.NEWEST_FIRST)
        .forEach(check -> (!check.earlier() && jobs.add(check.job()) ? result.latest : result.earlier).add(check));
    if (result.latest.isEmpty() && !result.earlier.isEmpty()) {
      // There are no builds for the last commit
      result.latest.add(result.earlier.remove(0));
    }
    return result;
  }
}
