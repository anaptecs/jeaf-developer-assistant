package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.RGB;
import org.junit.jupiter.api.Test;

class AuthorPicturesTest {
  @Test
  void pictureIsScaledAndRound( ) {
    ImageData source = new ImageData(64, 64, 24, new PaletteData(0xFF0000, 0xFF00, 0xFF));
    for (int y = 0; y < 64; y++) {
      for (int x = 0; x < 64; x++) {
        source.setPixel(x, y, x < 32 ? 0xFF0000 : 0x0000FF);
      }
    }
    ImageData result = AuthorPictures.round(source, 28);

    assertEquals(28, result.width);
    assertEquals(28, result.height);
    assertEquals(new RGB(255, 0, 0), result.palette.getRGB(result.getPixel(5, 14)));
    assertEquals(new RGB(0, 0, 255), result.palette.getRGB(result.getPixel(22, 14)));
    assertEquals(255, result.getAlpha(14, 14));
    assertEquals(0, result.getAlpha(0, 0));
    assertEquals(0, result.getAlpha(27, 27));
  }
}
