package com.anaptecs.jeaf.live.markdown;

import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.GlyphMetrics;

/**
 * Is drawn in place of a single character of the text. Drawings are equal if they look the same.
 */
interface Drawing {
  /**
   * @param width Available width.
   */
  GlyphMetrics measure( MarkdownTheme theme, Pictures pictures, int width );

  /**
   * @param metrics Result of the last measurement.
   */
  void draw( GC gc, MarkdownTheme theme, Pictures pictures, int x, int baseline, GlyphMetrics metrics );

  /**
   * @return Text for screen readers.
   */
  String getDescription( );

  /**
   * @return <code>true</code> if the size depends on the available width.
   */
  default boolean isWide( ) {
    return false;
  }
}
