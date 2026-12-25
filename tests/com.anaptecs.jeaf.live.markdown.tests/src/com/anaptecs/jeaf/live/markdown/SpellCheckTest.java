package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.action.IAction;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.ui.editors.text.EditorsUI;
import org.eclipse.ui.texteditor.spelling.SpellingService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SpellCheckTest {
  /**
   * @return Visible words that are marked.
   */
  private static List<String> getMarked( MarkdownText text ) {
    List<String> words = new ArrayList<>();
    int end = -1;
    for (StyleRange range : text.getStyleRanges()) {
      if (range.underline && range.underlineStyle == SWT.UNDERLINE_SQUIGGLE) {
        String part = text.getTextRange(range.start, range.length);
        if (range.start == end) {
          words.set(words.size() - 1, words.get(words.size() - 1) + part);
        }
        else {
          words.add(part);
        }
        end = range.start + range.length;
      }
    }
    return words;
  }

  private static void waitForMarked( MarkdownText text, String... words ) {
    UI.waitFor("marked words " + Arrays.toString(words), ( ) -> getMarked(text).equals(List.of(words)));
    assertTrue(text.isConsistent());
  }

  private static List<IAction> getActions( MarkdownText text, String word ) {
    Rectangle bounds = text.getTextBounds(text.getText().indexOf(word), text.getText().indexOf(word));
    return text.getSpellingActions(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
  }

  private static IAction getAction( MarkdownText text, String word, String name ) {
    return getActions(text, word).stream().filter(action -> action.getText().equals(name)).findFirst().orElseThrow();
  }

  @Test
  void marksMisspelledWords( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("# A titel\n\nThe **wrod** and *tow* wrods, color but not colour.\n\n"
          + "`codde` [linkk](https://example.org/linkk) @somebdy #12 https://example.org/adress some_naem **Mis**takee\n\n"
          + "```\ncodde\n```\n\nLast wrod");
      waitForMarked(text, "titel", "wrod", "wrods", "colour", "wrod");
      text.setMode(MarkdownMode.SOURCE);
      waitForMarked(text, "titel", "wrod", "wrods", "colour", "wrod");
      text.setMode(MarkdownMode.DISPLAY);
      assertEquals(List.of(), getMarked(text));
      text.setMarkdown("wrod");
      assertEquals(List.of(), getActions(text, "wrod"));
    });
  }

  @Test
  void marksWordsInTables( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("Text\n\n| One | `codde` |\n|---|---|\n| wrod | two |");
      // The table is only drawn as long as the cursor is somewhere else
      text.setMarkdownSelection(10, 0);
      waitForMarked(text, "wrod");
    });
  }

  @Test
  void marksMoveWithText( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("One wrod and wrods here");
      waitForMarked(text, "wrod", "wrods");
      // The text is not checked again in the meantime
      text.replaceMarkdown(0, 0, "New ");
      assertEquals(List.of("wrod", "wrods"), getMarked(text));
      text.setMarkdownSelection(text.getMarkdown().length(), 0);
      text.insert(" x");
      assertEquals(List.of("wrod", "wrods"), getMarked(text));
      text.replaceMarkdown(8, 4, "wword");
      assertEquals(List.of("wrods"), getMarked(text));
      text.undo();
      waitForMarked(text, "wrod", "wrods");
      text.setMarkdown("Correct");
      assertEquals(List.of(), getMarked(text));
    });
  }

  @Test
  void correctsWord( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("The **Wrod** is recieve wrod");
      waitForMarked(text, "Wrod", "recieve", "wrod");
      // The best one is the first one
      assertEquals("word", getActions(text, "wrod").get(0).getText());
      assertEquals(List.of(), getActions(text, "The"));
      List<String> names = getActions(text, "Wrod").stream().map(IAction::getText).toList();
      assertTrue(names.contains("Word"));
      assertEquals("Add to Dictionary", names.get(names.size() - 1));
      IAction correct = getAction(text, "recieve", "receive");
      // The menu is still open while the text changes
      text.replaceMarkdown(0, 3, "Another");
      correct.run();
      assertEquals("Another **Wrod** is receive wrod", text.getMarkdown());
      correct.run();
      assertEquals("Another **Wrod** is receive wrod", text.getMarkdown());
      getAction(text, "Wrod", "Word").run();
      assertEquals("Another **Word** is receive wrod", text.getMarkdown());
      waitForMarked(text, "wrod");
      text.undo();
      assertEquals("Another **Wrod** is receive wrod", text.getMarkdown());
      waitForMarked(text, "Wrod", "wrod");
    });
  }

  @Test
  void addsWordToDictionary( @TempDir Path folder ) throws Exception {
    Path dictionary = Files.createFile(folder.resolve("words.txt"));
    IEclipsePreferences settings = InstanceScope.INSTANCE.getNode("org.eclipse.jdt.ui");
    settings.put(SpellCheck.USER_DICTIONARY, dictionary.toString());
    try {
      UI.run(MarkdownMode.LIVE, text -> {
        text.setMarkdown("Our jeafy wrod");
        waitForMarked(text, "jeafy", "wrod");
        getAction(text, "jeafy", "Add to Dictionary").run();
        waitForMarked(text, "wrod");
        assertEquals("Our jeafy wrod", text.getMarkdown());
        assertFalse(text.canUndo());
      });
      assertEquals("jeafy", Files.readString(dictionary).strip());
    }
    finally {
      settings.remove(SpellCheck.USER_DICTIONARY);
    }
  }

  @Test
  void createsDictionary( ) throws Exception {
    IEclipsePreferences settings = InstanceScope.INSTANCE.getNode("org.eclipse.jdt.ui");
    try {
      UI.run(MarkdownMode.LIVE, text -> {
        text.setMarkdown("Our jeafy and markdowny wrod");
        waitForMarked(text, "jeafy", "markdowny", "wrod");
        getAction(text, "jeafy", "Add to Dictionary").run();
        waitForMarked(text, "markdowny", "wrod");
        getAction(text, "markdowny", "Add to Dictionary").run();
        waitForMarked(text, "wrod");
      });
      Path dictionary = Path.of(settings.get(SpellCheck.USER_DICTIONARY, ""));
      assertEquals(List.of("jeafy", "markdowny"), Files.readAllLines(dictionary).stream().filter(line -> !line.isBlank()).toList());
      Files.delete(dictionary);
    }
    finally {
      settings.remove(SpellCheck.USER_DICTIONARY);
    }
  }

  @Test
  void followsSettings( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("The wrod");
      waitForMarked(text, "wrod");
      try {
        EditorsUI.getPreferenceStore().setValue(SpellingService.PREFERENCE_SPELLING_ENABLED, false);
        // Same as after the settings were closed
        text.notifyListeners(SWT.FocusIn, null);
        waitForMarked(text);
      }
      finally {
        EditorsUI.getPreferenceStore().setToDefault(SpellingService.PREFERENCE_SPELLING_ENABLED);
      }
    });
  }
}
