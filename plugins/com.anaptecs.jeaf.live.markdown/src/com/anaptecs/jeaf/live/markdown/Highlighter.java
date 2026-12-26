package com.anaptecs.jeaf.live.markdown;

import java.util.List;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
import org.eclipse.swt.graphics.Color;

/**
 * Colors the code in a text.
 */
interface Highlighter {
  /**
   * @param names Names that are used in Markdown, the first one is written if the language is selected.
   */
  record Language( String label, List<String> names ) {
  }

  /**
   * @param color <code>null</code> for the color of normal text.
   * @param attributes {@link TextAttributes#BOLD} and {@link TextAttributes#ITALIC}.
   */
  record Style( Color color, int attributes ) {
  }

  /**
   * @param style Number of the style, starting with 1.
   */
  record Token( int start, int end, int style ) {
  }

  /**
   * @return <code>null</code> if TM4E is not installed.
   */
  static Highlighter create( boolean dark ) {
    if (Platform.getBundle("org.eclipse.tm4e.ui") == null || Platform.getBundle("org.eclipse.tm4e.registry") == null) {
      return null;
    }
    try {
      return new TextMateHighlighter(dark);
    }
    catch (LinkageError e) {
      ILog.of(Highlighter.class).error("Installed version of TM4E is not supported, code is shown in one color.", e);
      return null;
    }
  }

  /**
   * @return Languages that can be selected.
   */
  List<Language> getLanguages( );

  /**
   * @return <code>null</code> if the language is unknown.
   */
  Language findLanguage( String name );

  Style getStyle( int number );

  /**
   * @return Tokens of each line, empty if the language is unknown.
   */
  List<List<Token>> highlight( String language, List<String> lines );

  /**
   * @return Tokens of each line, empty if the language of the file is unknown.
   */
  List<List<Token>> highlightFile( String fileName, List<String> lines );
}
