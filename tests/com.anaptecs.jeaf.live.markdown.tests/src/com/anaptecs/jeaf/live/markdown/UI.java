package com.anaptecs.jeaf.live.markdown;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;

/**
 * Runs tests in the UI thread. Eclipse only logs errors of <code>syncExec</code>, so failed assertions would not be noticed.
 */
final class UI {
  interface Task {
    void run( MarkdownText text ) throws Exception;
  }

  private static final long TIMEOUT_MILLIS = 20_000;

  private UI( ) {
  }

  /**
   * @param style Additional style of the control.
   */
  static void run( MarkdownMode mode, int style, Task task ) {
    Throwable[] error = new Throwable[1];
    Display display = PlatformUI.getWorkbench().getDisplay();
    display.syncExec(( ) -> {
      Shell shell = new Shell(display, SWT.SHELL_TRIM);
      try {
        shell.setLayout(new FillLayout());
        shell.setSize(900, 800);
        Composite parent = new Composite(shell, SWT.NONE);
        parent.setLayout(new FillLayout());
        MarkdownText text = new MarkdownText(parent, style, mode);
        shell.open();
        task.run(text);
      }
      catch (Throwable e) {
        error[0] = e;
      }
      finally {
        shell.dispose();
      }
    });
    if (error[0] != null) {
      throw new AssertionError(error[0].getMessage(), error[0]);
    }
  }

  static void run( MarkdownMode mode, Task task ) {
    run(mode, SWT.V_SCROLL, task);
  }

  static void processEvents( ) {
    while (Display.getCurrent().readAndDispatch()) {
      // Next event
    }
  }

  static void waitFor( String description, BooleanSupplier condition ) {
    Display display = Display.getCurrent();
    long end = System.currentTimeMillis() + TIMEOUT_MILLIS;
    while (!condition.getAsBoolean()) {
      if (System.currentTimeMillis() > end) {
        throw new AssertionError("Timeout: " + description);
      }
      // Wakes up the display, so that the time is checked
      display.timerExec(50, ( ) -> {
      });
      display.sleep();
      // On Windows and Linux, results of other threads are handled after all other events. The condition may cause new ones.
      while (display.readAndDispatch() && System.currentTimeMillis() < end) {
        // Next event
      }
    }
  }

  static String sample( ) throws IOException {
    try (InputStream input = UI.class.getResourceAsStream("sample.md")) {
      // Git may change the line breaks on Windows
      return new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
  }
}
