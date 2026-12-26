package com.anaptecs.jeaf.live.markdown;

/**
 * Format of a single character, several of them are combined in one number.
 */
final class TextAttributes {
  static final int BOLD = 1;

  static final int ITALIC = 1 << 1;

  static final int CODE = 1 << 2;

  static final int LINK = 1 << 3;

  /**
   * Characters that are only part of the Markdown notation.
   */
  static final int MARKER = 1 << 4;

  static final int CODE_BLOCK = 1 << 5;

  /**
   * Source of a table.
   */
  static final int TABLE = 1 << 6;

  static final int STRIKETHROUGH = 1 << 7;

  static final int HEADING_SHIFT = 8;

  /**
   * Level of a heading from 1 to 6.
   */
  static final int HEADING = 7 << HEADING_SHIFT;

  static final int SYNTAX_SHIFT = 12;

  /**
   * Number of the style from the {@link Highlighter}, 0 for none.
   */
  static final int SYNTAX = 0xFF << SYNTAX_SHIFT;

  /**
   * Word that is marked by the spell checker.
   */
  static final int MISSPELLED = 1 << 20;

  private TextAttributes( ) {
  }

  static int headingLevel( int attributes ) {
    return (attributes & HEADING) >> HEADING_SHIFT;
  }

  static int syntaxStyle( int attributes ) {
    return (attributes & SYNTAX) >> SYNTAX_SHIFT;
  }
}
