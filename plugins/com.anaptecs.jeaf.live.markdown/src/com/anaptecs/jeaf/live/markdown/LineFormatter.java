package com.anaptecs.jeaf.live.markdown;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.eclipse.swt.SWT;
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
   * @param space Space above the line.
   * @param codeIndent The background of the code starts here, 0 for the complete line.
   * @param width Available width, 0 if the line doesn't depend on it.
   */
  private record Look( List<Run> runs, int space, int indent, int wrapIndent, boolean code, int codeIndent, int quoteDepth,
      int width ) {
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
      int attributes = markdown.attributesAt(offset, mode) | (misspelled.get(offset) ? TextAttributes.MISSPELLED : 0);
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
    int previousEnd = -1;
    for (int line = 0; line < looks.size(); line++) {
      offset = state.source.nextVisible(offset);
      LineReader reader = new LineReader(state, theme, availableWidth, offset, previousEnd);
      offset = reader.end + 1;
      previousEnd = reader.length > 0 ? reader.end : -1;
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

    private final int previousEnd;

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

    /**
     * @param previousEnd End of the line above, -1 if it is empty or doesn't exist.
     */
    private LineReader( State state, MarkdownTheme theme, int availableWidth, int start, int previousEnd ) {
      this.state = state;
      this.theme = theme;
      this.availableWidth = availableWidth;
      first = start;
      this.previousEnd = previousEnd;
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
      boolean code = state.markdown.isCode(line, state.mode);
      if (state.mode == MarkdownMode.SOURCE) {
        return new Look(runs, 0, 0, 0, code, 0, 0, 0);
      }
      int quoteDepth = state.markdown.quoteDepth(line, state.mode);
      int em = theme.getEm();
      int content = margin * em + state.markdown.listDepth(line, state.mode) * em * 3 / 2 + quoteDepth * em;
      boolean wide = runs.stream().anyMatch(run -> run.drawing != null && run.drawing.isWide());
      int space = previousEnd < 0 || length == 0 ? 0
          : (int) (state.markdown.spaceBetween(previousEnd, first, state.mode) * (theme.getAscent() + theme.getDescent()));
      int codeIndent = state.markdown.isHtmlCode(line, state.mode) && content > margin * em ? content - em / 3 : 0;
      return new Look(runs, space, Math.max(0, content - prefix), content, code, codeIndent, quoteDepth,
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
    if (text.getLineVerticalIndent(line) != look.space) {
      text.setLineVerticalIndent(line, look.space);
    }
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
   * Draws the lines on the left side of quotes and removes the background on the left side of indented code.
   */
  void paintLeftSide( GC gc, MarkdownTheme theme ) {
    int last = text.getLineIndex(text.getClientArea().height);
    for (int line = text.getLineIndex(0); line <= last && line < looks.size(); line++) {
      Look look = looks.get(line);
      if (look == null) {
        continue;
      }
      int top = text.getLinePixel(line);
      int bottom = text.getLinePixel(line + 1);
      if (look.codeIndent > 0) {
        gc.setBackground(theme.getBackground());
        gc.fillRectangle(0, top + look.space, text.getLeftMargin() + look.codeIndent, bottom - top - look.space);
        paintBullet(gc, theme, look, line, top + look.space);
      }
      gc.setBackground(theme.getLineColor());
      int left = text.getLeftMargin() + margin * theme.getEm();
      int outerDepth = line == 0 || looks.get(line - 1) == null ? 0 : looks.get(line - 1).quoteDepth;
      for (int i = 0; i < look.quoteDepth; i++) {
        // The space above the first line doesn't belong to the quote
        int start = i < outerDepth ? top : top + look.space;
        gc.fillRectangle(left + i * theme.getEm(), start, Math.max(1, theme.getEm() / 5), bottom - start);
      }
    }
  }

  private void paintBullet( GC gc, MarkdownTheme theme, Look look, int line, int top ) {
    if (look.runs.get(0).drawing instanceof Bullet bullet) {
      gc.setAntialias(SWT.ON);
      bullet.draw(gc, theme, pictures, text.getLeftMargin() + look.indent, top + text.getBaseline(text.getOffsetAtLine(line)),
          bullet.measure(theme, pictures, 0));
    }
  }
}
