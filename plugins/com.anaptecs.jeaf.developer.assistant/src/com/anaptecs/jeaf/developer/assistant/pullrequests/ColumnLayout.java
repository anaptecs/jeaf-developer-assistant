package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.Map;
import java.util.WeakHashMap;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Layout;

/**
 * Places the visible controls below each other, all of them are as wide as the column. Lengths are multiples of the font
 * size, so that they always fit to the current font.
 */
final class ColumnLayout extends Layout {
  /**
   * Layout data of a control.
   *
   * @param top Space above the control.
   * @param left Indent of the control.
   */
  record Item(double top, double left, double minHeight, double maxHeight) {
    static final Item DEFAULT = new Item(0, 0);

    Item( double top, double left ) {
      this(top, left, 0, Double.MAX_VALUE);
    }

    /**
     * @return Height between the minimum and the maximum.
     */
    int limit( int height ) {
      double em = EclipseFonts.getSize();
      return (int) Math.max(minHeight * em, Math.min(maxHeight * em, height));
    }
  }

  private final double marginWidth;

  private final double marginHeight;

  private final Map<Control, Point> sizes = new WeakHashMap<>();

  ColumnLayout( double marginWidth, double marginHeight ) {
    this.marginWidth = marginWidth;
    this.marginHeight = marginHeight;
  }

  /**
   * Texts are only measured again if they have changed.
   */
  @Override
  protected boolean flushCache( Control control ) {
    sizes.remove(control);
    return true;
  }

  private int getHeight( Control control, int width, boolean flushCache ) {
    Point size = flushCache ? null : sizes.get(control);
    if (size == null || size.x != width) {
      size = new Point(width, control.computeSize(width, SWT.DEFAULT, flushCache).y);
      sizes.put(control, size);
    }
    return size.y;
  }

  private static Item item( Control control ) {
    return control.getLayoutData() instanceof Item item ? item : Item.DEFAULT;
  }

  @Override
  protected Point computeSize( Composite composite, int widthHint, int heightHint, boolean flushCache ) {
    double em = EclipseFonts.getSize();
    int margin = (int) (marginWidth * em);
    int width = widthHint;
    if (widthHint == SWT.DEFAULT) {
      width = 0;
      for (Control control : composite.getChildren()) {
        if (control.getVisible()) {
          width = Math.max(width, control.computeSize(SWT.DEFAULT, SWT.DEFAULT, flushCache).x + (int) (item(control).left * em));
        }
      }
      width += 2 * margin;
    }
    return new Point(width, arrange(composite, width, flushCache, false));
  }

  @Override
  protected void layout( Composite composite, boolean flushCache ) {
    Rectangle area = composite.getClientArea();
    int height = arrange(composite, area.width, flushCache, true);
    // A column that is scrolled has to be as high as its content
    if (composite.getParent() instanceof ScrolledColumn && height != area.height) {
      composite.setSize(area.width, height);
    }
  }

  /**
   * @return Required height.
   */
  private int arrange( Composite composite, int width, boolean flushCache, boolean move ) {
    double em = EclipseFonts.getSize();
    int margin = (int) (marginWidth * em);
    int y = (int) (marginHeight * em);
    for (Control control : composite.getChildren()) {
      if (control.getVisible()) {
        Item item = item(control);
        int x = margin + (int) (item.left * em);
        y += (int) (item.top * em);
        int controlWidth = Math.max(1, width - x - margin);
        int height = item.limit(getHeight(control, controlWidth, flushCache));
        if (move) {
          control.setBounds(x, y, controlWidth, height);
        }
        y += height;
      }
    }
    return y + (int) (marginHeight * em);
  }
}
