package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;

class SortedChecksTest {
  @Test
  void latestBuildOfEveryJob( ) {
    assertEquals("Java25 Java17 Java21 deploy | Java25/1", sort(check("Java17", "17", 30), check("deploy", "deploy", 90, CheckState.SKIPPED),
        check("Java25/1", "25", 10), check("Java25", "25", 40), check("Java21", "21", 20)));
    // Newest result is not known yet
    assertEquals("B | A", sort(check("A", "job", 10), new Check("B", CheckState.RUNNING, "", "job", null, false)));
    assertEquals("A | Old2 Old1", sort(check("Old1", "1", 1), check("A", "job", 10), check("Old2", "job", 2)));
    // No builds for the last commit
    assertEquals("Old2 | Old1", sort(check("Old1", "1", 1), check("Old2", "job", 2)));
    assertEquals(" | ", sort());
  }

  private static Check check( String name, String job, int finished ) {
    return check(name, job, finished, CheckState.SUCCESSFUL);
  }

  private static Check check( String name, String job, int finished, CheckState state ) {
    return new Check(name, state, "", job, Instant.ofEpochSecond(finished), name.startsWith("Old"));
  }

  private static String sort( Check... checks ) {
    SortedChecks sorted = SortedChecks.create(List.of(checks));
    return names(sorted.latest()) + " | " + names(sorted.earlier());
  }

  private static String names( List<Check> checks ) {
    return checks.stream().map(Check::name).collect(Collectors.joining(" "));
  }
}
