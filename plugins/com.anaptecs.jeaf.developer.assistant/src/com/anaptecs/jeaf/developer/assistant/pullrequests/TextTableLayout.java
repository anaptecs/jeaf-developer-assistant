package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Layout;
import org.eclipse.ui.forms.widgets.Twistie;

/**
 * Table with columns that are as wide as their longest text. If there is not enough space, the widest columns with texts that
 * can be wrapped become narrower.
 */
final class TextTableLayout extends Layout {
  private static final double HORIZONTAL_SPACING = 0.8;

  private static final double VERTICAL_SPACING = 0.4;

  private final int columns;

  /**
   * Sizes without wrapped lines.
   */
  private final Map<Control, Point> sizes = new WeakHashMap<>();

  private final Map<Control, Point> wrappedSizes = new WeakHashMap<>();

  TextTableLayout( int columns ) {
    this.columns = columns;
  }

  @Override
  protected boolean flushCache( Control control ) {
    sizes.remove(control);
    wrappedSizes.remove(control);
    return true;
  }

  @Override
  protected Point computeSize( Composite composite, int widthHint, int heightHint, boolean flushCache ) {
    flush(flushCache);
    Control[] cells = composite.getChildren();
    int[] widths = computeWidths(cells, widthHint == SWT.DEFAULT ? Integer.MAX_VALUE : widthHint);
    int width = widthHint == SWT.DEFAULT ? Arrays.stream(widths).sum() + spacing(HORIZONTAL_SPACING) * (columns - 1) : widthHint;
    return new Point(width, arrange(cells, widths, false));
  }

  @Override
  protected void layout( Composite composite, boolean flushCache ) {
    flush(flushCache);
    Control[] cells = composite.getChildren();
    arrange(cells, computeWidths(cells, composite.getClientArea().width), true);
  }

  private void flush( boolean flushCache ) {
    if (flushCache) {
      sizes.clear();
      wrappedSizes.clear();
    }
  }

  private static int spacing( double spacing ) {
    return (int) (spacing * EclipseFonts.getSize());
  }

  private Point getSize( Control control ) {
    return sizes.computeIfAbsent(control, cell -> cell.computeSize(SWT.DEFAULT, SWT.DEFAULT));
  }

  private int[] computeWidths( Control[] cells, int available ) {
    int[] widths = new int[columns];
    boolean[] wrapped = new boolean[columns];
    for (int i = 0; i < cells.length; i++) {
      widths[i % columns] = Math.max(widths[i % columns], getSize(cells[i]).x);
      wrapped[i % columns] |= (cells[i].getStyle() & SWT.WRAP) != 0;
    }
    int excess = Arrays.stream(widths).sum() + spacing(HORIZONTAL_SPACING) * (columns - 1) - available;
    while (excess > 0) {
      int widest = -1;
      int next = 1;
      for (int i = 0; i < columns; i++) {
        if (wrapped[i] && (widest < 0 || widths[i] > widths[widest])) {
          next = widest < 0 ? 1 : widths[widest];
          widest = i;
        }
        else if (wrapped[i]) {
          next = Math.max(next, widths[i]);
        }
      }
      if (widest < 0 || widths[widest] <= 1) {
        break;
      }
      // As wide as the next one, then both are shortened alternately
      int reduction = Math.min(excess, Math.max(1, widths[widest] - next));
      widths[widest] -= reduction;
      excess -= reduction;
    }
    return widths;
  }

  /**
   * @return Required height.
   */
  private int arrange( Control[] cells, int[] widths, boolean move ) {
    int y = 0;
    for (int row = 0; row < cells.length; row += columns) {
      int x = 0;
      int rowHeight = 0;
      Control triangle = null;
      for (int i = row; i < Math.min(row + columns, cells.length); i++) {
        int width = widths[i - row];
        Point size = getSize(cells[i], width);
        if (move) {
          cells[i].setBounds(x, y, size.x, size.y);
        }
        if (cells[i] instanceof Twistie) {
          triangle = cells[i];
        }
        x += width + spacing(HORIZONTAL_SPACING);
        rowHeight = Math.max(rowHeight, size.y);
      }
      // Lower than the texts
      if (move && triangle != null) {
        triangle.setLocation(triangle.getLocation().x, y + (rowHeight - triangle.getSize().y) / 2);
      }
      y += rowHeight + (row + columns < cells.length ? spacing(VERTICAL_SPACING) : 0);
    }
    return y;
  }

  private Point getSize( Control control, int width ) {
    Point size = getSize(control);
    if (size.x <= width) {
      return size;
    }
    Point wrapped = wrappedSizes.get(control);
    if (wrapped == null || wrapped.x != width) {
      wrapped = new Point(width, control.computeSize(width, SWT.DEFAULT, false).y);
      wrappedSizes.put(control, wrapped);
    }
    return wrapped;
  }
}
