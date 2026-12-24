package com.anaptecs.jeaf.live.markdown;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.GlyphMetrics;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Rectangle;

/**
 * Picture from the web or a file. The alternative text is shown as long as it is not available.
 *
 * @param requestedWidth 0 for the original size.
 */
record Picture( String path, String alternativeText, int requestedWidth ) implements Drawing {
  @Override
  public GlyphMetrics measure( MarkdownTheme theme, Pictures pictures, int width ) {
    Image image = pictures.get(path);
    if (image == null) {
      return new GlyphMetrics(theme.getAscent(), theme.getDescent(),
          Math.min(theme.getWidth(getDescription(), TextAttributes.MARKER), Math.max(theme.getEm(), width)));
    }
    Rectangle bounds = image.getBounds();
    int shown = Math.min(requestedWidth > 0 ? requestedWidth : bounds.width, Math.max(theme.getEm(), width));
    return new GlyphMetrics(Math.max(1, bounds.height * shown / bounds.width), 0, shown);
  }

  @Override
  public void draw( GC gc, MarkdownTheme theme, Pictures pictures, int x, int baseline, GlyphMetrics metrics ) {
    Image image = pictures.get(path);
    if (image == null) {
      new Symbol(getDescription(), TextAttributes.MARKER).draw(gc, theme, pictures, x, baseline, metrics);
      return;
    }
    Rectangle bounds = image.getBounds();
    gc.setInterpolation(SWT.HIGH);
    gc.drawImage(image, 0, 0, bounds.width, bounds.height, x, baseline - metrics.ascent, metrics.width, metrics.ascent);
  }

  @Override
  public String getDescription( ) {
    return alternativeText.isBlank() ? "Picture" : alternativeText.replaceAll("\\s+", " ");
  }

  @Override
  public boolean isWide( ) {
    return true;
  }
}
