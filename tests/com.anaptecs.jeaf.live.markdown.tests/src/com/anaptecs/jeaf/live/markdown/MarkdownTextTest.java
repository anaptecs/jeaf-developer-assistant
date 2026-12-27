package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.Random;

import org.eclipse.e4.ui.css.swt.theme.ITheme;
import org.eclipse.e4.ui.css.swt.theme.IThemeEngine;
import org.eclipse.jface.resource.FontRegistry;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ST;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.IME;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

class MarkdownTextTest {
  private static final String CHARACTERS = "ab *_`#>-|[]()!\\~<&;\n\n1.";

  private static final int[] CURSOR_ACTIONS = { ST.LINE_DOWN, ST.LINE_UP, ST.COLUMN_NEXT, ST.COLUMN_PREVIOUS, ST.WORD_NEXT,
      ST.SELECT_LINE_DOWN, ST.SELECT_COLUMN_NEXT, ST.SELECT_LINE_UP };

  private static final String TABLE = "| Name | Link |\n| --- | --- |\n| Text | [page](https://example.com/page) |\n";

  @Test
  void keepsTextAndDisplayTogether( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      String sample = UI.sample();
      for (int seed = 0; seed < 12; seed++) {
        Random random = new Random(seed);
        text.setMarkdown(sample);
        List<String> steps = new ArrayList<>(List.of("seed " + seed));
        for (int i = 0; i < 40; i++) {
          String expected = change(text, random, steps);
          assertEquals(expected, text.getMarkdown(), steps::toString);
          assertTrue(text.isConsistent(), steps::toString);
        }
        String result = text.getMarkdown();
        for (int i = 0; i < 100; i++) {
          text.undo();
        }
        assertTrue(text.isConsistent(), steps::toString);
        assertEquals(sample, text.getMarkdown(), steps::toString);
        for (int i = 0; i < 100; i++) {
          text.redo();
        }
        assertEquals(result, text.getMarkdown(), steps::toString);
      }
    });
  }

  /**
   * @return Expected text.
   */
  private static String change( MarkdownText text, Random random, List<String> steps ) {
    String before = text.getMarkdown();
    int offset = random.nextInt(before.length() + 1);
    int kind = random.nextInt(6);
    String character = "" + CHARACTERS.charAt(random.nextInt(CHARACTERS.length()));
    steps.add(kind + "@" + offset + character.replace("\n", "\\n"));
    if (kind == 0) {
      text.setMode(MarkdownMode.values()[random.nextInt(3)]);
      text.setMode(MarkdownMode.LIVE);
      return before;
    }
    text.setSourceCaret(offset);
    assertEquals(offset, text.getSourceCaret(), steps::toString);
    if (kind == 1) {
      text.invokeAction(CURSOR_ACTIONS[random.nextInt(CURSOR_ACTIONS.length)]);
      return before;
    }
    if (kind == 2) {
      text.invokeAction(ST.DELETE_PREVIOUS);
      // A check box is removed as a whole
      boolean box = before.substring(0, offset).matches("(?s)(.*\\n)?[ >]*([-*+]|\\d+[.)]) +\\[[ xX]]")
          && before.length() - text.getMarkdown().length() == 3;
      return offset == 0 ? before : before.substring(0, offset - (box ? 3 : 1)) + before.substring(offset);
    }
    if (kind == 3) {
      int end = Math.min(before.length(), offset + random.nextInt(200));
      text.setSourceSelection(offset, end);
      assertEquals(before.substring(offset, end), text.getSelectedMarkdown(), steps::toString);
      Point selection = text.getSelection();
      text.replaceTextRange(selection.x, selection.y - selection.x, character);
      return before.substring(0, offset) + character + before.substring(end);
    }
    text.insert(character);
    return before.substring(0, offset) + character + before.substring(offset);
  }

  @Test
  void reachesWholeTextWithTheKeys( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      String sample = UI.sample();
      text.setMarkdown(sample);
      for (int action : new int[] { ST.LINE_DOWN, ST.LINE_UP, ST.COLUMN_NEXT, ST.COLUMN_PREVIOUS }) {
        boolean forward = action == ST.LINE_DOWN || action == ST.COLUMN_NEXT;
        text.setSourceCaret(forward ? 0 : sample.length());
        int last = -1;
        while (text.getSourceCaret() != last) {
          last = text.getSourceCaret();
          text.invokeAction(action);
          int next = text.getSourceCaret();
          assertTrue(forward ? next >= last : next <= last, "Wrong direction at " + last);
        }
        assertTrue(forward ? last == sample.length() : last < (action == ST.LINE_UP ? sample.indexOf('\n') + 1 : 1),
            "Stopped at " + last);
      }
      assertEquals(sample, text.getMarkdown());
    });
  }

  @Test
  void continuesLists( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      type(text, "", "- [ ] ab\rc\r\rd", "- [ ] ab\n- [ ] c\n\nd", "to do ab|to do c||d");
      type(text, "Text\n", "- [ ] a", "Text\n- [ ] a", "Text|to do a");
      type(text, "Text\n", "- [\u00A0] a", "Text\n- [ ] a", "Text|to do a");
      type(text, "- [x] a", "\rb", "- [x] a\n- [ ] b", "done a|to do b");
      type(text, "- a\n  - b", "\rc", "- a\n  - b\n  - c", "• a|• b|• c");
      type(text, "1. a", "\rb\r\rc", "1. a\n2. b\n\nc", "1. a|2. b||c");
      type(text, "```\n- a", "\rb", "```\n- a\nb", "```|- a|b");
    });
  }

  @Test
  void usesSameLineBreaksOnAllPlatforms( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("a\r\nb\rc");
      assertEquals("a\nb\nc", text.getMarkdown());
      text.setSourceCaret(1);
      Point selection = text.getSelection();
      text.replaceTextRange(selection.x, 0, "\r\nx\r\ny");
      assertEquals("a\nx\ny\nb\nc", text.getMarkdown());
      assertTrue(text.isConsistent());
    });
  }

  @Test
  void showsFormatWhileTyping( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      type(text, "", "- [ ]", "- [ ]", "to do");
      type(text, "- [ ] ", "\b", "- [ ]", "to do");
      type(text, "- [ ]", "\b", "- ", "• ");
      type(text, "", "**ab** c", "**ab** c", "ab c");
      type(text, "", "~~ab~~ c", "~~ab~~ c", "ab c");
    });
  }

  private static void type( MarkdownText text, String start, String keys, String markdown, String visible ) {
    text.setMarkdown(start);
    text.setSourceCaret(start.length());
    for (char character : keys.toCharArray()) {
      Event event = new Event();
      event.character = character;
      event.keyCode = character;
      event.doit = true;
      text.notifyListeners(SWT.KeyDown, event);
      assertTrue(text.isConsistent());
    }
    assertEquals(markdown, text.getMarkdown());
    assertEquals(visible, text.describe(0, text.getCharCount()).replace('\n', '|'));
    assertEquals(markdown.length(), text.getSourceCaret());
    for (int i = 0; i < 30; i++) {
      text.undo();
    }
    assertEquals(start, text.getMarkdown());
  }

  @Test
  void changesTaskWithClick( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("Text\n\n- [ ] Task");
      Point box = text.getLocationAtOffset(text.toView(8));
      int width = text.getTextBounds(text.toView(8), text.toView(8)).width;
      for (int x : new int[] { 1, width - 2 }) {
        assertTrue(text.click(box.x + x, box.y + text.getLineHeight() / 2, 0));
        assertEquals("Text\n\n- [x] Task", text.getMarkdown());
        text.undo();
        assertEquals("Text\n\n- [ ] Task", text.getMarkdown());
      }
    });
  }

  @Test
  void findsCellWithClick( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("Text\n\n" + TABLE);
      Point point = findInTable(text, "https://example.com/page");
      assertTrue(text.click(point.x, point.y, 0));
      int cell = text.getMarkdown().indexOf("page]");
      assertTrue(text.getSourceCaret() >= cell && text.getSourceCaret() <= cell + 4, "Cursor " + text.getSourceCaret());
      assertTrue(text.getText().contains("| --- |"), "Source of the table is not visible");
    });
  }

  /**
   * Same as typing the key of an accent that waits for the next key.
   */
  private static void compose( MarkdownText text, String accent ) throws ReflectiveOperationException {
    Event event = new Event();
    event.detail = SWT.COMPOSITION_CHANGED;
    event.start = text.getCaretOffset();
    event.end = event.start;
    event.text = accent;
    setField(text.getIME(), "startOffset", event.start);
    setField(text.getIME(), "text", accent);
    setField(text.getIME(), "caretOffset", accent.length());
    text.getIME().notifyListeners(SWT.ImeComposition, event);
  }

  private static void setField( IME ime, String name, Object value ) throws ReflectiveOperationException {
    Field field = IME.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(ime, value);
  }

  private static void clickAt( MarkdownText text, int offset ) {
    Rectangle bounds = text.getTextBounds(offset, offset);
    for (int type : new int[] { SWT.MouseDown, SWT.MouseUp }) {
      Event event = new Event();
      event.button = 1;
      event.count = 1;
      event.x = bounds.x + 1;
      event.y = bounds.y + bounds.height / 2;
      text.notifyListeners(type, event);
    }
  }

  @Test
  @EnabledOnOs(OS.MAC)
  void clickEndsUnfinishedAccent( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      String start = "Title\n\n| a |\n|---|\n| `b";
      text.setMarkdown(start + " |\n\nEnd");
      text.setSourceCaret(start.length());
      compose(text, "`");
      assertEquals(start + "` |\n\nEnd", text.getMarkdown());
      assertTrue(text.getText().contains("---"));
      clickAt(text, 0);
      assertEquals(-1, text.getIME().getCompositionOffset());
      assertFalse(text.getText().contains("---"));
      text.insert("x");
      assertEquals("x" + start + "` |\n\nEnd", text.getMarkdown());
      assertTrue(text.isConsistent());
    });
  }

  @Test
  @EnabledOnOs(OS.MAC)
  void otherActionsEndUnfinishedAccent( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("Some **bold** text");
      text.setSourceCaret(4);
      compose(text, "`");
      text.toggleSource();
      assertEquals("Some` **bold** text", text.getText());
      compose(text, "`");
      text.undo();
      // Both accents were typed together
      assertEquals("Some **bold** text", text.getMarkdown());
      compose(text, "`");
      text.setMarkdownSelection(0, 4);
      assertEquals("Some", text.getSelectedMarkdown());
      text.setSourceCaret(4);
      compose(text, "`");
      text.notifyListeners(SWT.FocusOut, new Event());
      assertEquals(-1, text.getIME().getCompositionOffset());
      assertTrue(text.isConsistent());
    });
  }

  private static Point findInTable( MarkdownText text, String link ) {
    Point table = text.getLocationAtOffset(text.toView(text.getMarkdown().indexOf("| Name")));
    for (int y = 0; y < 200; y += 3) {
      for (int x = 0; x < 400; x += 3) {
        if (link.equals(text.linkAt(table.x + x, table.y + y))) {
          return new Point(table.x + x, table.y + y);
        }
      }
    }
    throw new AssertionError("Link not found");

  }

  @Test
  void opensLinks( ) {
    UI.run(MarkdownMode.DISPLAY, text -> {
      List<String> opened = new ArrayList<>();
      text.setLinkHandler(opened::add);
      text.setMarkdown("[link](https://example.com/link)\n\n" + TABLE);
      Point link = text.getLocationAtOffset(1);
      assertTrue(text.click(link.x + 1, link.y + 5, 0));
      Point inTable = findInTable(text, "https://example.com/page");
      assertTrue(text.click(inTable.x, inTable.y, 0));
      assertEquals(List.of("https://example.com/link", "https://example.com/page"), opened);
      text.setMode(MarkdownMode.LIVE);
      text.setSourceCaret(text.getMarkdown().length());
      assertFalse(text.click(link.x + 1, link.y + 5, 0));
      assertTrue(text.click(link.x + 1, link.y + 5, SWT.MOD1));
      assertEquals(3, opened.size());
    });
  }

  @Test
  void opensSections( ) {
    UI.run(MarkdownMode.DISPLAY, SWT.NONE, text -> {
      text.setMarkdown("Text\n\n<details>\n<summary>Title</summary>\n\nContent\n\n</details>");
      assertEquals("Text||collapsedTitle", describe(text));
      int height = text.computeSize(500, SWT.DEFAULT).y;
      Point title = text.getLocationAtOffset(8);
      assertTrue(text.click(title.x, title.y + 5, 0));
      assertEquals("Text||expandedTitle||Content", describe(text));
      assertTrue(text.computeSize(500, SWT.DEFAULT).y > height);
      assertTrue(text.click(title.x, title.y + 5, 0));
      assertEquals("Text||collapsedTitle", describe(text));
    });
  }

  @Test
  void separatesBlocksOfTags( ) {
    UI.run(MarkdownMode.DISPLAY, SWT.NONE, text -> {
      text.setMarkdown("<p>a</p>\n<blockquote>\n<p>b</p>\n<ul>\n<li>\n<pre><code>c\n</code></pre>\n</li>\n<li>d</li>\n</ul>\n</blockquote>\n\ne");
      assertEquals("a|b|•c|•d||e", describe(text));
      int[] spaces = IntStream.range(0, text.getLineCount()).map(text::getLineVerticalIndent).toArray();
      assertEquals(0, spaces[0]);
      assertTrue(spaces[1] > 0);
      assertEquals(spaces[1], spaces[2]);
      // Entries of a list belong together
      assertTrue(spaces[3] > 0 && spaces[3] < spaces[1]);
      // The empty line is enough
      assertEquals(0, spaces[4]);
      assertEquals(0, spaces[5]);
      assertTrue(text.getLocationAtOffset(2).x > text.getLocationAtOffset(0).x);
      assertEquals(text.getLineBackground(0), text.getLineBackground(1));
      assertNotNull(text.getLineBackground(2));
      assertNull(text.getLineBackground(3));

      text.setMode(MarkdownMode.LIVE);
      assertTrue(IntStream.range(0, text.getLineCount()).allMatch(line -> text.getLineVerticalIndent(line) == 0));
    });
  }

  private static String describe( MarkdownText text ) {
    return text.describe(0, text.getCharCount()).replace('\n', '|');
  }

  @Test
  void copiesMarkdown( ) {
    UI.run(MarkdownMode.DISPLAY, text -> {
      text.setMarkdown("a **b** c\n\n" + TABLE);
      text.setSelection(0, 5);
      assertEquals("a **b** c", text.getSelectedMarkdown());
      text.selectAll();
      assertEquals("a **b** c\n\n" + TABLE, text.getSelectedMarkdown());
    });
  }

  @Test
  void displayCanNotBeChanged( ) {
    UI.run(MarkdownMode.DISPLAY, text -> {
      text.setMarkdown("a **b**\r\nc");
      assertEquals("a **b**\nc", text.getMarkdown());
      assertFalse(text.getEditable());
      assertNull(text.getCaret());
      text.setMode(MarkdownMode.LIVE);
      assertTrue(text.getEditable());
      text.insert("x");
      text.setMode(MarkdownMode.DISPLAY);
      text.undo();
      assertEquals("xa **b**\nc", text.getMarkdown());
    });
  }

  @Test
  void heightDependsOnWidth( ) {
    UI.run(MarkdownMode.DISPLAY, SWT.NONE, text -> {
      text.setMarkdown("| A | B |\n| - | - |\n| " + "long text ".repeat(20) + "| " + "more text ".repeat(20) + "|");
      Point size = text.getSize();
      int wide = text.computeSize(1200, SWT.DEFAULT).y;
      int narrow = text.computeSize(300, SWT.DEFAULT).y;
      assertTrue(narrow > wide * 3 / 2, wide + " and " + narrow);
      assertEquals(wide, text.computeSize(1200, SWT.DEFAULT).y);
      assertEquals(size, text.getSize());
    });
  }

  @Test
  void followsFontSettings( ) {
    UI.run(MarkdownMode.DISPLAY, text -> {
      text.setMarkdown("Text `code`");
      FontRegistry registry = JFaceResources.getFontRegistry();
      FontData[] dialogFont = registry.getFontData(JFaceResources.DIALOG_FONT);
      FontData[] textFont = registry.getFontData(JFaceResources.TEXT_FONT);
      try {
        registry.put(JFaceResources.DIALOG_FONT, new FontData[] { new FontData(dialogFont[0].getName(), 23, SWT.NORMAL) });
        registry.put(JFaceResources.TEXT_FONT, new FontData[] { new FontData(textFont[0].getName(), 19, SWT.NORMAL) });
        assertEquals(23, text.getFont().getFontData()[0].getHeight());
        assertEquals(23, text.getStyleRangeAtOffset(0).font.getFontData()[0].getHeight());
        assertEquals(19, text.getStyleRangeAtOffset(6).font.getFontData()[0].getHeight());
      }
      finally {
        registry.put(JFaceResources.DIALOG_FONT, dialogFont);
        registry.put(JFaceResources.TEXT_FONT, textFont);
      }
      assertEquals(dialogFont[0].getHeight(), text.getFont().getFontData()[0].getHeight());
    });
  }

  @Test
  void followsColors( ) {
    UI.run(MarkdownMode.DISPLAY, text -> {
      text.setMarkdown("Text `code`");
      Color before = text.getStyleRangeAtOffset(6).background;
      text.setBackground(new Color(20, 40, 60));
      text.setForeground(new Color(220, 220, 220));
      UI.waitFor("new colors", ( ) -> {
        text.redraw();
        text.update();
        return !text.getStyleRangeAtOffset(6).background.equals(before);
      });
      Color background = text.getStyleRangeAtOffset(6).background;
      assertTrue(background.getRed() > 20 && background.getRed() < 60, background.toString());
    });
  }

  @Test
  void followsDarkTheme( ) {
    UI.run(MarkdownMode.DISPLAY, text -> {
      text.setMarkdown("Text `code`");
      IThemeEngine themes = PlatformUI.getWorkbench().getService(IThemeEngine.class);
      ITheme before = themes.getActiveTheme();
      try {
        themes.setTheme("org.eclipse.e4.ui.css.theme.e4_dark", false);
        UI.waitFor("dark background", ( ) -> {
          text.redraw();
          text.update();
          Color background = text.getStyleRangeAtOffset(6).background;
          return background.getRed() < 100 && text.getForeground().getRed() > 150;
        });
      }
      finally {
        themes.setTheme(before, false);
      }
    });
  }

  @Test
  void highlightsCode( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("Text\n\n```java\npublic int a; // Comment\n```\n");
      Color keyword = text.getStyleRangeAtOffset(text.getText().indexOf("public")).foreground;
      Color comment = text.getStyleRangeAtOffset(text.getText().indexOf("Comment")).foreground;
      assertNotEquals(keyword, comment);
      text.setMarkdown("```unknown\npublic int a;\n```\n\nText");
      assertNull(text.getStyleRangeAtOffset(text.getText().indexOf("public")).foreground);
    });
  }

  @Test
  void selectsLanguage( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("Text\n\n```java\nint a;\n```\n");
      text.setSourceCaret(text.getMarkdown().indexOf("int"));
      var combo = text.getLanguageField().getCombo();
      assertTrue(combo.getVisible());
      assertEquals("Java", combo.getText());
      combo.select(combo.indexOf("Python"));
      combo.notifyListeners(SWT.Selection, new Event());
      assertEquals("Text\n\n```python\nint a;\n```\n", text.getMarkdown());
      combo.select(0);
      combo.notifyListeners(SWT.Selection, new Event());
      assertEquals("Text\n\n```\nint a;\n```\n", text.getMarkdown());
      text.setSourceCaret(0);
      assertFalse(combo.getVisible());
    });
  }
}
