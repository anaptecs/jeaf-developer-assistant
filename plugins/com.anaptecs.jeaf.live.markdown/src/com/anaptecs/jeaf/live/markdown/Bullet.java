package com.anaptecs.jeaf.live.markdown;

import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.GlyphMetrics;

/**
 * Sign in front of an entry of a list.
 *
 * @param depth Starts with 1.
 */
record Bullet( int depth ) implements Drawing {
  @Override
  public GlyphMetrics measure( MarkdownTheme theme, Pictures pictures, int width ) {
    return new GlyphMetrics(theme.getAscent(), 0, theme.getEm() * 2 / 3);
  }

  @Override
  public void draw( GC gc, MarkdownTheme theme, Pictures pictures, int x, int baseline, GlyphMetrics metrics ) {
    int dot = metrics.ascent / 3;
    int top = baseline - metrics.ascent / 3 - dot / 2;
    if (depth % 2 == 1) {
      gc.setBackground(theme.getForeground());
      gc.fillOval(x, top, dot, dot);
    }
    else {
      gc.setForeground(theme.getForeground());
      gc.drawOval(x, top, dot - 1, dot - 1);
    }
  }

  @Override
  public String getDescription( ) {
    return "\u2022";
  }
}
