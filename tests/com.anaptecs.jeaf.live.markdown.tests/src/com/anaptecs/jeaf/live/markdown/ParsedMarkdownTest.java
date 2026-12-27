package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class ParsedMarkdownTest {
  /**
   * @return Visible text with descriptions of the drawings and | as line break.
   */
  private static String show( String text, MarkdownMode mode, boolean html, Set<Integer> openSections, int... cursors ) {
    ParsedMarkdown markdown = new ParsedMarkdown(text, html, null, TextLinks.NONE);
    MarkdownSource source = new MarkdownSource();
    source.setText(text);
    source.hide(markdown.createHidden(mode, openSections, cursors));
    StringBuilder result = new StringBuilder();
    for (int i = source.nextVisible(0); i < text.length(); i = source.nextVisible(i + 1)) {
      Drawing drawing = markdown.drawingAt(i, mode, openSections, cursors);
      result.append(drawing == null ? text.substring(i, i + 1) : "{" + drawing.getDescription() + "}");
    }
    return result.toString().replace('\n', '|');
  }

  private static String display( String text ) {
    return show(text, MarkdownMode.DISPLAY, true, Set.of());
  }

  private static int attributes( String text, String part ) {
    return new ParsedMarkdown(text, true, null, TextLinks.NONE).attributesAt(text.indexOf(part), MarkdownMode.DISPLAY);
  }

  @Test
  void hidesMarkers( ) {
    assertEquals("Title|bold and italic code", display("# Title\n**bold** and *italic* `code`"));
    assertEquals("Title|Text", display("Title\n===\nText"));
    assertEquals("a link *", display("a [link](https://example.com) \\*"));
    assertEquals("Quote|more", display("> Quote\n> more"));
    assertEquals("int a;", display("```java\nint a;\n```"));
    assertEquals("a|b", display("a\\\nb"));
  }

  @Test
  void showsMarkersNextToTheCursor( ) {
    String text = "**bold** and *italic*";
    assertEquals("**bold** and italic", show(text, MarkdownMode.LIVE, true, Set.of(), 4));
    assertEquals("bold and *italic*", show(text, MarkdownMode.LIVE, true, Set.of(), 15));
    assertEquals("**bold** and *italic*", show(text, MarkdownMode.LIVE, true, Set.of(), 2, 15));
    assertEquals(text, show(text, MarkdownMode.SOURCE, true, Set.of(), 4));
  }

  @Test
  void combinesFormats( ) {
    String text = "## Title\n**bold *both* ~~gone~~** `code` [link](https://example.com)";
    assertEquals(TextAttributes.BOLD | 2 << TextAttributes.HEADING_SHIFT, attributes(text, "Title"));
    assertEquals(TextAttributes.BOLD | TextAttributes.ITALIC, attributes(text, "both"));
    assertEquals(TextAttributes.BOLD | TextAttributes.STRIKETHROUGH, attributes(text, "gone"));
    assertEquals(TextAttributes.CODE, attributes(text, "code"));
    assertEquals(TextAttributes.LINK, attributes(text, "link"));
  }

  @Test
  void supportsStrikethrough( ) {
    assertEquals("old and older", display("~old~ and ~~older~~"));
    assertEquals("x ~~~a~~~ 2~3", display("x ~~~a~~~ 2~3"));
  }

  @Test
  void drawsLists( ) {
    assertEquals("{•} a|{•} b|1. c", display("- a\n  - b\n1. c"));
    assertEquals("{done} a|{to do} b", display("- [x] a\n- [ ] b"));
  }

  @Test
  void drawsTablesAndPictures( ) {
    assertEquals("{A, B\n1, 2}".replace('\n', '|'), display("| A | B |\n| - | - |\n| **1** | 2 |"));
    assertEquals("{two\nlines}".replace('\n', '|'), display("| two<br>lines |\n| - |"));
    assertEquals("see {Two boxes}", display("see ![Two boxes](boxes.png)"));
    assertEquals("a||{Horizontal line}||b", display("a\n\n---\n\nb"));
  }

  @Test
  void linksWords( ) {
    TextLinks links = new TextLinks(Map.of("@jane", "J", "@jane-doe", "D", "#1", "1", "#12", "12"));
    String text = "@jane-doe, **@jane** x@jane @janes `@jane` [@jane](L) #12 a/b#12 https://a.org/#1";
    ParsedMarkdown markdown = new ParsedMarkdown(text, true, null, links);
    assertEquals("D", markdown.linkAt(0));
    assertEquals("J", markdown.linkAt(text.indexOf("@jane**")));
    assertNull(markdown.linkAt(text.indexOf("@jane @")));
    assertNull(markdown.linkAt(text.indexOf("@janes")));
    assertNull(markdown.linkAt(text.indexOf("@jane`")));
    assertEquals("L", markdown.linkAt(text.indexOf("@jane]")));
    assertEquals("12", markdown.linkAt(text.indexOf("#12 a")));
    assertNull(markdown.linkAt(text.indexOf("#12 h")));
    assertEquals("https://a.org/#1", markdown.linkAt(text.length() - 1));
  }

  @Test
  void findsLinks( ) {
    String text = "[a *b*](https://example.com/1), https://example.com/2. <https://example.com/3>\n\n| [c](https://example.com/4) |\n| - |\n";
    ParsedMarkdown markdown = new ParsedMarkdown(text, true, null, TextLinks.NONE);
    assertEquals("https://example.com/1", markdown.linkAt(text.indexOf("b*")));
    assertEquals("https://example.com/2", markdown.linkAt(text.indexOf("com/2")));
    assertNull(markdown.linkAt(text.indexOf(". <")));
    assertEquals("https://example.com/3", markdown.linkAt(text.indexOf("com/3")));
    assertEquals("https://example.com/4", markdown.linkAt(text.indexOf("c](")));
    assertNull(new ParsedMarkdown("`https://example.com`", true, null, TextLinks.NONE).linkAt(5));
  }

  @Test
  void supportsCommonTags( ) {
    assertEquals("bold and code", display("<b>bold</b> and <kbd>code</kbd>"));
    assertEquals(TextAttributes.BOLD, attributes("<strong>x</strong>", "x"));
    assertEquals(TextAttributes.BOLD | 3 << TextAttributes.HEADING_SHIFT, attributes("<h3>Title</h3>", "Title"));
    assertEquals("a|b", display("a\n<!-- comment\nwith two lines -->\nb"));
    assertEquals("{•}one|{•}two", display("<ul>\n<li>one</li>\n<li>two</li>\n</ul>"));
    assertEquals("{Logo} text", display("<img src=\"https://example.com/logo.png\" width=\"20\" alt=\"Logo\"> text"));
    assertEquals("only text", display("<unknown-tag a='>'>only text</unknown-tag>"));
    String link = "<a href=\"https://example.com/?a=1&amp;b=2\">x</a>";
    assertEquals("https://example.com/?a=1&b=2", new ParsedMarkdown(link, true, null, TextLinks.NONE).linkAt(link.indexOf("x</")));
  }

  /**
   * As written by bots.
   */
  @Test
  void supportsBlocksOfTags( ) {
    String text = "<blockquote>\n<h2>Title</h2>\n<ul>\n<li>\n<pre><code>  a [b](c)\n\n  d\n</code></pre>\n</li>\n<li>\n<p>e</p>\n<p>f</p>\n</li>\n"
        + "<li>\n<ul>\n<li>g</li>\n</ul>\n</li>\n</ul>\n</blockquote>\n<p>h</p>\n<pre>\ni\n</pre>\n<p>j</p>";
    // Content of an entry starts next to its bullet
    assertEquals("Title|{•}  a [b](c)||  d|{•}e|f|{•}|{•}g|h|i|j", display(text));
    assertEquals(TextAttributes.CODE_BLOCK, attributes(text, "a [b]"));
    ParsedMarkdown markdown = new ParsedMarkdown(text, true, null, TextLinks.NONE);
    int code = markdown.lineAt(text.indexOf("  d"));
    assertTrue(markdown.isCode(code, MarkdownMode.DISPLAY));
    assertTrue(markdown.isCode(markdown.lineAt(text.indexOf("<li>")), MarkdownMode.DISPLAY));
    assertEquals(1, markdown.listDepth(code, MarkdownMode.DISPLAY));
    assertEquals(2, markdown.listDepth(markdown.lineAt(text.indexOf("g<")), MarkdownMode.DISPLAY));
    assertEquals(1, markdown.quoteDepth(code, MarkdownMode.DISPLAY));
    int last = markdown.lineAt(text.indexOf("j<"));
    assertFalse(markdown.isCode(last, MarkdownMode.DISPLAY));
    assertEquals(0, markdown.quoteDepth(last, MarkdownMode.DISPLAY));
    // The source is formatted as before
    assertFalse(markdown.isCode(code, MarkdownMode.LIVE));
    assertEquals(0, markdown.quoteDepth(code, MarkdownMode.LIVE));

    assertEquals("{•}|a", display("<ul>\n<li>\n\na\n\n</li>\n</ul>").replace("||", "|"));
  }

  @Test
  void keepsTagsInTheEditorAndIfNotSupported( ) {
    assertEquals("<b>bold</b> <!-- c -->", show("<b>bold</b> <!-- c -->", MarkdownMode.LIVE, true, Set.of(), 0));
    assertEquals("<b>bold</b> <!-- c -->", show("<b>bold</b> <!-- c -->", MarkdownMode.DISPLAY, false, Set.of()));
  }

  @Test
  void collapsesSections( ) {
    String text = "a\n\n<details>\n<summary>Title</summary>\n\nHidden **text**\n\n</details>\n\nb";
    assertEquals("a||{collapsed}Title||b", display(text));
    assertEquals("a||{expanded}Title||Hidden text||b", show(text, MarkdownMode.DISPLAY, true, Set.of(text.indexOf("<details"))));
    String open = "<details open><summary>Title</summary>x</details>";
    assertEquals(Set.of(0), new ParsedMarkdown(open, true, null, TextLinks.NONE).initiallyOpenSections());
    assertEquals("Without title", display("<details>\n\nWithout title\n\n</details>"));
  }

  @Test
  void decodesSymbols( ) {
    assertEquals("a {&} b {©} &unknown; &amp;", display("a &amp; b &copy; &unknown; \\&amp;"));
    assertEquals("&amp;", display("`&amp;`"));
  }

  @Test
  void decodesSymbolsBetweenTags( ) {
    String text = "<p title=\"&amp;\">a &quot;b&quot; &unknown;</p>\n<pre><code>&lt;c&gt;\n</code></pre>";
    assertEquals("a {\"}b{\"} &unknown;|{<}c{>}", display(text));
    assertEquals(text.replace('\n', '|'), show(text, MarkdownMode.LIVE, true, Set.of(), 0));
    assertEquals(TextAttributes.CODE_BLOCK, symbolAttributes(text, "&lt;"));
    assertEquals(TextAttributes.BOLD, symbolAttributes("a <b>&lt;</b>", "&lt;"));
  }

  private static int symbolAttributes( String text, String symbol ) {
    ParsedMarkdown markdown = new ParsedMarkdown(text, true, null, TextLinks.NONE);
    return ((Symbol) markdown.drawingAt(text.indexOf(symbol), MarkdownMode.DISPLAY, Set.of())).attributes();
  }

  @Test
  void removesUnneededEmptyLines( ) {
    assertEquals("a||b", display("\n\na\n\n\n\nb\n\n"));
    assertEquals("a|||b", display("```\na\n\n\nb\n```"));
    assertEquals("", display("\n\n"));
  }

  @Test
  void doesNotTakeDashForHeading( ) {
    assertEquals(0, attributes("Text\n-", "Text"));
    assertEquals(TextAttributes.BOLD | 2 << TextAttributes.HEADING_SHIFT, attributes("Text\n--", "Text"));
  }

  /**
   * Blanks at the end of a line are ignored.
   */
  private static void assertPlainText( String expected, String markdown, Map<String, String> links ) {
    String text = new ParsedMarkdown(markdown, true, null, new TextLinks(links)).getPlainText();
    assertEquals(markdown.length(), text.length());
    assertEquals(expected, text.replaceAll(" +(?=\n|$)", ""));
  }

  @Test
  void plainText( ) {
    assertPlainText("  Title\n\n  One   two      .", "# Title\n\n- One **two** `x`.", Map.of());
    assertPlainText("One\n\n\n\n\n\nTwo", "One\n\n```java\nint x;\n```\n\nTwo", Map.of());
    // Links, pictures and addresses
    assertPlainText("a", "a [text](https://example.org) ![picture](x.png) https://example.org/abc", Map.of());
    assertPlainText("a       b", "a x@y.z b", Map.of());
    // Names of users and symbols
    assertPlainText("Hi           and        b", "Hi @some-one and &nbsp; b", Map.of());
    assertPlainText("Hi      b", "Hi some b", Map.of("some", "https://example.org"));
    // Tags
    assertPlainText("a    b     c", "a <b>b</b> c", Map.of());
    // Tables
    assertPlainText("  One   Two\n\n  a", "| One | Two |\n|---|---|\n| a | `x` https://example.org |", Map.of());
  }
}
