package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;

import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * Converts the Markdown texts of Bitbucket. GitHub already returns HTML.
 */
final class Markdown {
  private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create());

  private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();

  // Like on Bitbucket, HTML is shown as text
  private static final HtmlRenderer RENDERER = HtmlRenderer.builder().extensions(EXTENSIONS).escapeHtml(true)
      .sanitizeUrls(true).softbreak("<br>\n").build();

  private Markdown( ) {
  }

  static String toHtml( String markdown ) {
    return RENDERER.render(PARSER.parse(markdown));
  }
}
