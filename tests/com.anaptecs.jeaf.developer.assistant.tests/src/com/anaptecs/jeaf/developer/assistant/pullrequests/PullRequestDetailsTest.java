package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;

class PullRequestDetailsTest {
  @Test
  void noMergeWarnings( ) {
    assertEquals(List.of(), new PullRequestDetails(RichText.EMPTY, "abc", "",
        List.of(new Reviewer(new User("anna", ""), ReviewStatus.APPROVED), new Reviewer(new User("ben", ""), ReviewStatus.PENDING)), null,
        new Mergeability(MergeState.MERGEABLE, List.of()), null, List.of(), Map.of(), List.of(), List.of(), List.of(), false,
        List.of()).mergeWarnings());
  }
}
