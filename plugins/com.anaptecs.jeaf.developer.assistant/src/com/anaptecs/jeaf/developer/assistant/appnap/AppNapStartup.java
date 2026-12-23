package com.anaptecs.jeaf.developer.assistant.appnap;

import org.eclipse.core.runtime.ILog;
import org.eclipse.ui.IStartup;

/**
 * Applies the App Nap settings when Eclipse is started.
 */
public class AppNapStartup implements IStartup {
  @Override
  public void earlyStartup( ) {
    ILog log = ILog.of(AppNapStartup.class);
    try {
      AppNap.update();
      if (AppNap.isPrevented()) {
        log.info("App Nap is switched off for Eclipse.");
      }
    }
    catch (RuntimeException | LinkageError e) {
      log.error("Unable to switch off App Nap for Eclipse.", e);
    }
  }
}
