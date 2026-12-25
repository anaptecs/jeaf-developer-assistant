package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Uploads pictures that are pasted into a comment.
 */
final class ScreenshotUpload {
  private final MarkdownText field;

  private final PullRequestSession session;

  private final Runnable stateListener;

  private final Consumer<String> problems;

  private int running;

  /**
   * @param stateListener Called after {@link #isRunning()} has changed.
   * @param problems Receives the error message, empty if a new upload is started.
   */
  ScreenshotUpload( MarkdownText field, PullRequestSession session, Runnable stateListener, Consumer<String> problems ) {
    this.field = field;
    this.session = session;
    this.stateListener = stateListener;
    this.problems = problems;
    field.setPictureStore(this::upload);
  }

  /**
   * @return <code>true</code> if the comment is not complete yet.
   */
  boolean isRunning( ) {
    return running > 0;
  }

  private CompletableFuture<String> upload( byte[] png ) {
    CompletableFuture<String> result = new CompletableFuture<>();
    running++;
    stateListener.run();
    problems.accept("");
    session.uploadPicture(png, address -> {
      if (field.isDisposed()) {
        return;
      }
      if (address.error() == null) {
        result.complete(address.value());
      }
      else {
        result.completeExceptionally(new IOException(address.error()));
        problems.accept(address.error());
      }
      running--;
      stateListener.run();
    });
    return result;
  }
}
