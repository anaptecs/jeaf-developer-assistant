package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.graphics.Color;
import org.junit.jupiter.api.Test;

class CodeColorsTest {
  private static final List<String> LINES = List.of("/* Comment", "on two lines */", "int a = 1;", "");

  /**
   * Runs outside of the UI thread.
   */
  @Test
  void colorsOfFiles( ) {
    List<List<StyleRange>> styles = CodeColors.getStyles("Hello.java", LINES, false);
    assertEquals(4, styles.size());
    Color comment = styles.get(0).get(0).foreground;
    assertEquals(comment, styles.get(1).get(0).foreground);
    assertTrue(styles.get(2).stream().noneMatch(style -> comment.equals(style.foreground)));
    assertTrue(styles.get(2).stream().allMatch(style -> style.start >= 0 && style.start + style.length <= 10));
    assertEquals(List.of(), styles.get(3));
    assertNotEquals(comment, CodeColors.getStyles("Hello.java", LINES, true).get(0).get(0).foreground);
  }

  @Test
  void languageOfFile( ) {
    for (String name : List.of("pom.xml", "script.py", "app.ts", "Dockerfile", "build.gradle", "a.b.json", "x.sql")) {
      assertTrue(!CodeColors.getStyles(name, List.of("a"), false).isEmpty(), name);
    }
    for (String name : List.of("notes.unknown", "LICENSE", "a.")) {
      assertEquals(List.of(), CodeColors.getStyles(name, List.of("a"), false), name);
    }
  }
}
