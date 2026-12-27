package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.UI;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;

class UserPicturesTest {
  private static final RGB GRAY = new RGB(0x8c, 0x95, 0x9f);

  /**
   * Bitmap with 2 x 2 blue pixels, it only consists of ASCII characters.
   */
  private static final String BITMAP;

  static {
    byte[] bitmap = new byte[70];
    bitmap[0] = 'B';
    bitmap[1] = 'M';
    bitmap[2] = 70;
    bitmap[10] = 54;
    bitmap[14] = 40;
    bitmap[18] = 2;
    bitmap[22] = 2;
    bitmap[26] = 1;
    bitmap[28] = 24;
    bitmap[34] = 16;
    for (int pixel : new int[] { 54, 57, 62, 65 }) {
      bitmap[pixel] = 127;
    }
    BITMAP = new String(bitmap, StandardCharsets.US_ASCII);
  }

  @Test
  void loadedOnceForAllControls( ) throws Exception {
    AtomicBoolean available = new AtomicBoolean();
    try (FakeServer server = new FakeServer(request -> available.get() ? Response.ok(BITMAP) : new Response(404, ""))) {
      User user = new User("jane", server.uri() + "/jane.bmp");
      UI.run(( ) -> {
        UserPictures pictures = UserPictures.get();
        Shell shell = new Shell();
        try {
          int[] painted = new int[2];
          for (int i = 0; i < painted.length; i++) {
            int index = i;
            UserPicture picture = new UserPicture(shell, user);
            picture.setBounds(20 * i, 0, 16, 16);
            picture.addListener(SWT.Paint, event -> painted[index]++);
          }
          shell.setSize(200, 200);
          shell.open();
          assertEquals(GRAY, paint(pictures, user));
          waitFor(( ) -> server.requests.size() == 1 && painted[0] > 0 && painted[1] > 0);

          // Not requested again by itself
          assertEquals(GRAY, paint(pictures, user));
          assertEquals(1, server.requests.size());
          available.set(true);
          pictures.retryFailed();
          int before = painted[0];
          paint(pictures, user);
          waitFor(( ) -> !GRAY.equals(paint(pictures, user)));
          assertEquals(new RGB(0, 0, 127), paint(pictures, user));
          waitFor(( ) -> painted[0] > before);
          assertEquals(2, server.requests.size());
        }
        finally {
          shell.dispose();
        }
      });
    }
  }

  private static void waitFor( BooleanSupplier condition ) {
    long end = System.currentTimeMillis() + 10_000;
    while (!condition.getAsBoolean()) {
      assertTrue(System.currentTimeMillis() < end);
      if (!Display.getCurrent().readAndDispatch()) {
        Thread.onSpinWait();
      }
    }
  }

  /**
   * @return Color next to the letter.
   */
  private static RGB paint( UserPictures pictures, User user ) {
    Image image = new Image(Display.getCurrent(), 40, 40);
    GC gc = new GC(image);
    try {
      pictures.paint(gc, user, 0, 0, 40);
      ImageData data = image.getImageData(100);
      return data.palette.getRGB(data.getPixel(20, 4));
    }
    finally {
      gc.dispose();
      image.dispose();
    }
  }

  @Test
  void pictureIsScaledAndRound( ) {
    ImageData source = new ImageData(64, 64, 24, new PaletteData(0xFF0000, 0xFF00, 0xFF));
    for (int y = 0; y < 64; y++) {
      for (int x = 0; x < 64; x++) {
        source.setPixel(x, y, x < 32 ? 0xFF0000 : 0x0000FF);
      }
    }
    ImageData result = UserPictures.round(source, 28);

    assertEquals(28, result.width);
    assertEquals(28, result.height);
    assertEquals(new RGB(255, 0, 0), result.palette.getRGB(result.getPixel(5, 14)));
    assertEquals(new RGB(0, 0, 255), result.palette.getRGB(result.getPixel(22, 14)));
    assertEquals(255, result.getAlpha(14, 14));
    assertEquals(0, result.getAlpha(0, 0));
    assertEquals(0, result.getAlpha(27, 27));
  }
}
