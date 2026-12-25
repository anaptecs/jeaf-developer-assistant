package com.anaptecs.jeaf.live.markdown;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.BodySubscribers;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.UnaryOperator;

import org.eclipse.swt.SWTException;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageLoader;
import org.eclipse.swt.widgets.Display;

/**
 * Loads the pictures of a text in the background.
 */
final class Pictures {
  private static final int MAX_BYTES = 20_000_000;

  private static final int TIMEOUT_SECONDS = 30;

  private static final class Entry {
    private Image image;

    /**
     * Reason why the picture is not shown.
     */
    private String problem;
  }

  /**
   * Is only created if a text contains pictures from the web.
   */
  private static final class Web {
    private static final HttpClient CLIENT =
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(Redirect.NORMAL).build();
  }

  private final Display display;

  private final Runnable loaded;

  private final Map<String, Entry> entries = new HashMap<>();

  private UnaryOperator<String> resolver = UnaryOperator.identity();

  private Path folder;

  private Path root;

  private boolean disposed;

  /**
   * @param loaded Is called in the UI thread after a picture was loaded.
   */
  Pictures( Display display, Runnable loaded ) {
    this.display = display;
    this.loaded = loaded;
  }

  void setResolver( UnaryOperator<String> newResolver ) {
    resolver = newResolver;
  }

  /**
   * @param newFolder Pictures with a relative path are loaded from this folder, <code>null</code> to ignore them.
   * @param newRoot Pictures outside of this folder are not loaded.
   */
  void setFolder( Path newFolder, Path newRoot ) {
    folder = newFolder;
    root = newRoot;
    clear();
  }

  /**
   * @return <code>null</code> if this is no link to a file below the root folder.
   */
  Path getFile( String link ) {
    return LocalLink.resolve(link, folder, root);
  }

  private void clear( ) {
    entries.values().stream().filter(entry -> entry.image != null).forEach(entry -> entry.image.dispose());
    entries.clear();
  }

  void dispose( ) {
    disposed = true;
    clear();
  }

  /**
   * @return <code>null</code> if the picture is not available or not loaded yet.
   */
  Image get( String path ) {
    Entry entry = entries.get(path);
    if (entry == null) {
      Entry newEntry = new Entry();
      entries.put(path, newEntry);
      load(resolver.apply(path)).whenComplete(( data, error ) -> finish(path, newEntry, data, error));
      return null;
    }
    return entry.image;
  }

  /**
   * Shows a picture that is already known, without loading it.
   */
  void put( String path, byte[] content ) {
    Entry entry = new Entry();
    Entry oldEntry = entries.put(path, entry);
    if (oldEntry != null && oldEntry.image != null) {
      oldEntry.image.dispose();
    }
    CompletableFuture.supplyAsync(( ) -> decode(content))
        .whenComplete(( data, error ) -> finish(path, entry, data, error));
  }

  /**
   * @return <code>null</code> if there is no problem.
   */
  String getProblem( String path ) {
    return entries.containsKey(path) ? entries.get(path).problem : null;
  }

  private void finish( String path, Entry entry, ImageData data, Throwable error ) {
    if (display.isDisposed()) {
      return;
    }
    display.asyncExec(( ) -> {
      if (disposed || entries.get(path) != entry) {
        return;
      }
      if (error == null) {
        entry.image = new Image(display, data);
        loaded.run();
      }
      else {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        entry.problem = cause instanceof TimeoutException ? "Server does not answer." : cause.getMessage();
      }
    });
  }

  private CompletableFuture<ImageData> load( String path ) {
    try {
      if (path.regionMatches(true, 0, "https://", 0, 8) || path.regionMatches(true, 0, "http://", 0, 7)) {
        return loadFromWeb(URI.create(path));
      }
      Path file = getFile(path);
      if (file == null) {
        throw new IOException("Not supported: " + path);
      }
      return CompletableFuture.supplyAsync(( ) -> read(file));
    }
    catch (IOException | IllegalArgumentException e) {
      return CompletableFuture.failedFuture(e);
    }
  }

  private static ImageData read( Path file ) {
    try {
      if (Files.size(file) > MAX_BYTES) {
        throw new IOException("Picture is too large.");
      }
      return decode(Files.readAllBytes(file));
    }
    catch (IOException e) {
      throw new CompletionException(new IOException("Unable to read " + file, e));
    }
  }

  private static CompletableFuture<ImageData> loadFromWeb( URI uri ) {
    CompletableFuture<HttpResponse<byte[]>> request =
        Web.CLIENT.sendAsync(HttpRequest.newBuilder(uri).build(), info -> new LimitedBody());
    return request.copy().orTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).whenComplete(( response, error ) -> {
      // Without effect if the request is already finished
      request.cancel(true);
    }).thenApply(response -> {
      if (response.statusCode() != 200) {
        throw new CompletionException(new IOException("Server answered with HTTP " + response.statusCode() + "."));
      }
      return decode(response.body());
    });
  }

  private static ImageData decode( byte[] content ) {
    try {
      return new ImageLoader().load(new ByteArrayInputStream(content))[0];
    }
    catch (SWTException e) {
      throw new CompletionException(new IOException("Format of the picture is not supported.", e));
    }
  }

  private static final class LimitedBody implements BodySubscriber<byte[]> {
    private final BodySubscriber<byte[]> body = BodySubscribers.ofByteArray();

    private Flow.Subscription subscription;

    private long size;

    @Override
    public CompletionStage<byte[]> getBody( ) {
      return body.getBody();
    }

    @Override
    public void onSubscribe( Flow.Subscription newSubscription ) {
      subscription = newSubscription;
      body.onSubscribe(newSubscription);
    }

    @Override
    public void onNext( List<ByteBuffer> buffers ) {
      size += buffers.stream().mapToInt(ByteBuffer::remaining).sum();
      if (size > MAX_BYTES) {
        subscription.cancel();
        body.onError(new IOException("Picture is too large."));
      }
      else {
        body.onNext(buffers);
      }
    }

    @Override
    public void onError( Throwable error ) {
      body.onError(error);
    }

    @Override
    public void onComplete( ) {
      body.onComplete();
    }
  }
}
