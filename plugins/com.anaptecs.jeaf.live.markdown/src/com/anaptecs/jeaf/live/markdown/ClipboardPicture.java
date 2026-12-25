package com.anaptecs.jeaf.live.markdown;

import java.io.ByteArrayOutputStream;
import java.util.function.Function;

import org.eclipse.swt.SWT;
import org.eclipse.swt.dnd.ByteArrayTransfer;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.ImageTransfer;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.widgets.Display;

/**
 * Picture in the clipboard, for example a screenshot.
 */
final class ClipboardPicture {
  /**
   * {@link ImageTransfer} returns screenshots of high resolution displays in half of their size.
   */
  private static final class PngTransfer extends ByteArrayTransfer {
    private static final String[] NAMES = { "public.png", "PNG", "image/png" };

    private static final PngTransfer INSTANCE = new PngTransfer();

    private final int[] ids = new int[NAMES.length];

    private PngTransfer( ) {
      for (int i = 0; i < NAMES.length; i++) {
        ids[i] = registerType(NAMES[i]);
      }
    }

    @Override
    protected int[] getTypeIds( ) {
      return ids;
    }

    @Override
    protected String[] getTypeNames( ) {
      return NAMES;
    }
  }

  private ClipboardPicture( ) {
  }

  /**
   * @return Picture as PNG, <code>null</code> if there is none or if the clipboard also contains text.
   */
  static byte[] get( Display display ) {
    Clipboard clipboard = new Clipboard(display);
    try {
      return get(clipboard::getContents);
    }
    finally {
      clipboard.dispose();
    }
  }

  static byte[] get( Function<Transfer, Object> clipboard ) {
    if (clipboard.apply(TextTransfer.getInstance()) instanceof String text && !text.isEmpty()) {
      return null;
    }
    if (clipboard.apply(PngTransfer.INSTANCE) instanceof byte[] png) {
      return png;
    }
    return clipboard.apply(ImageTransfer.getInstance()) instanceof ImageData picture ? toPng(picture) : null;
  }

  private static byte[] toPng( ImageData picture ) {
    ImageLoader loader = new ImageLoader();
    loader.data = new ImageData[] { picture };
    ByteArrayOutputStream png = new ByteArrayOutputStream();
    loader.save(png, SWT.IMAGE_PNG);
    return png.toByteArray();
  }
}
