package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Login of the user for a server.
 */
record ServerLogin(String user, String password) {
  String asBearer( ) {
    return "Bearer " + password;
  }

  String asBasic( ) {
    return "Basic " + Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
  }

  // Password must not show up in logs
  @Override
  public String toString( ) {
    return "ServerLogin[user=" + user + "]";
  }
}
