package com.anaptecs.jeaf.live.markdown;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;

/**
 * Transfers formats to the text control. Only lines that look different than before are changed.
 */
final class LineFormatter {
  /**
   * Part of a line with the same format.
   *
   * @param drawing <code>null</code> for text.
   */
  private record Run( int length, int attributes, Drawing drawing ) {
  }

  /**
   * @param width Available width, 0 if the line doesn't depend on it.
   */
  private record Look( List<Run> runs, int indent, int wrapIndent, boolean code, int quoteDepth, int width ) {
  }

  /**
   * Everything that is needed to find out how a character looks.
   *
   * @param openSections Sections that are not collapsed.
   * @param misspelled Offsets of misspelled words.
   * @param cursors Offsets of both ends of the selection, empty if there is no cursor.
   */
  record State( ParsedMarkdown markdown, MarkdownSource source, MarkdownMode mode, Set<Integer> openSections, BitSet misspelled,
      int... cursors ) {
    private Drawing drawingAt( int offset ) {
      return markdown.drawingAt(offset, mode, openSections, cursors);
    }

    private int attributesAt( int offset ) {
      int attributes = markdown.attributesAt(offset) | (misspelled.get(offset) ? TextAttributes.MISSPELLED : 0);
      return mode == MarkdownMode.SOURCE ? attributes & ~TextAttributes.HEADING | TextAttributes.TABLE : attributes;
    }
  }

  private final StyledText text;

  private final Pictures pictures;

  /**
   * Indent of the text in relation to the width of a letter, so that the characters of headings can appear next to it.
   */
  private final int margin;

  /**
   * One entry per line of the text control, <code>null</code> if the line has to be formatted.
   */
  private final List<Look> looks = new ArrayList<>(Collections.singletonList(null));

  LineFormatter( StyledText text, Pictures pictures, int margin ) {
    this.text = text;
    this.pictures = pictures;
    this.margin = margin;
  }

  /**
   * Has to be called before lines are changed.
   */
  void linesChange( int firstLine, int removed, int added ) {
    looks.set(firstLine, null);
    looks.subList(firstLine + 1, firstLine + 1 + removed).clear();
    looks.addAll(firstLine + 1, Collections.nCopies(added, null));
  }

  /**
   * Has to be called after the complete text was replaced.
   */
  void reset( ) {
    looks.clear();
    looks.addAll(Collections.nCopies(text.getLineCount(), null));
  }

  boolean dependsOnWidth( ) {
    return looks.stream().anyMatch(look -> look != null && look.width > 0);
  }

  /**
   * @return <code>true</code> if there is one format for each line.
   */
  boolean isComplete( ) {
    return looks.size() == text.getLineCount() && !looks.contains(null);
  }

  /**
   * @param force <code>true</code> to format all lines again.
   */
  void format( State state, MarkdownTheme theme, int availableWidth, boolean force ) {
    // Many single changes are slow, so that all formats are set at once if everything is new
    boolean all = force || looks.stream().allMatch(Objects::isNull);
    List<StyleRange> allRanges = new ArrayList<>();
    int offset = 0;
    int viewOffset = 0;
    for (int line = 0; line < looks.size(); line++) {
      offset = state.source.nextVisible(offset);
      LineReader reader = new LineReader(state, theme, availableWidth, offset);
      offset = reader.end + 1;
      Look look = reader.createLook();
      if (all || !look.equals(looks.get(line))) {
        looks.set(line, look);
        List<StyleRange> ranges = createRanges(look, theme, viewOffset);
        if (all) {
          allRanges.addAll(ranges);
        }
        else {
          if (reader.length > 0) {
            text.replaceStyleRanges(viewOffset, reader.length, ranges.toArray(StyleRange[]::new));
          }
          formatLine(look, theme, line);
        }
      }
      viewOffset += reader.length + 1;
    }
    if (all) {
      text.setStyleRanges(allRanges.toArray(StyleRange[]::new));
      // From the end, as the text control measures all lines below again after each change
      for (int line = looks.size() - 1; line >= 0; line--) {
        formatLine(looks.get(line), theme, line);
      }
    }
  }

  /**
   * Reads the visible part of one line.
   */
  private final class LineReader {
    private final State state;

    private final MarkdownTheme theme;

    private final int availableWidth;

    private final int first;

    private final List<Run> runs = new ArrayList<>();

    /**
     * Offset of the line break.
     */
    private int end;

    private int length;

    /**
     * Width of the characters in front of the text.
     */
    private int prefix;

    private LineReader( State state, MarkdownTheme theme, int availableWidth, int start ) {
      this.state = state;
      this.theme = theme;
      this.availableWidth = availableWidth;
      first = start;
      read();
    }

    private void read( ) {
      int prefixEnd = state.markdown.prefixEnd(state.markdown.lineAt(first));
      StringBuilder part = new StringBuilder();
      int attributes = 0;
      int offset = first;
      while (offset < state.source.length() && state.source.charAt(offset) != '\n') {
        Drawing drawing = state.drawingAt(offset);
        int current = drawing == null ? state.attributesAt(offset) : 0;
        if (part.length() > 0 && (drawing != null || current != attributes || offset >= prefixEnd && offset - 1 < prefixEnd)) {
          addText(part, attributes, offset <= prefixEnd);
        }
        if (drawing == null) {
          attributes = current;
          part.append(state.source.charAt(offset));
        }
        else {
          runs.add(new Run(1, 0, drawing));
          prefix += offset < prefixEnd ? drawing.measure(theme, pictures, availableWidth).width : 0;
        }
        length++;
        offset = state.source.nextVisible(offset + 1);
      }
      if (part.length() > 0) {
        addText(part, attributes, offset <= prefixEnd);
      }
      end = offset;
    }

    private void addText( StringBuilder part, int attributes, boolean isPrefix ) {
      runs.add(new Run(part.length(), attributes, null));
      prefix += isPrefix ? theme.getWidth(part.toString(), attributes) : 0;
      part.setLength(0);
    }

    private Look createLook( ) {
      int line = state.markdown.lineAt(first);
      boolean code = state.markdown.isCode(line);
      if (state.mode == MarkdownMode.SOURCE) {
        return new Look(runs, 0, 0, code, 0, 0);
      }
      int quoteDepth = state.markdown.quoteDepth(line);
      int em = theme.getEm();
      int content = margin * em + state.markdown.listDepth(line) * em * 3 / 2 + quoteDepth * em;
      boolean wide = runs.stream().anyMatch(run -> run.drawing != null && run.drawing.isWide());
      return new Look(runs, Math.max(0, content - prefix), content, code, quoteDepth,
          wide ? Math.max(em, availableWidth - content - em / 2) : 0);
    }
  }

  private List<StyleRange> createRanges( Look look, MarkdownTheme theme, int offset ) {
    List<StyleRange> ranges = new ArrayList<>();
    int start = offset;
    for (Run run : look.runs) {
      StyleRange range = new StyleRange();
      if (run.drawing == null) {
        theme.applyTo(range, run.attributes);
      }
      else {
        range.metrics = run.drawing.measure(theme, pictures, look.width);
        range.data = run.drawing;
      }
      range.start = start;
      range.length = run.length;
      start += range.length;
      ranges.add(range);
    }
    return ranges;
  }

  private void formatLine( Look look, MarkdownTheme theme, int line ) {
    if (text.getLineIndent(line) != look.indent) {
      text.setLineIndent(line, 1, look.indent);
    }
    if (text.getLineWrapIndent(line) != look.wrapIndent) {
      text.setLineWrapIndent(line, 1, look.wrapIndent);
    }
    Color background = look.code ? theme.getCodeBackground() : null;
    if (!Objects.equals(text.getLineBackground(line), background)) {
      text.setLineBackground(line, 1, background);
    }
  }

  /**
   * Draws the lines on the left side of quotes.
   */
  void paintQuotes( GC gc, MarkdownTheme theme ) {
    int last = text.getLineIndex(text.getClientArea().height);
    for (int line = text.getLineIndex(0); line <= last && line < looks.size(); line++) {
      Look look = looks.get(line);
      if (look != null && look.quoteDepth > 0) {
        gc.setBackground(theme.getLineColor());
        int top = text.getLinePixel(line);
        int left = text.getLeftMargin() + margin * theme.getEm();
        for (int i = 0; i < look.quoteDepth; i++) {
          gc.fillRectangle(left + i * theme.getEm(), top, Math.max(1, theme.getEm() / 5), text.getLinePixel(line + 1) - top);
        }
      }
    }
  }
}
