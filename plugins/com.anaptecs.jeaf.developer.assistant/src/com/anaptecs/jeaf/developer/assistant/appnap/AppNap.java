package com.anaptecs.jeaf.developer.assistant.appnap;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.ui.preferences.ScopedPreferenceStore;

import com.sun.jna.Pointer;

/**
 * Prevents App Nap of macOS if this is selected in the settings.
 */
final class AppNap {
  static final String PREVENT = "preventAppNap";

  /**
   * <code>null</code> if App Nap is not prevented.
   */
  private static Pointer activity;

  private AppNap( ) {
  }

  static boolean isSupported( ) {
    return Platform.OS.isMac();
  }

  static ScopedPreferenceStore getSettings( ) {
    ScopedPreferenceStore settings =
        new ScopedPreferenceStore(InstanceScope.INSTANCE, "com.anaptecs.jeaf.developer.assistant");
    settings.setDefault(PREVENT, true);
    return settings;
  }

  /**
   * Applies the settings. macOS ends the activity on its own as soon as Eclipse is closed.
   */
  static synchronized void update( ) {
    if (!isSupported()) {
      return;
    }
    boolean prevent = getSettings().getBoolean(PREVENT);
    if (prevent && activity == null) {
      activity = ProcessActivity.begin("Eclipse is running");
    }
    else if (!prevent && activity != null) {
      ProcessActivity.end(activity);
      activity = null;
    }
  }

  static synchronized boolean isPrevented( ) {
    return activity != null;
  }
}
