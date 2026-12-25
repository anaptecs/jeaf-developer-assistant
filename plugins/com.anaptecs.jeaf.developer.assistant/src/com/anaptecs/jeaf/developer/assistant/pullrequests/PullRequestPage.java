package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.regex.Pattern;

/**
 * Parts of the HTML page on tab Changes.
 */
final class PullRequestPage {
  /**
   * Colors and fonts of Eclipse.
   *
   * @param background CSS color like #ffffff
   * @param fontSize CSS size like 13px
   * @param codeFamily CSS font families for code
   */
  record Theme(String background, String foreground, String link, String fontSize, String codeSize,
      String codeFamily) {
  }

  static final DateTimeFormatter DATE =
      DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault());

  /**
   * Descriptions and comments are written by others: no scripts, frames and forms.
   */
  static final String CONTENT_SECURITY_POLICY =
      "default-src 'none'; img-src https: data:; style-src 'unsafe-inline'; form-action 'none'";

  // Borders and backgrounds are transparent, so that they fit to light and dark themes. Sizes depend on the font.
  private static final String STYLE = """
      :root { background: %1$s; font-size: %4$s; --code-size: %5$s; --code-family: %6$s; }
      body { background: %1$s; color: %2$s; font: 1rem/1.5 system-ui, -apple-system, "Segoe UI", sans-serif;
        margin: 1.23rem 1.54rem; overflow-wrap: break-word; }
      a { color: %3$s; text-decoration: none; }
      a:hover { text-decoration: underline; }
      code, pre { font: .92rem/1.45 var(--code-family); background: rgba(128,128,128,.15);
        border-radius: 4px; }
      code { padding: .08rem .31rem; }
      pre { padding: .62rem .77rem; overflow-x: auto; }
      pre code { padding: 0; background: none; }
      blockquote { margin: 0 0 .62rem; padding-left: .92rem; border-left: 3px solid rgba(128,128,128,.4); }
      img { max-width: 100%%; }
      table { border-collapse: collapse; }
      td, th { text-align: left; vertical-align: top; }
      .text td, .text th { border: 1px solid rgba(128,128,128,.35); padding: .31rem .62rem; }
      .muted { opacity: .7; }
      .badge { border: 1px solid rgba(128,128,128,.6); border-radius: 10px; padding: 0 .62rem; font-size: .92rem;
        font-weight: normal; }
      .thread { border: 1px solid rgba(128,128,128,.35); border-radius: 6px; padding: .62rem .92rem; margin: 0 0 .77rem; }
      .reply { margin-left: 1.54rem; padding-top: .46rem; border-top: 1px solid rgba(128,128,128,.2); }
      .text h1, .text h2 { border: none; font-size: 1.15rem; margin: 1.23rem 0 .62rem; }
      .text > :first-child { margin-top: .31rem; }
      .text > :last-child { margin-bottom: .31rem; }
      """;

  private static final Pattern LINK_TARGET = Pattern.compile("(<a\\b[^>]*?)\\starget=\"[^\"]*\"");

  private PullRequestPage( ) {
  }

  static String style( Theme theme ) {
    return STYLE.formatted(theme.background(), theme.foreground(), theme.link(), theme.fontSize(), theme.codeSize(),
        theme.codeFamily());
  }

  /**
   * All links are opened in the browser of the user and not in a new window.
   */
  static String withoutTargets( String text ) {
    return LINK_TARGET.matcher(text).replaceAll("$1");
  }

  static String date( Instant date ) {
    return escape(DATE.format(date));
  }

  static String escape( String text ) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .replace("'", "&#39;");
  }
}
