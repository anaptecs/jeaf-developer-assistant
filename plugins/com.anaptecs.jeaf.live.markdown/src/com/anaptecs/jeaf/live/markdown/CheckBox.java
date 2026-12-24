package com.anaptecs.jeaf.live.markdown;

import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.GlyphMetrics;

/**
 * Box of a task list.
 */
record CheckBox( boolean checked ) implements Drawing {
  @Override
  public GlyphMetrics measure( MarkdownTheme theme, Pictures pictures, int width ) {
    return new GlyphMetrics(theme.getAscent(), 0, theme.getAscent());
  }

  @Override
  public void draw( GC gc, MarkdownTheme theme, Pictures pictures, int x, int baseline, GlyphMetrics metrics ) {
    int side = metrics.ascent * 4 / 5;
    int arc = side / 3;
    int top = baseline - side;
    if (checked) {
      gc.setBackground(theme.getLinkColor());
      gc.fillRoundRectangle(x, top, side, side, arc, arc);
      gc.setForeground(theme.getBackground());
      gc.setLineWidth(Math.max(1, side / 6));
      gc.drawPolyline(new int[] { x + side / 4, top + side / 2, x + side * 9 / 20, top + side * 7 / 10, x + side * 3 / 4,
          top + side * 3 / 10 });
    }
    else {
      gc.setForeground(theme.getMuted());
      gc.drawRoundRectangle(x, top, side, side, arc, arc);
    }
  }

  @Override
  public String getDescription( ) {
    return checked ? "done" : "to do";
  }
}
