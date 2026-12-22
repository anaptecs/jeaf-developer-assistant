package com.anaptecs.jeaf.developer.assistant.appnap;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;
import org.eclipse.ui.IStartup;

/**
 * Switches off App Nap when Eclipse is started on macOS. macOS ends the activity on its own as soon as Eclipse is closed.
 */
public class AppNapStartup implements IStartup {
  @Override
  public void earlyStartup( ) {
    if (!Platform.OS_MACOSX.equals(Platform.getOS())) {
      return;
    }
    ILog log = ILog.of(AppNapStartup.class);
    try {
      ProcessActivity.begin("Eclipse is running");
      log.info("App Nap is switched off for Eclipse.");
    }
    catch (RuntimeException | LinkageError e) {
      log.error("Unable to switch off App Nap for Eclipse.", e);
    }
  }
}
