package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.Locale;

/**
 * User who can be mentioned in comments.
 *
 * @param login Text after the @.
 * @param name Full name, may be empty.
 */
record Person(String login, String name) {
  boolean matches( String query ) {
    String text = query.toLowerCase(Locale.ROOT);
    return login.toLowerCase(Locale.ROOT).contains(text) || name.toLowerCase(Locale.ROOT).contains(text);
  }
}
