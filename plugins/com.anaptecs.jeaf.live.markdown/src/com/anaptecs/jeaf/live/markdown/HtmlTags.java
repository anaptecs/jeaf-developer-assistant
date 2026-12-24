package com.anaptecs.jeaf.live.markdown;

import static com.anaptecs.jeaf.live.markdown.TextAttributes.BOLD;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.CODE;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.HEADING_SHIFT;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.ITALIC;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.MARKER;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.STRIKETHROUGH;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTML tags in a Markdown text, which are for example used by bots. The common ones are supported, of all others only the
 * text is shown. Tags are only hidden in display mode.
 */
final class HtmlTags {
  private static final Pattern TAG =
      Pattern.compile("<!--.*?(?:-->|\\z)|<(/?)([A-Za-z][A-Za-z0-9-]*)((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>", Pattern.DOTALL);

  private static final Set<String> LISTS = Set.of("ul", "ol");

  /**
   * Part that can be collapsed.
   *
   * @param start Position of the sign that opens and closes the section, it also identifies the section.
   */
  record Section( int start, int contentStart, int contentEnd ) {
  }

  private record Tag( String name, boolean closing, String attributes, int start, int end ) {
    /**
     * @return Empty if the attribute doesn't exist.
     */
    private String attribute( String attribute ) {
      Matcher matcher = Pattern.compile("(?i)\\b" + attribute + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))")
          .matcher(attributes);
      if (!matcher.find()) {
        return "";
      }
      return Symbol.decodeAll(matcher.group(1) != null ? matcher.group(1) : matcher.group(2) != null ? matcher.group(2)
          : matcher.group(3)).trim();
    }
  }

  private final ParsedMarkdown markdown;

  private final List<Tag> tags = new ArrayList<>();

  private final BitSet hidden = new BitSet();

  private final Map<Integer, Drawing> drawings = new HashMap<>();

  private final Map<Integer, Section> sections = new HashMap<>();

  private final Set<Integer> initiallyOpen = new HashSet<>();

  HtmlTags( ParsedMarkdown markdown ) {
    this.markdown = markdown;
  }

  /**
   * @return Format of the text in the element, 0 for elements without own format.
   */
  static int attributeOf( String tag ) {
    Matcher matcher = TAG.matcher(tag);
    return matcher.matches() && matcher.group(2) != null ? attributeOfName(matcher.group(2).toLowerCase(Locale.ROOT)) : 0;
  }

  private static int attributeOfName( String name ) {
    switch (name) {
      case "b", "strong", "th", "dt":
        return BOLD;
      case "i", "em":
        return ITALIC;
      case "code", "kbd", "samp", "tt":
        return CODE;
      case "s", "del", "strike":
        return STRIKETHROUGH;
      case "h1", "h2", "h3", "h4", "h5", "h6":
        return BOLD | name.charAt(1) - '0' << HEADING_SHIFT;
      default:
        return 0;
    }
  }

  void add( int start, int end ) {
    Matcher matcher = TAG.matcher(markdown.getSource()).region(start, end);
    while (matcher.find()) {
      hidden.set(matcher.start(), matcher.end());
      markdown.mark(matcher.start(), matcher.end(), MARKER);
      if (matcher.group(2) != null) {
        tags.add(new Tag(matcher.group(2).toLowerCase(Locale.ROOT), !matcher.group(1).isEmpty(), matcher.group(3),
            matcher.start(), matcher.end()));
      }
    }
  }

  /**
   * Has to be called after all tags were added.
   */
  void finish( ) {
    Deque<Tag> open = new ArrayDeque<>();
    Map<Tag, Tag> summaries = new HashMap<>();
    for (Tag tag : tags) {
      if (!tag.closing) {
        start(tag, open);
        if (!Set.of("img", "br", "hr", "input").contains(tag.name)) {
          open.push(tag);
        }
        continue;
      }
      if (open.stream().noneMatch(other -> other.name.equals(tag.name))) {
        continue;
      }
      // Tags without an end are ignored
      while (!open.peek().name.equals(tag.name)) {
        open.pop();
      }
      Tag startTag = open.pop();
      if (tag.name.equals("summary") && !open.isEmpty() && open.peek().name.equals("details")) {
        markdown.mark(startTag.end, tag.start, BOLD);
        summaries.put(open.peek(), tag);
        // The sign is on the same line as the title
        hidden.set(open.peek().start, startTag.end);
        hidden.clear(open.peek().start);
      }
      else if (tag.name.equals("details") && summaries.containsKey(startTag)) {
        sections.put(startTag.start, new Section(startTag.start, summaries.get(startTag).end, tag.start));
        if (startTag.attributes.matches("(?is).*\\bopen\\b.*")) {
          initiallyOpen.add(startTag.start);
        }
      }
      else if (tag.name.equals("a") && !startTag.attribute("href").isEmpty()) {
        markdown.addLink(startTag.end, tag.start, startTag.attribute("href"));
      }
      else {
        markdown.mark(startTag.end, tag.start, attributeOfName(tag.name));
      }
    }
    // The start of a section without an end or a title is hidden like all other tags
    tags.stream().filter(tag -> tag.name.equals("details") && !tag.closing && !sections.containsKey(tag.start))
        .forEach(tag -> hidden.set(tag.start));
  }

  private void start( Tag tag, Deque<Tag> open ) {
    if (tag.name.equals("img")) {
      String width = tag.attribute("width").replaceAll("px$", "");
      draw(tag, new Picture(tag.attribute("src"), tag.attribute("alt"), width.matches("\\d{1,4}") ? Integer.parseInt(width) : 0));
    }
    else if (tag.name.equals("hr")) {
      draw(tag, new Rule());
    }
    else if (tag.name.equals("li")) {
      int depth = (int) open.stream().filter(other -> LISTS.contains(other.name)).count();
      markdown.addListLine(markdown.lineAt(tag.start), Math.max(1, depth), tag.end);
      draw(tag, new Bullet(Math.max(1, depth)));
    }
  }

  private void draw( Tag tag, Drawing drawing ) {
    drawings.put(tag.start, drawing);
    hidden.clear(tag.start);
  }

  void hide( BitSet result, Set<Integer> openSections ) {
    BitSet before = (BitSet) result.clone();
    result.or(hidden);
    for (Section section : sections.values()) {
      if (!openSections.contains(section.start)) {
        result.set(section.contentStart, section.contentEnd);
      }
    }
    // Lines that only consist of tags disappear completely
    boolean empty = true;
    boolean tagsHidden = false;
    for (int line = 0; line < markdown.lineCount(); line++) {
      int start = markdown.lineStart(line);
      int end = markdown.lineEnd(line);
      empty &= markdown.isBlank(result, start, end);
      tagsHidden |= !markdown.isBlank(before, start, end);
      // Otherwise the line continues behind the hidden line break
      if (!result.get(end)) {
        if (empty && tagsHidden) {
          result.set(start, Math.min(end + 1, markdown.getSource().length()));
        }
        empty = true;
        tagsHidden = false;
      }
    }
  }

  /**
   * @return <code>null</code> if the character itself is shown.
   */
  Drawing drawingAt( int offset, Set<Integer> openSections ) {
    return sections.containsKey(offset) ? new Disclosure(openSections.contains(offset)) : drawings.get(offset);
  }

  Section sectionAt( int offset ) {
    return sections.get(offset);
  }

  Set<Integer> initiallyOpen( ) {
    return initiallyOpen;
  }
}
