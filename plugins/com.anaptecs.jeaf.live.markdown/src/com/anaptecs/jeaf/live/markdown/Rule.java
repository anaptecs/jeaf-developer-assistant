package com.anaptecs.jeaf.live.markdown;

import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.GlyphMetrics;

/**
 * Horizontal line between two parts of the text.
 */
record Rule( ) implements Drawing {
  @Override
  public GlyphMetrics measure( MarkdownTheme theme, Pictures pictures, int width ) {
    return new GlyphMetrics(theme.getAscent(), 0, Math.max(theme.getEm(), width));
  }

  @Override
  public void draw( GC gc, MarkdownTheme theme, Pictures pictures, int x, int baseline, GlyphMetrics metrics ) {
    int y = baseline - metrics.ascent / 3;
    gc.setForeground(theme.getLineColor());
    gc.setLineWidth(Math.max(1, metrics.ascent / 8));
    gc.drawLine(x, y, x + metrics.width, y);
  }

  @Override
  public String getDescription( ) {
    return "Horizontal line";
  }

  @Override
  public boolean isWide( ) {
    return true;
  }
}
