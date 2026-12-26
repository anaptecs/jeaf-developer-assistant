package com.anaptecs.jeaf.live.markdown;

import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;

/**
 * Colors source code like the code blocks in a Markdown text. Can also be used outside of the UI thread.
 */
public final class CodeColors {
  private CodeColors( ) {
  }

  /**
   * @param fileName Name that determines the language.
   * @param dark <code>true</code> for colors on a dark background.
   * @return Styles of each line with offsets in the line, empty if the language is unknown or TM4E is not installed.
   */
  public static List<List<StyleRange>> getStyles( String fileName, List<String> lines, boolean dark ) {
    Highlighter highlighter = Highlighter.create(dark);
    return highlighter == null ? List.of()
        : highlighter.highlightFile(fileName, lines).stream()
            .map(tokens -> tokens.stream().map(token -> createStyle(token, highlighter.getStyle(token.style()))).toList()).toList();
  }

  private static StyleRange createStyle( Highlighter.Token token, Highlighter.Style style ) {
    return new StyleRange(token.start(), token.end() - token.start(), style.color(), null,
        ((style.attributes() & TextAttributes.BOLD) != 0 ? SWT.BOLD : SWT.NORMAL)
            | ((style.attributes() & TextAttributes.ITALIC) != 0 ? SWT.ITALIC : SWT.NORMAL));
  }
}
