package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Script of a page. It calls Eclipse by opening addresses with a secret token. Texts of others are part of the pages,
 * but they don't know the token, so they can neither run scripts nor call Eclipse.
 */
final class PageScript {
  static final String SCHEME = "jda:";

  private PageScript( ) {
  }

  static String createToken( ) {
    return UUID.randomUUID().toString().replace("-", "");
  }

  /**
   * @return Content security policy that only allows the own script.
   */
  static String securityPolicy( String token ) {
    return PullRequestPage.CONTENT_SECURITY_POLICY + "; script-src 'nonce-" + token + "'";
  }

  /**
   * @param name Name of the script file.
   */
  static String create( String token, String name ) {
    return "<script nonce=\"" + token + "\">const SCHEME = '" + SCHEME + "', TOKEN = '" + token + "';\n"
        + resource(name) + "</script>";
  }

  /**
   * @return Message of the script or <code>null</code> if the address was not opened by the script.
   */
  static JsonObject parse( String address, String token ) {
    String prefix = SCHEME + token + ":";
    if (token.isEmpty() || !address.startsWith(prefix)) {
      return null;
    }
    // Spaces are encoded as %20, a plus is part of the text
    return JsonParser.parseString(
        URLDecoder.decode(address.substring(prefix.length()).replace("+", "%2B"), StandardCharsets.UTF_8))
        .getAsJsonObject();
  }

  static String resource( String name ) {
    try (InputStream resource = PageScript.class.getResourceAsStream(name)) {
      return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
