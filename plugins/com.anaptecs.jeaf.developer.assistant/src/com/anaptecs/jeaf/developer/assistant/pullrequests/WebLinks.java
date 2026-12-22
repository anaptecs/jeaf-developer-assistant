package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.dialogs.ErrorDialog;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;

/**
 * Opens links in the browser of the user.
 */
final class WebLinks {
  private WebLinks( ) {
  }

  /**
   * Links may be part of texts written by others. Links to local files or applications are not opened.
   */
  static boolean isSupported( String url ) {
    return url.regionMatches(true, 0, "https://", 0, 8) || url.regionMatches(true, 0, "http://", 0, 7);
  }

  static void open( String url, Shell shell ) {
    try {
      if (!isSupported(url)) {
        throw new IOException("Only links to web pages are supported: " + url);
      }
      PlatformUI.getWorkbench().getBrowserSupport().getExternalBrowser().openURL(URI.create(url).toURL());
    }
    catch (PartInitException | IOException | IllegalArgumentException e) {
      IStatus status = new Status(IStatus.ERROR, PullRequestsView.PLUGIN_ID, e.getMessage(), e);
      ILog.of(WebLinks.class).log(status);
      ErrorDialog.openError(shell, "Pull Requests", "Unable to open the link.", status);
    }
  }
}
