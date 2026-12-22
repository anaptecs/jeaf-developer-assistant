package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.concurrent.Callable;

import org.eclipse.core.runtime.ILog;

/**
 * Result of a task or the message why it failed.
 *
 * @param error <code>null</code> if the task was successful.
 */
record Loaded<T>(T value, String error) {
  static <T> Loaded<T> of( Callable<T> task ) {
    try {
      return new Loaded<>(task.call(), null);
    }
    catch (Exception e) {
      ILog.of(Loaded.class).error("Unable to load pull request", e);
      return new Loaded<>(null, e.getMessage() != null ? e.getMessage() : e.toString());
    }
  }
}
