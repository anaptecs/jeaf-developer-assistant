package com.anaptecs.jeaf.live.markdown;

import static com.anaptecs.jeaf.live.markdown.TextAttributes.BOLD;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.CODE;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.CODE_BLOCK;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.HEADING_SHIFT;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.ITALIC;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.LINK;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.MARKER;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.STRIKETHROUGH;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.SYNTAX_SHIFT;
import static com.anaptecs.jeaf.live.markdown.TextAttributes.TABLE;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TableRow;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.Code;
import org.commonmark.node.Delimited;
import org.commonmark.node.Emphasis;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.ListItem;
import org.commonmark.node.Node;
import org.commonmark.node.SourceSpan;
import org.commonmark.node.StrongEmphasis;
import org.commonmark.node.Text;
import org.commonmark.node.ThematicBreak;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;

import com.anaptecs.jeaf.live.markdown.HtmlTags.Section;
import com.anaptecs.jeaf.live.markdown.MarkdownTable.Cell;

/**
 * Describes how a Markdown text is displayed. All positions are offsets in the Markdown text.
 */
final class ParsedMarkdown {
  private static final Parser PARSER = Parser.builder().extensions(List.of(TablesExtension.create()))
      .customDelimiterProcessor(new Strikethrough.Processor()).includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
      .build();

  private static final Pattern WEB_ADDRESS = Pattern.compile("(?i)\\bhttps?://[^\\s<>\"]*[^\\s<>\"'.,:;!?*_~)\\]]");

  /**
   * Parts of normal text without words: names after an @, mail addresses and symbols like &amp;nbsp;.
   */
  private static final Pattern NO_WORDS = Pattern.compile("[\\p{L}\\p{N}_.+-]*@[\\p{L}\\p{N}_./-]*|&#?\\w+;|[<&]");

  private static final Pattern TASK = Pattern.compile("\\[[ xX]](?= |$)");

  private static final String ESCAPABLE = "\\`*_{}[]()#+-.!|<>~\"'$%&,/:;=?@^";

  /**
   * Range that is hidden as long as the cursor doesn't touch the element it belongs to.
   */
  record Hidden( int start, int end, int touchStart, int touchEnd ) {
    boolean isTouchedBy( int offset ) {
      return offset >= touchStart && offset <= touchEnd;
    }
  }

  /**
   * @param touchStart The source is shown while the cursor is between these offsets, -1 if the drawing is always shown.
   */
  record Drawn( Drawing drawing, int touchStart, int touchEnd ) {
    boolean isTouchedBy( int offset ) {
      return touchStart >= 0 && offset >= touchStart && offset <= touchEnd;
    }
  }

  /**
   * Offsets of a code block and of the name of its language.
   */
  record CodeBlock( int start, int end, int languageStart, int languageEnd ) {
  }

  record LinkRange( int start, int end, String target ) {
  }

  private final String source;

  private final Highlighter highlighter;

  private final TextLinks textLinks;

  private final Node document;

  private final int[] attributes;

  private final List<Hidden> hidden = new ArrayList<>();

  private final Map<Integer, Drawn> drawings = new HashMap<>();

  private final List<CodeBlock> codeBlocks = new ArrayList<>();

  private final List<LinkRange> links = new ArrayList<>();

  /**
   * Start of the headings by their name in links.
   */
  private final Map<String, Integer> anchors = new HashMap<>();

  /**
   * <code>null</code> if tags are shown as text.
   */
  private final HtmlTags html;

  private final int[] lineStarts;

  private final int[] quoteDepth;

  private final int[] listDepth;

  private final boolean[] codeLine;

  private final int[] prefixEnd;

  /**
   * @param htmlSupported <code>false</code> to show HTML tags as text.
   * @param highlighter <code>null</code> to show code in one color.
   */
  ParsedMarkdown( String source, boolean htmlSupported, Highlighter highlighter, TextLinks textLinks ) {
    this.source = source;
    this.highlighter = highlighter;
    this.textLinks = textLinks;
    attributes = new int[source.length() + 1];
    lineStarts = findLines(source);
    int count = lineStarts.length - 1;
    quoteDepth = new int[count];
    listDepth = new int[count];
    codeLine = new boolean[count];
    prefixEnd = Arrays.copyOf(lineStarts, count);
    html = htmlSupported ? new HtmlTags(this) : null;
    document = PARSER.parse(source);
    visit(document, 0);
    if (html != null) {
      html.finish();
      // Tags can change the format of symbols
      drawings.replaceAll(( offset, drawn ) -> drawn.drawing instanceof Symbol symbol
          ? new Drawn(new Symbol(symbol.text(), attributes[offset]), drawn.touchStart, drawn.touchEnd) : drawn);
    }
  }

  /**
   * @return Start of each line and the end of the last one.
   */
  private static int[] findLines( String source ) {
    List<Integer> starts = new ArrayList<>(List.of(0));
    for (int i = source.indexOf('\n'); i >= 0; i = source.indexOf('\n', i + 1)) {
      starts.add(i + 1);
    }
    starts.add(source.length() + 1);
    return starts.stream().mapToInt(Integer::intValue).toArray();
  }

  String getSource( ) {
    return source;
  }

  /**
   * @return Text with the same length as the source that only contains the words of the author. Everything else is replaced by
   *         blanks, for example code, links and names of users.
   */
  String getPlainText( ) {
    char[] result = source.toCharArray();
    for (int i = 0; i < result.length; i++) {
      result[i] = result[i] == '\n' ? '\n' : ' ';
    }
    copyText(document, result);
    for (int i = 0; i < result.length; i++) {
      if ((attributes[i] & LINK) != 0) {
        result[i] = ' ';
      }
    }
    for (Pattern pattern : List.of(WEB_ADDRESS, NO_WORDS)) {
      Matcher matcher = pattern.matcher(new String(result));
      while (matcher.find()) {
        Arrays.fill(result, matcher.start(), matcher.end(), ' ');
      }
    }
    return new String(result);
  }

  private void copyText( Node node, char[] result ) {
    if (node instanceof Link || node instanceof Image) {
      return;
    }
    if (node instanceof Text) {
      for (SourceSpan span : node.getSourceSpans()) {
        source.getChars(span.getInputIndex(), end(span), result, span.getInputIndex());
      }
    }
    for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
      copyText(child, result);
    }
  }

  int lineAt( int offset ) {
    int index = Arrays.binarySearch(lineStarts, 0, lineStarts.length - 1, offset);
    return index >= 0 ? index : -index - 2;
  }

  int lineCount( ) {
    return lineStarts.length - 1;
  }

  int lineStart( int line ) {
    return lineStarts[line];
  }

  int lineEnd( int line ) {
    return lineStarts[line + 1] - 1;
  }

  int attributesAt( int offset, MarkdownMode mode ) {
    return isHtmlUsed(mode) && html.isCode(offset) ? attributes[offset] & ~CODE | CODE_BLOCK : attributes[offset];
  }

  private boolean isHtmlUsed( MarkdownMode mode ) {
    return html != null && mode == MarkdownMode.DISPLAY;
  }

  int quoteDepth( int line, MarkdownMode mode ) {
    return quoteDepth[line] + (isHtmlUsed(mode) ? html.quoteDepth(line) : 0);
  }

  int listDepth( int line, MarkdownMode mode ) {
    return isHtmlUsed(mode) ? Math.max(listDepth[line], html.listDepth(line)) : listDepth[line];
  }

  boolean isCode( int line, MarkdownMode mode ) {
    return codeLine[line] || isHtmlCode(line, mode);
  }

  boolean isHtmlCode( int line, MarkdownMode mode ) {
    return isHtmlUsed(mode) && html.isCodeLine(line);
  }

  /**
   * @return Space between two texts in lines, 0 if there is only the one of the Markdown.
   */
  double spaceBetween( int end, int start, MarkdownMode mode ) {
    return isHtmlUsed(mode) ? html.spaceBetween(end, start) : 0;
  }

  int listDepth( int line ) {
    return listDepth[line];
  }

  boolean isCode( int line ) {
    return codeLine[line];
  }

  /**
   * @return End of the characters that are placed in front of the text, for example of a list marker.
   */
  int prefixEnd( int line ) {
    return prefixEnd[line];
  }

  /**
   * @return <code>null</code> if the cursor is not in a code block.
   */
  CodeBlock codeBlockAt( int offset ) {
    return codeBlocks.stream().filter(block -> offset >= block.start && offset <= block.end).findFirst().orElse(null);
  }

  /**
   * @return Address or <code>null</code>.
   */
  String linkAt( int offset ) {
    // The innermost element is the last one
    String target = null;
    for (LinkRange link : links) {
      if (offset >= link.start && offset < link.end) {
        target = link.target;
      }
    }
    return target;
  }

  /**
   * @param anchor Name of a heading in links, for example <code>build-and-test</code>.
   * @return Start of the heading, -1 if there is none.
   */
  int headingAt( String anchor ) {
    return anchors.getOrDefault(anchor.toLowerCase(Locale.ROOT), -1);
  }

  /**
   * Uses the same names as GitHub.
   */
  private void addAnchor( Heading heading, int start ) {
    StringBuilder title = new StringBuilder();
    addText(heading, title);
    String name = title.toString().strip().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{M}\\p{N}_ -]", "").replace(' ', '-');
    String anchor = name;
    for (int i = 1; anchors.containsKey(anchor); i++) {
      anchor = name + "-" + i;
    }
    anchors.put(anchor, start);
  }

  private static void addText( Node node, StringBuilder text ) {
    if (node instanceof Text literal) {
      text.append(literal.getLiteral());
    }
    else if (node instanceof Code code) {
      text.append(code.getLiteral());
    }
    for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
      addText(child, text);
    }
  }

  /**
   * @param openSections Start of the sections that are not collapsed.
   * @param cursors Positions of the cursor and of the other end of the selection.
   */
  BitSet createHidden( MarkdownMode mode, Set<Integer> openSections, int... cursors ) {
    BitSet result = new BitSet(source.length());
    if (mode == MarkdownMode.SOURCE) {
      return result;
    }
    for (Hidden range : hidden) {
      if (mode == MarkdownMode.DISPLAY || Arrays.stream(cursors).noneMatch(range::isTouchedBy)) {
        result.set(range.start, range.end);
      }
    }
    if (mode == MarkdownMode.DISPLAY) {
      if (html != null) {
        html.hide(result, openSections);
      }
      hideEmptyLines(result);
    }
    return result;
  }

  /**
   * One empty line between two paragraphs is enough, as on GitHub and Bitbucket.
   */
  private void hideEmptyLines( BitSet result ) {
    boolean previousEmpty = true;
    // A line can continue in the next one if its line break is hidden
    boolean empty = true;
    int visibleEnd = 0;
    for (int line = 0; line < lineCount(); line++) {
      int start = lineStarts[line];
      int end = lineEnd(line);
      if (isCode(line, MarkdownMode.DISPLAY) || !isBlank(result, start, end)) {
        empty = false;
        visibleEnd = end;
      }
      if (result.get(end)) {
        continue;
      }
      if (empty && previousEmpty) {
        result.set(start, Math.min(end + 1, source.length()));
      }
      previousEmpty = empty;
      empty = true;
    }
    result.set(visibleEnd, source.length());
  }

  boolean isBlank( BitSet hiddenRanges, int start, int end ) {
    for (int i = hiddenRanges.nextClearBit(start); i < end; i = hiddenRanges.nextClearBit(i + 1)) {
      if (!Character.isWhitespace(source.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  /**
   * @return <code>null</code> if the character itself is shown.
   */
  Drawing drawingAt( int offset, MarkdownMode mode, Set<Integer> openSections, int... cursors ) {
    if (mode == MarkdownMode.SOURCE) {
      return null;
    }
    if (mode == MarkdownMode.DISPLAY && html != null) {
      Drawing drawing = html.drawingAt(offset, openSections);
      if (drawing != null) {
        return drawing;
      }
    }
    Drawn drawn = drawings.get(offset);
    return drawn == null || mode == MarkdownMode.LIVE && Arrays.stream(cursors).anyMatch(drawn::isTouchedBy) ? null
        : drawn.drawing;
  }

  /**
   * @return Section that is opened or closed with the drawing at this offset, <code>null</code> for others.
   */
  Section sectionAt( int offset ) {
    return html == null ? null : html.sectionAt(offset);
  }

  Set<Integer> initiallyOpenSections( ) {
    return html == null ? Set.of() : html.initiallyOpen();
  }

  private void visit( Node node, int contentIndent ) {
    int indent = contentIndent;
    List<SourceSpan> spans = node.getSourceSpans();
    if (!spans.isEmpty()) {
      int start = start(node);
      int end = end(node);
      if (node instanceof Heading || node instanceof ThematicBreak || node instanceof TableBlock) {
        start = skipSpaces(start, end);
      }
      if (node instanceof Image image) {
        mark(start, end, MARKER);
        hide(start + 1, end, start, end);
        drawings.put(start, new Drawn(new Picture(image.getDestination(), source.substring(start(node.getFirstChild(), start),
            end(node.getLastChild(), start)), 0), -1, -1));
        return;
      }
      if (node instanceof TableBlock) {
        mark(start, end, TABLE);
        hide(start + 1, end, start, end);
        drawings.put(start, new Drawn(createTable(node, start, end), start, end));
        return;
      }
      if (node instanceof ListItem item) {
        indent = listItem(item, contentIndent);
      }
      else {
        format(node, start, end);
      }
    }
    for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
      visit(child, indent);
    }
  }

  private void format( Node node, int start, int end ) {
    if (node instanceof Text) {
      text(node, start, end);
    }
    else if (inlineAttribute(node) != 0) {
      inline(start, end, node instanceof Code ? countTicks(start) : ((Delimited) node).getOpeningDelimiter().length(),
          inlineAttribute(node));
    }
    else if (node instanceof Link link) {
      link(link, start, end);
    }
    else if (node instanceof HtmlInline || node instanceof HtmlBlock) {
      if (html != null) {
        html.add(start, end);
      }
    }
    else if (node instanceof HardLineBreak) {
      if (source.charAt(start) == '\\') {
        marker(start, start + 1, start, start + 1);
      }
    }
    else if (node instanceof Heading heading) {
      heading(heading, start, end);
      addAnchor(heading, start);
    }
    else if (node instanceof ThematicBreak) {
      mark(start, end, MARKER);
      hide(start + 1, end, start, end);
      drawings.put(start, new Drawn(new Rule(), start, end));
    }
    else if (node instanceof FencedCodeBlock code) {
      fencedCode(code, start, end);
    }
    else if (node instanceof IndentedCodeBlock) {
      code(node);
    }
    else if (node instanceof BlockQuote) {
      quote(node);
    }
  }

  /**
   * @return 0 for all other elements.
   */
  private static int inlineAttribute( Node node ) {
    return node instanceof StrongEmphasis ? BOLD : node instanceof Emphasis ? ITALIC : node instanceof Code ? CODE
        : node instanceof Strikethrough ? STRIKETHROUGH : 0;
  }

  private static int start( Node node ) {
    return node.getSourceSpans().get(0).getInputIndex();
  }

  private static int start( Node node, int defaultValue ) {
    return node == null || node.getSourceSpans().isEmpty() ? defaultValue : start(node);
  }

  private static int end( Node node ) {
    return end(node.getSourceSpans().get(node.getSourceSpans().size() - 1));
  }

  private static int end( Node node, int defaultValue ) {
    return node == null || node.getSourceSpans().isEmpty() ? defaultValue : end(node);
  }

  private static int end( SourceSpan span ) {
    return span.getInputIndex() + span.getLength();
  }

  private int countTicks( int start ) {
    int offset = start;
    while (source.charAt(offset) == '`') {
      offset++;
    }
    return offset - start;
  }

  private int skipSpaces( int start, int end ) {
    int offset = start;
    while (offset < end && Character.isWhitespace(source.charAt(offset))) {
      offset++;
    }
    return offset;
  }

  void mark( int start, int end, int attribute ) {
    for (int i = start; i < end; i++) {
      attributes[i] |= attribute;
    }
  }

  void addLink( int start, int end, String target ) {
    mark(start, end, LINK);
    links.add(new LinkRange(start, end, target));
  }

  void addListLine( int line, int depth, int contentStart ) {
    listDepth[line] = Math.max(listDepth[line], depth);
    prefixEnd[line] = Math.max(prefixEnd[line], contentStart);
  }

  private void hide( int start, int end, int touchStart, int touchEnd ) {
    if (end > start) {
      hidden.add(new Hidden(start, end, touchStart, touchEnd));
    }
  }

  private void marker( int start, int end, int touchStart, int touchEnd ) {
    mark(start, end, MARKER);
    hide(start, end, touchStart, touchEnd);
  }

  private void inline( int start, int end, int delimiter, int attribute ) {
    mark(start, end, attribute);
    marker(start, start + delimiter, start, end);
    marker(end - delimiter, end, start, end);
  }

  private void link( Link link, int start, int end ) {
    int textStart = start(link.getFirstChild(), start);
    int textEnd = end(link.getLastChild(), end);
    addLink(textStart, textEnd, link.getDestination());
    marker(start, textStart, start, end);
    marker(textEnd, end, start, end);
  }

  private void text( Node node, int start, int end ) {
    for (int i = start; i < end - 1; i++) {
      if (source.charAt(i) == '\\' && ESCAPABLE.indexOf(source.charAt(i + 1)) >= 0) {
        marker(i, i + 1, i, i + 2);
        i++;
      }
    }
    Matcher entity = Symbol.ENTITY.matcher(source).region(start, end);
    while (entity.find()) {
      boolean escaped = entity.start() > start && source.charAt(entity.start() - 1) == '\\'
          && (attributes[entity.start() - 1] & MARKER) != 0;
      String symbol = escaped ? null : Symbol.decode(entity.group());
      if (symbol != null) {
        hide(entity.start() + 1, entity.end(), entity.start(), entity.end());
        drawings.put(entity.start(), new Drawn(new Symbol(symbol, attributes[entity.start()]), entity.start(), entity.end()));
      }
    }
    Node parent = node.getParent();
    while (parent != null && !(parent instanceof Link)) {
      parent = parent.getParent();
    }
    if (parent == null) {
      Matcher address = WEB_ADDRESS.matcher(source).region(start, end);
      while (address.find()) {
        addLink(address.start(), address.end(), address.group());
      }
      textLinks.find(source, start, end, ( linkStart, linkEnd, target ) -> {
        if ((attributes[linkStart] & LINK) == 0) {
          addLink(linkStart, linkEnd, target);
        }
      });
    }
  }

  private void heading( Heading heading, int start, int end ) {
    int line = lineAt(start);
    int lastLine = lineAt(end);
    boolean underlined = source.charAt(start) != '#';
    // A single dash below a text is the start of a list that is just being typed
    if (underlined && source.substring(lineStarts[lastLine], end).trim().equals("-")) {
      return;
    }
    mark(start, end, BOLD | heading.getLevel() << HEADING_SHIFT);
    if (!underlined) {
      int text = start(heading.getFirstChild(), end);
      marker(start, text, lineStarts[line], lineEnd(line));
      prefixEnd[line] = text;
    }
    else if (lastLine > line) {
      marker(lineStarts[lastLine] - 1, end, start, end);
    }
  }

  private void fencedCode( FencedCodeBlock code, int start, int end ) {
    code(code);
    int first = lineAt(start);
    int last = lineAt(end);
    marker(start, Math.min(source.length(), lineEnd(first) + 1), start, end);
    if (code.getClosingFenceLength() != null && last > first) {
      marker(lineStarts[last] - 1, end, start, end);
    }
    int languageStart = skipSpaces(start, end);
    char fence = source.charAt(languageStart);
    while (languageStart < lineEnd(first) && source.charAt(languageStart) == fence) {
      languageStart++;
    }
    languageStart = skipSpaces(languageStart, lineEnd(first));
    int languageEnd = languageStart;
    while (languageEnd < lineEnd(first) && !Character.isWhitespace(source.charAt(languageEnd))) {
      languageEnd++;
    }
    codeBlocks.add(new CodeBlock(start, end, languageStart, languageEnd));
    if (highlighter != null && languageEnd > languageStart) {
      highlight(code, source.substring(languageStart, languageEnd));
    }
  }

  private void code( Node code ) {
    for (SourceSpan span : code.getSourceSpans()) {
      mark(span.getInputIndex(), end(span), CODE_BLOCK);
    }
    // Empty lines have no position of their own
    Arrays.fill(codeLine, lineAt(start(code)), lineAt(end(code)) + 1, true);
  }

  private void highlight( FencedCodeBlock code, String language ) {
    List<SourceSpan> spans = code.getSourceSpans();
    List<SourceSpan> lines = spans.subList(1, code.getClosingFenceLength() == null ? spans.size() : spans.size() - 1);
    List<List<Highlighter.Token>> tokens = highlighter.highlight(language,
        lines.stream().map(span -> source.substring(span.getInputIndex(), end(span))).toList());
    for (int i = 0; i < tokens.size(); i++) {
      int offset = lines.get(i).getInputIndex();
      for (Highlighter.Token token : tokens.get(i)) {
        mark(offset + token.start(), offset + token.end(),
            token.style() << SYNTAX_SHIFT | highlighter.getStyle(token.style()).attributes());
      }
    }
  }

  private void quote( Node quote ) {
    for (SourceSpan span : quote.getSourceSpans()) {
      int start = span.getInputIndex();
      int end = end(span);
      int line = lineAt(start);
      quoteDepth[line]++;
      int sign = skipSpaces(start, end);
      // The sign can be missing in the following lines
      if (sign < end && source.charAt(sign) == '>') {
        int text = sign + 1 < end && source.charAt(sign + 1) == ' ' ? sign + 2 : sign + 1;
        marker(start, text, lineStarts[line], lineEnd(line));
        prefixEnd[line] = text;
      }
    }
  }

  /**
   * @return Number of characters in front of the text of the entry.
   */
  private int listItem( ListItem item, int contentIndent ) {
    int markerWidth = item.getContentIndent() == null ? 2 : item.getContentIndent();
    int indent = contentIndent + markerWidth;
    boolean first = true;
    for (SourceSpan span : item.getSourceSpans()) {
      int start = first ? skipSpaces(span.getInputIndex(), end(span)) : span.getInputIndex();
      int line = lineAt(start);
      listDepth[line]++;
      int text = lineStarts[line];
      while (text < lineEnd(line) && source.charAt(text) == ' '
          && (first ? text < start : text - lineStarts[line] < indent)) {
        text++;
      }
      hide(lineStarts[line], text, lineStarts[line], text);
      if (first) {
        first = false;
        listMarker(start, Math.min(span.getInputIndex() + markerWidth, lineEnd(line)), line);
      }
      else {
        prefixEnd[line] = Math.max(prefixEnd[line], text);
      }
    }
    return indent;
  }

  private void listMarker( int start, int content, int line ) {
    prefixEnd[line] = content;
    Matcher task = TASK.matcher(source).region(content, lineEnd(line));
    if (task.lookingAt()) {
      // Behind the closing bracket the box is already visible, so that it appears as soon as it is typed
      hide(start, content, start, content + 2);
      hide(content + 1, content + 3, start, content + 2);
      drawings.put(content, new Drawn(new CheckBox(source.charAt(content + 1) != ' '), start, content + 2));
      prefixEnd[line] = Math.min(content + 4, lineEnd(line));
    }
    else if (!Character.isDigit(source.charAt(start))) {
      drawings.put(start, new Drawn(new Bullet(listDepth[line]), -1, -1));
    }
  }

  private MarkdownTable createTable( Node table, int start, int end ) {
    List<List<Cell>> rows = new ArrayList<>();
    for (Node part = table.getFirstChild(); part != null; part = part.getNext()) {
      for (Node row = part.getFirstChild(); row instanceof TableRow; row = row.getNext()) {
        List<Cell> cells = new ArrayList<>();
        for (Node cell = row.getFirstChild(); cell instanceof TableCell tableCell; cell = cell.getNext()) {
          cells.add(createCell(tableCell, start));
        }
        rows.add(cells);
      }
    }
    return new MarkdownTable(source.substring(start, end), rows);
  }

  private Cell createCell( TableCell cell, int tableStart ) {
    CellText text = new CellText(tableStart);
    collect(cell, cell.isHeader() ? BOLD : 0, null, text);
    int start = cell.getSourceSpans().isEmpty() ? 0 : Math.min(start(cell) + 1, end(cell)) - tableStart;
    return new Cell(start, text.text.toString(), text.attributes.stream().mapToInt(Integer::intValue).toArray(),
        text.offsets.stream().mapToInt(Integer::intValue).toArray(), cell.getAlignment());
  }

  private static final class CellText {
    private final int tableStart;

    private final StringBuilder text = new StringBuilder();

    private final List<Integer> attributes = new ArrayList<>();

    private final List<Integer> offsets = new ArrayList<>();

    private CellText( int tableStart ) {
      this.tableStart = tableStart;
    }

    private void add( String part, int attribute, int offset ) {
      text.append(part);
      for (int i = 0; i < part.length(); i++) {
        attributes.add(attribute);
        offsets.add(offset - tableStart + i);
      }
    }
  }

  private void collect( Node parent, int parentAttribute, String link, CellText cell ) {
    int attribute = parentAttribute;
    for (Node node = parent.getFirstChild(); node != null; node = node.getNext()) {
      int start = start(node, cell.tableStart);
      if (node instanceof Text text) {
        cellText(text.getLiteral(), attribute, start, end(node, start), link, cell);
      }
      else if (node instanceof Code code) {
        cell.add(code.getLiteral(), attribute | CODE, start + 1);
      }
      else if (node instanceof HtmlInline tag) {
        if (html == null) {
          cell.add(tag.getLiteral(), attribute, start);
        }
        else if (tag.getLiteral().matches("(?i)<br\\s*/?>")) {
          cell.add("\n", attribute, start);
        }
        else {
          int tagAttribute = HtmlTags.attributeOf(tag.getLiteral());
          attribute = tag.getLiteral().startsWith("</") ? attribute & ~tagAttribute | parentAttribute : attribute | tagAttribute;
        }
      }
      else if (node instanceof Link nodeLink) {
        collect(node, attribute | LINK, nodeLink.getDestination(), cell);
      }
      else if (node instanceof Image image && node.getFirstChild() == null) {
        cell.add(image.getDestination(), attribute, start);
      }
      else {
        collect(node, attribute | inlineAttribute(node), link, cell);
      }
    }
  }

  private void cellText( String literal, int attribute, int start, int end, String link, CellText cell ) {
    if (link != null) {
      links.add(new LinkRange(start, end, link));
      cell.add(literal, attribute, start);
      return;
    }
    Matcher address = WEB_ADDRESS.matcher(literal);
    int offset = 0;
    while (address.find()) {
      cell.add(literal.substring(offset, address.start()), attribute, start + offset);
      cell.add(address.group(), attribute | LINK, start + address.start());
      links.add(new LinkRange(start + address.start(), start + address.end(), address.group()));
      offset = address.end();
    }
    cell.add(literal.substring(offset), attribute, start + offset);
  }
}
