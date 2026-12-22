package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

class AgeTest {
  @Test
  void ages( ) {
    assertEquals("just now", age("2026-12-22T17:59:30Z"));
    // Clock of the server may be ahead
    assertEquals("just now", age("2026-12-22T18:01:00Z"));
    assertEquals("1 minute ago", age("2026-12-22T17:59:00Z"));
    assertEquals("59 minutes ago", age("2026-12-22T17:01:00Z"));
    assertEquals("2 hours ago", age("2026-12-22T15:30:00Z"));
    assertEquals("yesterday", age("2026-12-21T02:00:00Z"));
    assertEquals("2 days ago", age("2026-12-20T20:00:00Z"));
    assertEquals("30 days ago", age("2026-11-22T12:00:00Z"));
    assertTrue(age("2026-11-20T12:00:00Z").contains("2026"));
  }

  private static String age( String instant ) {
    return Age.format(Instant.parse(instant), Instant.parse("2026-12-22T18:00:00Z"), ZoneId.of("UTC"));
  }
}
