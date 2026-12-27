package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.Locale;

/**
 * User who can be mentioned in comments.
 *
 * @param login Text after the @.
 * @param name Full name, may be empty.
 * @param picture Address of the picture, empty if there is none.
 */
record Person(String login, String name, String picture) {
  boolean matches( String query ) {
    String text = query.toLowerCase(Locale.ROOT);
    return login.toLowerCase(Locale.ROOT).contains(text) || name.toLowerCase(Locale.ROOT).contains(text);
  }
}
