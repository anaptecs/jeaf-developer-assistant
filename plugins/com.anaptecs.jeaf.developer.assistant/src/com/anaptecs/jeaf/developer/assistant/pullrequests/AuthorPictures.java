package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.eclipse.core.runtime.ILog;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageDataProvider;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.widgets.Display;

/**
 * Round pictures of authors. They are loaded in the background when they are needed for the first time.
 */
final class AuthorPictures {
  static final int SIZE = 28;

  private static final int PARALLEL_REQUESTS = 4;

  private final Display display;

  private final PullRequestLoader loader;

  private final Runnable updateListener;

  private final ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS);

  private final Map<String, Image> pictures = new HashMap<>();

  private final Set<String> requested = new HashSet<>();

  /**
   * @param updateListener Called when a further picture is available.
   */
  AuthorPictures( Display display, PullRequestLoader loader, Runnable updateListener ) {
    this.display = display;
    this.loader = loader;
    this.updateListener = updateListener;
  }

  /**
   * @return Picture or <code>null</code> if it is not available (yet).
   */
  Image get( PullRequest pullRequest ) {
    String address = pullRequest.authorPicture();
    if (!address.isEmpty() && requested.add(address)) {
      executor.execute(( ) -> load(pullRequest));
    }
    return pictures.get(address);
  }

  private void load( PullRequest pullRequest ) {
    try {
      ImageData data = new ImageData(new ByteArrayInputStream(loader.loadPicture(pullRequest)));
      if (!display.isDisposed()) {
        display.asyncExec(( ) -> add(pullRequest.authorPicture(), data));
      }
    }
    catch (IOException | SWTException | IllegalArgumentException e) {
      ILog.of(AuthorPictures.class).warn("Unable to load picture " + pullRequest.authorPicture(), e);
    }
    catch (InterruptedException e) {
      // View was closed
      Thread.currentThread().interrupt();
    }
  }

  private void add( String address, ImageData data ) {
    if (!executor.isShutdown()) {
      pictures.put(address, new Image(display, (ImageDataProvider) zoom -> round(data, SIZE * zoom / 100)));
      updateListener.run();
    }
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

  void dispose( ) {
    executor.shutdownNow();
    pictures.values().forEach(Image::dispose);
    pictures.clear();
  }
}
