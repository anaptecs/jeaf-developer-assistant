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
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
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
   * Elements with space above and below them, like paragraphs in Markdown.
   */
  private static final Set<String> BLOCKS =
      Set.of("p", "pre", "ul", "ol", "dl", "blockquote", "table", "details", "h1", "h2", "h3", "h4", "h5", "h6");

  /**
   * Their content starts next to the bullet.
   */
  private static final Set<String> FIRST_IN_ENTRY = Set.of("p", "div", "pre");

  private static final double ENTRY_SPACE = 0.2;

  private static final double CODE_SPACE_IN_LIST = 0.4;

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

  /**
   * Start and end of names like &amp;quot; between the tags.
   */
  private final Map<Integer, Integer> symbols = new HashMap<>();

  private final Map<Integer, Drawing> drawings = new HashMap<>();

  private final Map<Integer, Section> sections = new HashMap<>();

  private final Set<Integer> initiallyOpen = new HashSet<>();

  private final int[] quoteDepth;

  private final int[] listDepth;

  private final BitSet codeLines = new BitSet();

  /**
   * Characters in code blocks.
   */
  private final BitSet code = new BitSet();

  /**
   * Space between the texts before and after an offset, in lines.
   */
  private final NavigableMap<Integer, Double> spaces = new TreeMap<>();

  HtmlTags( ParsedMarkdown markdown ) {
    this.markdown = markdown;
    quoteDepth = new int[markdown.lineCount()];
    listDepth = new int[markdown.lineCount()];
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
    int text = start;
    while (matcher.find()) {
      addSymbols(text, matcher.start());
      text = matcher.end();
      hidden.set(matcher.start(), matcher.end());
      markdown.mark(matcher.start(), matcher.end(), MARKER);
      if (matcher.group(2) != null) {
        tags.add(new Tag(matcher.group(2).toLowerCase(Locale.ROOT), !matcher.group(1).isEmpty(), matcher.group(3),
            matcher.start(), matcher.end()));
      }
    }
    addSymbols(text, end);
  }

  private void addSymbols( int start, int end ) {
    Matcher matcher = Symbol.ENTITY.matcher(markdown.getSource()).region(start, end);
    while (matcher.find()) {
      symbols.put(matcher.start(), matcher.end());
    }
  }

  private void drawSymbol( int start, int end ) {
    String symbol = Symbol.decode(markdown.getSource().substring(start, end));
    if (symbol != null) {
      drawings.put(start, new Symbol(symbol, markdown.attributesAt(start, MarkdownMode.DISPLAY)));
      hidden.set(start + 1, end);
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
        addSpace(tag.name, open, tag.start);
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
      addSpace(tag.name, open, tag.end);
      block(startTag, tag, open);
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
    for (int i = 0; i < tags.size(); i++) {
      if (tags.get(i).name.equals("li") && !tags.get(i).closing) {
        joinWithBullet(i);
      }
    }
    // Symbols look like the text around them, so that all formats have to be known
    symbols.forEach(this::drawSymbol);
  }

  private void addSpace( String name, Deque<Tag> open, int offset ) {
    boolean inList = open.stream().anyMatch(other -> LISTS.contains(other.name));
    double space = name.equals("li") ? ENTRY_SPACE : !BLOCKS.contains(name) || inList && LISTS.contains(name) ? 0
        : inList && name.equals("pre") ? CODE_SPACE_IN_LIST : 1;
    spaces.merge(offset, space, Math::max);
  }

  /**
   * @param open Elements around this one.
   */
  private void block( Tag start, Tag end, Deque<Tag> open ) {
    int firstLine = markdown.lineAt(start.start);
    int lastLine = markdown.lineAt(end.start);
    if (start.name.equals("blockquote")) {
      for (int line = firstLine; line <= lastLine; line++) {
        quoteDepth[line]++;
      }
    }
    else if (start.name.equals("li")) {
      int depth = listDepth(open);
      for (int line = firstLine; line <= lastLine; line++) {
        listDepth[line] = Math.max(listDepth[line], depth);
      }
    }
    else if (start.name.equals("pre")) {
      codeBlock(start.end, end.start);
    }
  }

  private static int listDepth( Deque<Tag> open ) {
    return Math.max(1, (int) open.stream().filter(other -> LISTS.contains(other.name)).count());
  }

  private void codeBlock( int start, int end ) {
    String source = markdown.getSource();
    int first = start;
    if (first < end && source.charAt(first) == '\n') {
      hidden.set(first++);
    }
    int last = end;
    while (last > first && (hidden.get(last - 1) || Character.isWhitespace(source.charAt(last - 1)))) {
      last--;
    }
    if (last > first) {
      code.set(first, last);
      codeLines.set(markdown.lineAt(first), markdown.lineAt(last - 1) + 1);
    }
  }

  /**
   * The content of an entry may start in one of the following lines.
   */
  private void joinWithBullet( int index ) {
    String source = markdown.getSource();
    BitSet blanks = new BitSet();
    int offset = tags.get(index).end;
    for (int next = index + 1;; next++) {
      int text = offset;
      while (text < source.length() && Character.isWhitespace(source.charAt(text))) {
        text++;
      }
      // Markdown starts behind an empty line
      if (text == source.length() || markdown.lineAt(text) > markdown.lineAt(offset) + 1) {
        return;
      }
      blanks.set(offset, text);
      Tag tag = next < tags.size() && tags.get(next).start == text ? tags.get(next) : null;
      if (tag != null && (tag.closing || tag.name.equals("li") || BLOCKS.contains(tag.name) && !FIRST_IN_ENTRY.contains(tag.name))) {
        return;
      }
      if (tag == null || !FIRST_IN_ENTRY.contains(tag.name)) {
        break;
      }
      if (tag.name.equals("pre")) {
        codeLines.set(markdown.lineAt(tags.get(index).start));
        spaces.merge(tags.get(index).start, CODE_SPACE_IN_LIST, Math::max);
        break;
      }
      offset = tag.end;
    }
    hidden.or(blanks);
  }

  int quoteDepth( int line ) {
    return quoteDepth[line];
  }

  int listDepth( int line ) {
    return listDepth[line];
  }

  boolean isCodeLine( int line ) {
    return codeLines.get(line);
  }

  boolean isCode( int offset ) {
    return code.get(offset);
  }

  /**
   * @return Space between two texts, in lines.
   */
  double spaceBetween( int end, int start ) {
    return spaces.subMap(end, true, start, true).values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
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
      int depth = listDepth(open);
      markdown.addListLine(markdown.lineAt(tag.start), depth, tag.end);
      draw(tag, new Bullet(depth));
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
