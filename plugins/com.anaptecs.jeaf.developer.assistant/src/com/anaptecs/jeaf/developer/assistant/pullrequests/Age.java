package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.temporal.ChronoUnit;

final class Age {
  private static final int MAX_DAYS = 30;

  private Age( ) {
  }

  /**
   * @return Age like on GitHub, e.g. "2 hours ago", "yesterday" or the date if it is longer ago.
   */
  static String format( Instant instant, Instant now, ZoneId zone ) {
    LocalDate date = LocalDate.ofInstant(instant, zone);
    long days = ChronoUnit.DAYS.between(date, LocalDate.ofInstant(now, zone));
    if (days > MAX_DAYS) {
      return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(date);
    }
    if (days > 1) {
      return days + " days ago";
    }
    long minutes = ChronoUnit.MINUTES.between(instant, now);
    if (days == 1 && minutes >= 12 * 60) {
      return "yesterday";
    }
    return minutes < 1 ? "just now"
        : minutes < 60 ? count(minutes, "minute") : count(minutes / 60, "hour");
  }

  private static String count( long count, String unit ) {
    return count + " " + unit + (count == 1 ? "" : "s") + " ago";
  }
}
