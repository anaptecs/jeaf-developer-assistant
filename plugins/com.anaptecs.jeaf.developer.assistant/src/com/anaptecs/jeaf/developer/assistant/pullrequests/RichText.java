package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text of a description or a comment.
 *
 * @param html Text as HTML with the links and pictures of GitHub, empty for Bitbucket.
 */
record RichText(String markdown, String html) {
  static final RichText EMPTY = new RichText("", "");

  /**
   * GitHub links users, teams, issues and commits.
   */
  private static final Pattern REFERENCE = Pattern.compile(
      "<a\\b([^>]*\\bclass=\"[^\"]*\\b(?:user-mention|team-mention|issue-link|commit-link)\\b[^>]*)>(.*?)</a>", Pattern.DOTALL);

  private static final Pattern TARGET = Pattern.compile("\\bhref=\"([^\"]*)\"");

  private static final Pattern COMMIT = Pattern.compile("/commits?/([0-9a-f]{40})$");

  /**
   * Pictures of private repositories are only available with a temporary address, which contains the same ID.
   */
  private static final Pattern PRIVATE_PICTURE =
      Pattern.compile("<img\\b[^>]*\\bsrc=\"(https://private-user-images\\.githubusercontent\\.com/[^\"]*)\"");

  private static final Pattern PICTURE_ID = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");

  /**
   * @return Addresses of the words that are links on the server although they are no links in the Markdown.
   */
  Map<String, String> references( ) {
    Map<String, String> references = new HashMap<>();
    Matcher reference = REFERENCE.matcher(html);
    while (reference.find()) {
      Matcher target = TARGET.matcher(reference.group(1));
      String word = unescape(reference.group(2).replaceAll("<[^>]*>", "")).strip();
      if (target.find() && !word.isEmpty()) {
        String address = unescape(target.group(1));
        references.put(word, address);
        // Is shortened by GitHub
        Matcher commit = COMMIT.matcher(address);
        if (commit.find()) {
          references.put(commit.group(1), address);
        }
      }
    }
    return references;
  }

  /**
   * @param address Address of a picture in the Markdown.
   * @return Address to load the picture.
   */
  String pictureAddress( String address ) {
    Matcher id = PICTURE_ID.matcher(address);
    if (id.find()) {
      Matcher picture = PRIVATE_PICTURE.matcher(html);
      while (picture.find()) {
        if (picture.group(1).contains(id.group())) {
          return unescape(picture.group(1));
        }
      }
    }
    return address;
  }

  private static String unescape( String text ) {
    return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
  }
}
