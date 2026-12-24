package com.anaptecs.jeaf.live.markdown;

import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.GlyphMetrics;

/**
 * Sign in front of the title of a section that can be collapsed.
 */
record Disclosure( boolean open ) implements Drawing {
  @Override
  public GlyphMetrics measure( MarkdownTheme theme, Pictures pictures, int width ) {
    return new GlyphMetrics(theme.getAscent(), 0, theme.getAscent());
  }

  @Override
  public void draw( GC gc, MarkdownTheme theme, Pictures pictures, int x, int baseline, GlyphMetrics metrics ) {
    int side = metrics.ascent * 2 / 3;
    int height = side * 2 / 3;
    int middle = baseline - metrics.ascent * 2 / 5;
    int left = x + (side - height) / 2;
    int top = middle - height / 2;
    gc.setBackground(theme.getForeground());
    gc.fillPolygon(open ? new int[] { x, top, x + side, top, x + side / 2, top + height }
        : new int[] { left, middle - side / 2, left, middle + side / 2, left + height, middle });
  }

  @Override
  public String getDescription( ) {
    return open ? "expanded" : "collapsed";
  }
}
