package com.anaptecs.jeaf.live.markdown;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.commonmark.ext.gfm.tables.TableCell.Alignment;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.GlyphMetrics;
import org.eclipse.swt.graphics.TextLayout;

/**
 * Table with formatted cells.
 */
final class MarkdownTable implements Drawing {
  /**
   * @param start Relative to the start of the table.
   * @param attributes Format of each character.
   * @param offsets Position of each character, relative to the start of the table.
   * @param alignment <code>null</code> for left.
   */
  record Cell( int start, String text, int[] attributes, int[] offsets, Alignment alignment ) {
  }

  private record Size( MarkdownTheme theme, int available, int[] columns, int[] rows ) {
    private int width( ) {
      return Arrays.stream(columns).sum() + 1;
    }

    private int height( ) {
      return Arrays.stream(rows).sum() + 1;
    }
  }

  private final String source;

  private final List<List<Cell>> rows;

  /**
   * Result of the last measurement.
   */
  private Size size;

  MarkdownTable( String source, List<List<Cell>> rows ) {
    this.source = source;
    this.rows = rows;
  }

  private static int horizontalPadding( MarkdownTheme theme ) {
    return theme.getEm() * 3 / 4;
  }

  private static int verticalPadding( MarkdownTheme theme ) {
    return theme.getEm() / 3;
  }

  @Override
  public GlyphMetrics measure( MarkdownTheme theme, Pictures pictures, int width ) {
    int available = Math.max(5 * theme.getEm(), width);
    if (size == null || size.theme != theme || size.available != available) {
      size = createSize(theme, available);
    }
    return new GlyphMetrics(size.height(), 0, size.width());
  }

  private Size createSize( MarkdownTheme theme, int available ) {
    int[] columns = new int[rows.stream().mapToInt(List::size).max().orElse(1)];
    int[] heights = new int[rows.size()];
    for (List<Cell> row : rows) {
      for (int i = 0; i < row.size(); i++) {
        TextLayout layout = createLayout(theme, row.get(i), -1);
        columns[i] = Math.max(columns[i], layout.getBounds().width + 2 * horizontalPadding(theme) + 1);
        layout.dispose();
      }
    }
    shrink(columns, available - 1);
    for (int i = 0; i < heights.length; i++) {
      for (int j = 0; j < rows.get(i).size(); j++) {
        TextLayout layout = createLayout(theme, rows.get(i).get(j), columns[j]);
        heights[i] = Math.max(heights[i], layout.getBounds().height + 2 * verticalPadding(theme));
        layout.dispose();
      }
    }
    return new Size(theme, available, columns, heights);
  }

  /**
   * Only the wide columns become smaller.
   */
  private static void shrink( int[] columns, int available ) {
    int limit = Arrays.stream(columns).max().orElse(0);
    while (Arrays.stream(columns).sum() > available && limit > 1) {
      limit = Math.max(1, limit * 19 / 20);
      for (int i = 0; i < columns.length; i++) {
        columns[i] = Math.min(columns[i], limit);
      }
    }
  }

  private static TextLayout createLayout( MarkdownTheme theme, Cell cell, int columnWidth ) {
    TextLayout layout = theme.createLayout(cell.text, 0);
    for (int i = 0; i < cell.attributes.length;) {
      int end = i;
      while (end < cell.attributes.length && cell.attributes[end] == cell.attributes[i]) {
        end++;
      }
      layout.setStyle(theme.createStyle(cell.attributes[i]), i, end - 1);
      i = end;
    }
    if (columnWidth > 0) {
      layout.setWidth(Math.max(1, columnWidth - 2 * horizontalPadding(theme)));
      layout.setAlignment(cell.alignment == Alignment.CENTER ? SWT.CENTER : cell.alignment == Alignment.RIGHT ? SWT.RIGHT
          : SWT.LEFT);
    }
    return layout;
  }

  @Override
  public void draw( GC gc, MarkdownTheme theme, Pictures pictures, int x, int baseline, GlyphMetrics metrics ) {
    int y = baseline - metrics.ascent;
    int right = x + size.width() - 1;
    int top = y;
    gc.setLineWidth(1);
    for (int i = 0; i < size.rows.length; i++) {
      if (i == 0) {
        gc.setBackground(theme.getCodeBackground());
        gc.fillRectangle(x, top, right - x, size.rows[0]);
      }
      gc.setForeground(theme.getLineColor());
      gc.drawLine(x, top, right, top);
      int left = x;
      for (int j = 0; j < rows.get(i).size(); j++) {
        TextLayout layout = createLayout(theme, rows.get(i).get(j), size.columns[j]);
        gc.setForeground(theme.getForeground());
        layout.draw(gc, left + horizontalPadding(theme), top + verticalPadding(theme));
        layout.dispose();
        left += size.columns[j];
      }
      top += size.rows[i];
    }
    gc.setForeground(theme.getLineColor());
    gc.drawLine(x, top, right, top);
    int left = x;
    gc.drawLine(left, y, left, top);
    for (int column : size.columns) {
      left += column;
      gc.drawLine(left, y, left, top);
    }
  }

  /**
   * @param x Relative to the left side of the table.
   * @param y Relative to the top of the table.
   * @param exact <code>true</code> to find only the character at this position, <code>false</code> for the closest position
   * of the cursor.
   * @return Offset relative to the start of the table, -1 if there is no character.
   */
  int offsetAt( MarkdownTheme theme, int x, int y, boolean exact ) {
    int row = 0;
    int top = 0;
    while (row < size.rows.length - 1 && y >= top + size.rows[row]) {
      top += size.rows[row++];
    }
    List<Cell> cells = rows.get(row);
    int column = 0;
    int left = 0;
    while (column < cells.size() - 1 && x >= left + size.columns[column]) {
      left += size.columns[column++];
    }
    Cell cell = cells.get(column);
    if (cell.offsets.length == 0) {
      return exact ? -1 : cell.start;
    }
    TextLayout layout = createLayout(theme, cell, size.columns[column]);
    int[] trailing = new int[1];
    int textX = x - left - horizontalPadding(theme);
    int textY = y - top - verticalPadding(theme);
    int character = Math.min(layout.getOffset(textX, textY, trailing), cell.offsets.length - 1);
    boolean hit = layout.getBounds(character, character).contains(textX, textY);
    layout.dispose();
    return exact ? hit ? cell.offsets[character] : -1 : cell.offsets[character] + trailing[0];
  }

  @Override
  public String getDescription( ) {
    return rows.stream().map(row -> row.stream().map(Cell::text).collect(Collectors.joining(", "))).collect(
        Collectors.joining("\n"));
  }

  @Override
  public boolean isWide( ) {
    return true;
  }

  @Override
  public boolean equals( Object other ) {
    return other instanceof MarkdownTable table && source.equals(table.source);
  }

  @Override
  public int hashCode( ) {
    return source.hashCode();
  }
}
