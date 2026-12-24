package com.anaptecs.jeaf.live.markdown;

/**
 * Ways to show the same Markdown text.
 */
public enum MarkdownMode {
  /**
   * Formatted text that can't be changed.
   */
  DISPLAY,

  /**
   * Formatted text that can be changed. The Markdown characters are only visible at the position of the cursor.
   */
  LIVE,

  /**
   * Markdown with all characters.
   */
  SOURCE
}
