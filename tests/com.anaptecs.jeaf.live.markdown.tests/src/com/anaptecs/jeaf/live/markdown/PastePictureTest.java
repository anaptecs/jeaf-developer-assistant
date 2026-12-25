package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.ImageTransfer;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.junit.jupiter.api.Test;

/**
 * The clipboard itself is not used, as this would change the one of the user.
 */
class PastePictureTest {
  private static final String PLACEHOLDER = "[Uploading picture 1...]";

  private static final String PICTURE = "![Screenshot](https://example.org/1)";

  private interface Task {
    void run( MarkdownText text, CompletableFuture<String> address ) throws Exception;
  }

  /**
   * Inserts a picture into the text.
   */
  private static void insert( String markdown, int offset, int length, Task task ) {
    UI.run(MarkdownMode.LIVE, text -> {
      CompletableFuture<String> address = new CompletableFuture<>();
      text.setPictureStore(png -> address);
      text.setMarkdown(markdown);
      text.setMarkdownSelection(offset, length);
      text.insertPicture(PicturesTest.createPicture());
      task.run(text, address);
      assertTrue(text.isConsistent());
    });
  }

  @Test
  void replacesPlaceholder( ) {
    insert("One two", 4, 3, ( text, address ) -> {
      assertEquals("One " + PLACEHOLDER, text.getMarkdown());
      int height = text.computeSize(500, SWT.DEFAULT).y;
      address.complete("https://example.org/1");
      assertEquals("One " + PICTURE, text.getMarkdown());
      assertEquals(text.getMarkdown().length(), text.getSourceCaret());
      // Is not loaded from the server
      UI.waitFor("picture", ( ) -> text.computeSize(500, SWT.DEFAULT).y > height + 100);

      text.undo();
      assertEquals("One two", text.getMarkdown());
      assertFalse(text.canUndo());
      text.redo();
      assertEquals("One " + PICTURE, text.getMarkdown());
    });
    insert("One two", 4, 0, ( text, address ) -> {
      address.complete("https://example.org/1");
      assertEquals("One " + PICTURE + "two", text.getMarkdown());
      assertEquals(("One " + PICTURE).length(), text.getSourceCaret());
    });
  }

  @Test
  void removesPlaceholderAfterError( ) {
    insert("One two", 3, 0, ( text, address ) -> {
      text.replaceMarkdown(0, 0, "New ");
      address.completeExceptionally(new IllegalStateException());
      assertEquals("New One two", text.getMarkdown());
      assertEquals(7, text.getSourceCaret());
      text.undo();
      assertEquals("One two", text.getMarkdown());
      assertFalse(text.canUndo());
    });
  }

  @Test
  void placeholderWasDeleted( ) {
    insert("One", 3, 0, ( text, address ) -> {
      text.replaceMarkdown(3, PLACEHOLDER.length(), "");
      address.complete("https://example.org/1");
      assertEquals("One", text.getMarkdown());
      text.undo();
      assertEquals("One" + PICTURE, text.getMarkdown());
    });
    insert("One", 3, 0, ( text, address ) -> {
      text.undo();
      address.complete("https://example.org/1");
      assertEquals("One", text.getMarkdown());
      text.redo();
      assertEquals("One" + PICTURE, text.getMarkdown());
    });
  }

  @Test
  void textIsChangedDuringUpload( ) {
    for (int seed = 0; seed < 30; seed++) {
      Random random = new Random(seed);
      insert("One two three", 4, 3, ( text, address ) -> {
        List<String> expected = new ArrayList<>(List.of("One two three", text.getMarkdown()));
        for (int i = 0; i < 8; i++) {
          int length = text.getMarkdown().length();
          int offset = random.nextInt(length + 1);
          int removed = Math.min(random.nextInt(3), length - offset);
          int placeholder = text.getMarkdown().indexOf(PLACEHOLDER);
          if (offset + removed <= placeholder || offset >= placeholder + PLACEHOLDER.length()) {
            // Blanks are not merged with the previous change
            text.replaceMarkdown(offset, removed, removed == 0 ? " " : "" + i);
            expected.add(text.getMarkdown());
          }
        }
        int undone = random.nextInt(expected.size());
        for (int i = 0; i < undone; i++) {
          text.undo();
        }
        address.complete("https://example.org/1");
        while (text.canUndo()) {
          text.undo();
        }
        for (String markdown : expected) {
          assertEquals(markdown.replace(PLACEHOLDER, PICTURE), text.getMarkdown());
          text.redo();
        }
      });
    }
  }

  @Test
  void textInClipboardIsPreferred( ) {
    byte[] png = PicturesTest.createPicture();
    ImageData picture = new ImageData(20, 10, 24, new PaletteData(0xFF0000, 0xFF00, 0xFF));
    UI.run(MarkdownMode.LIVE, text -> {
      assertNull(ClipboardPicture.get(transfer -> transfer == TextTransfer.getInstance() ? "Text" : picture));
      assertNull(ClipboardPicture.get(transfer -> null));
      // Original data, as other formats lose the resolution
      assertArrayEquals(png, ClipboardPicture.get(transfer -> transfer == TextTransfer.getInstance() ? ""
          : transfer == ImageTransfer.getInstance() ? picture : png));
      byte[] converted = ClipboardPicture.get(transfer -> transfer == ImageTransfer.getInstance() ? picture : null);
      assertEquals(20, new ImageData(new ByteArrayInputStream(converted)).width);
    });
  }
}
