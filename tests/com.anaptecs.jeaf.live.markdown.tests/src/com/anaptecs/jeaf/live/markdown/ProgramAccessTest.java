package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.eclipse.swt.graphics.Point;
import org.junit.jupiter.api.Test;

/**
 * Methods that are used by editors.
 */
class ProgramAccessTest {
  @Test
  void reportsAllChanges( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      StringBuilder copy = new StringBuilder("Some **bold** text\n\n- [ ] task");
      text.setMarkdown(copy.toString());
      text.addMarkdownListener(( offset, removedLength, inserted ) -> {
        copy.replace(offset, offset + removedLength, inserted);
        assertEquals(copy.toString(), text.getMarkdown());
      });
      text.setMarkdownSelection(5, 8);
      text.insert("large");
      assertEquals("Some large text\n\n- [ ] task", copy.toString());
      text.undo();
      assertEquals("Some **bold** text\n\n- [ ] task", copy.toString());
      text.redo();
      text.replaceMarkdown(0, 4, "Any\r\n");
      assertEquals("Any\n large text\n\n- [ ] task", copy.toString());
      text.undo();
      assertEquals("Some large text\n\n- [ ] task", copy.toString());
      assertTrue(text.isConsistent());
    });
  }

  @Test
  void selectionIsTheSameInMarkdown( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      String markdown = UI.sample();
      text.setMarkdown(markdown);
      for (int offset = 0; offset + 4 <= markdown.length(); offset += 3) {
        text.setMarkdownSelection(offset, 4);
        assertEquals(new Point(offset, 4), text.getMarkdownSelection());
        assertEquals(markdown.substring(offset, offset + 4), text.getSelectedMarkdown());
      }
      assertTrue(text.isConsistent());
    });
  }

  @Test
  void cursorStaysAtTheSameText( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("First\n\nSecond\n\nThird");
      text.setMarkdownSelection(7, 6);
      text.replaceMarkdown(0, 5, "# Something else");
      assertEquals("Second", text.getSelectedMarkdown());
      text.replaceMarkdown(text.getMarkdown().length(), 0, "\nEnd");
      assertEquals("Second", text.getSelectedMarkdown());
      int start = text.getMarkdownSelection().x;
      text.replaceMarkdown(start - 1, 10, "x");
      assertEquals(new Point(start, 0), text.getMarkdownSelection());
    });
  }

  @Test
  void undoCanBeSwitchedOff( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("Text");
      text.setUndoSupported(false);
      text.insert("Some ");
      text.undo();
      assertEquals("Some Text", text.getMarkdown());
    });
  }

  @Test
  void showsHeadings( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      String markdown = "# Build & `test` it!\n\nText\n\n## Über **uns**\n\nBuild\n---\n\n# Build\n";
      text.setMarkdown(markdown);
      assertTrue(text.showHeading("build--test-it"));
      assertEquals(0, text.getSourceCaret());
      assertTrue(text.showHeading("über-uns"));
      assertEquals(markdown.indexOf("## "), text.getSourceCaret());
      assertTrue(text.showHeading("build"));
      assertEquals(markdown.indexOf("Build\n---"), text.getSourceCaret());
      assertTrue(text.showHeading("build-1"));
      assertEquals(markdown.indexOf("# Build\n"), text.getSourceCaret());
      assertFalse(text.showHeading("other"));
    });
  }

  @Test
  void findsLinkedFiles( ) {
    Path root = Path.of("repository").toAbsolutePath();
    Path folder = root.resolve("docs");
    assertEquals(folder.resolve("my file.md"), LocalLink.resolve("my%20file.md#title", folder, root));
    assertEquals(folder.resolve("my file+100%.md"), LocalLink.resolve("my file+100%.md", folder, root));
    assertEquals(root.resolve("icon.png"), LocalLink.resolve("../icon.png?raw=true", folder, root));
    assertEquals(root.resolve("icon.png"), LocalLink.resolve("/icon.png", folder, root));
    for (String link : new String[] { "", "#title", "../../icon.png", "%2e%2e/../icon.png", "https://test.test/a", "mailto:a@test.test",
        "file:///etc/hosts" }) {
      assertNull(LocalLink.resolve(link, folder, root), link);
    }
    assertNull(LocalLink.resolve("icon.png", null, null));
  }
}
