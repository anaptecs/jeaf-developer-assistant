package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.eclipse.core.runtime.ILog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageDataProvider;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;

/**
 * Round pictures of users. They are loaded in the background when they are shown for the first time, only once for all views
 * and editors. Without a picture, the first letter of the name is shown.
 */
final class UserPictures {
  private static final int PARALLEL_REQUESTS = 4;

  private static final int THREAD_SECONDS = 10;

  private static final Color PLACEHOLDER = new Color(0x8c, 0x95, 0x9f);

  private static final Color LETTER = new Color(255, 255, 255);

  private static final double LETTER_SIZE = 0.48;

  private record Key(String address, int size) {
  }

  private static UserPictures instance;

  private final Display display = Display.getCurrent();

  private final JsonClient client = new JsonClient();

  private final ThreadPoolExecutor executor = new ThreadPoolExecutor(PARALLEL_REQUESTS, PARALLEL_REQUESTS, THREAD_SECONDS,
      TimeUnit.SECONDS, new LinkedBlockingQueue<>());

  private final Set<String> requested = new HashSet<>();

  private final Map<String, ImageData> pictures = new HashMap<>();

  private final Map<Key, Image> images = new HashMap<>();

  private final Map<Integer, Font> letterFonts = new HashMap<>();

  private final List<Consumer<String>> listeners = new ArrayList<>();

  private UserPictures( ) {
    executor.allowCoreThreadTimeOut(true);
    display.disposeExec(this::dispose);
  }

  /**
   * Must be called in the UI thread.
   */
  static UserPictures get( ) {
    if (instance == null || instance.display.isDisposed()) {
      instance = new UserPictures();
    }
    return instance;
  }

  /**
   * Pictures that could not be loaded are requested again.
   */
  void retryFailed( ) {
    // Requests that are still running are repeated as well
    requested.retainAll(pictures.keySet());
  }

  /**
   * Draws the control again when the picture is available.
   */
  void follow( Control control, String address ) {
    if (!address.isEmpty() && !pictures.containsKey(address)) {
      follow(control, address::equals);
    }
  }

  /**
   * Draws the control again whenever a further picture is available.
   */
  void followAll( Control control ) {
    follow(control, address -> true);
  }

  private void follow( Control control, Predicate<String> filter ) {
    Consumer<String> listener = address -> {
      if (filter.test(address)) {
        control.redraw();
      }
    };
    listeners.add(listener);
    control.addDisposeListener(event -> listeners.remove(listener));
  }

  /**
   * @param size Diameter.
   */
  void paint( GC gc, User user, int x, int y, int size ) {
    gc.setAntialias(SWT.ON);
    Image image = getImage(user.picture(), size);
    if (image != null) {
      gc.drawImage(image, x, y);
      return;
    }
    gc.setBackground(PLACEHOLDER);
    gc.fillOval(x, y, size, size);
    if (!user.name().isEmpty()) {
      gc.setFont(letterFonts.computeIfAbsent(size, this::createLetterFont));
      gc.setForeground(LETTER);
      String letter = user.name().substring(0, 1).toUpperCase();
      Point extent = gc.textExtent(letter);
      gc.drawText(letter, x + (size - extent.x) / 2, y + (size - extent.y) / 2, SWT.DRAW_TRANSPARENT);
    }
  }

  private Font createLetterFont( int size ) {
    FontData font = JFaceResources.getDialogFont().getFontData()[0];
    int height = (int) Math.round(LETTER_SIZE * size * font.getHeight() / EclipseFonts.getSize());
    return new Font(display, font.getName(), Math.max(1, height), SWT.BOLD);
  }

  /**
   * @return Picture or <code>null</code> if it is not available (yet).
   */
  private Image getImage( String address, int size ) {
    if (!address.isEmpty() && requested.add(address)) {
      executor.execute(( ) -> load(address));
    }
    ImageData data = pictures.get(address);
    return data == null ? null : images.computeIfAbsent(new Key(address, size),
        key -> new Image(display, (ImageDataProvider) zoom -> round(data, size * zoom / 100)));
  }

  private void load( String address ) {
    try {
      ImageData data = new ImageData(new ByteArrayInputStream(client.getPicture(URI.create(address))));
      if (!display.isDisposed()) {
        display.asyncExec(( ) -> {
          pictures.put(address, data);
          List.copyOf(listeners).forEach(listener -> listener.accept(address));
        });
      }
    }
    catch (IOException | SWTException | IllegalArgumentException e) {
      ILog.of(UserPictures.class).warn("Unable to load picture " + address, e);
    }
    catch (InterruptedException e) {
      // Eclipse is closed
      Thread.currentThread().interrupt();
    }
  }

  private void dispose( ) {
    executor.shutdownNow();
    images.values().forEach(Image::dispose);
    letterFonts.values().forEach(Font::dispose);
  }

  /**
   * Scales a picture and cuts out a circle with smooth edges.
   */
  static ImageData round( ImageData source, int size ) {
    ImageData target = new ImageData(size, size, 24, new PaletteData(0xFF0000, 0xFF00, 0xFF));
    double radius = size / 2.0;
    for (int y = 0; y < size; y++) {
      for (int x = 0; x < size; x++) {
        double distance = Math.hypot(x + 0.5 - radius, y + 0.5 - radius);
        double coverage = Math.max(0, Math.min(1, radius - distance + 0.5));
        target.setPixel(x, y, target.palette.getPixel(average(source, x, y, size)));
        target.setAlpha(x, y, (int) Math.round(255 * coverage));
      }
    }
    return target;
  }

  /**
   * @return Average color of the part of the picture that belongs to a pixel. Transparent parts are white.
   */
  private static RGB average( ImageData source, int x, int y, int size ) {
    int startX = x * source.width / size;
    int startY = y * source.height / size;
    int endX = Math.max(startX + 1, (x + 1) * source.width / size);
    int endY = Math.max(startY + 1, (y + 1) * source.height / size);
    int red = 0;
    int green = 0;
    int blue = 0;
    for (int sourceY = startY; sourceY < endY; sourceY++) {
      for (int sourceX = startX; sourceX < endX; sourceX++) {
        int pixel = source.getPixel(sourceX, sourceY);
        RGB color = source.palette.getRGB(pixel);
        int alpha = pixel == source.transparentPixel ? 0 : source.getAlpha(sourceX, sourceY);
        red += (color.red * alpha + 255 * (255 - alpha)) / 255;
        green += (color.green * alpha + 255 * (255 - alpha)) / 255;
        blue += (color.blue * alpha + 255 * (255 - alpha)) / 255;
      }
    }
    int count = (endX - startX) * (endY - startY);
    return new RGB(red / count, green / count, blue / count);
  }
}
