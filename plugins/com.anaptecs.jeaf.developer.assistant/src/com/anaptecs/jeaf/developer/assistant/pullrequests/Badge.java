package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;

/**
 * Short text with a gray background or a frame. It is shortened if there is not enough space.
 */
final class Badge extends Canvas {
  // Transparent, so that it fits to light and dark themes
  private static final Color GRAY = new Color(128, 128, 128);

  private static final int BACKGROUND_ALPHA = 38;

  private static final int FRAME_ALPHA = 153;

  private final String text;

  private final boolean frame;

  /**
   * @param frame <code>true</code> for a frame and <code>false</code> for a gray background.
   */
  Badge( Composite parent, String text, boolean frame ) {
    super(parent, SWT.DOUBLE_BUFFERED | SWT.NO_FOCUS);
    this.text = text;
    this.frame = frame;
    setToolTipText(text.replace("&", "&&"));
    addPaintListener(event -> paint(event.gc));
    getAccessible().addAccessibleListener(new AccessibleAdapter() {
      @Override
      public void getName( AccessibleEvent event ) {
        event.result = text;
      }
    });
  }

  String getText( ) {
    return text;
  }

  @Override
  public void setFont( Font font ) {
    super.setFont(font);
    redraw();
  }

  @Override
  public Point computeSize( int widthHint, int heightHint, boolean changed ) {
    GC gc = new GC(this);
    Point size = gc.textExtent(text);
    int width = size.x + 2 * margin(gc);
    gc.dispose();
    int available = getParent().getClientArea().width;
    return new Point(widthHint != SWT.DEFAULT ? widthHint : available > 0 ? Math.min(width, available) : width,
        heightHint != SWT.DEFAULT ? heightHint : size.y + 2);
  }

  private static int margin( GC gc ) {
    return (int) Math.ceil(gc.getFontMetrics().getAverageCharacterWidth() * (2.0 / 3));
  }

  private void paint( GC gc ) {
    Point size = getSize();
    gc.setAntialias(SWT.ON);
    if (frame) {
      gc.setAlpha(FRAME_ALPHA);
      gc.setForeground(GRAY);
      gc.drawRoundRectangle(0, 0, size.x - 1, size.y - 1, size.y, size.y);
    }
    else {
      gc.setAlpha(BACKGROUND_ALPHA);
      gc.setBackground(GRAY);
      gc.fillRoundRectangle(0, 0, size.x, size.y, size.y / 2, size.y / 2);
    }
    gc.setAlpha(255);
    gc.setForeground(getForeground());
    int margin = margin(gc);
    String shown = gc.textExtent(text).x + 2 * margin <= size.x ? text : Dialog.shortenText(text, this);
    gc.drawText(shown, Math.max(0, (size.x - gc.textExtent(shown).x) / 2), 1, SWT.DRAW_TRANSPARENT);
  }
}
