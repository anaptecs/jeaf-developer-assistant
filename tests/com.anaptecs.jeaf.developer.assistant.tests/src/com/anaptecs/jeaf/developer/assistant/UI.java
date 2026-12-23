package com.anaptecs.jeaf.developer.assistant;

import java.util.stream.Stream;

import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;

/**
 * Runs code in the UI thread. Eclipse only logs errors of <code>syncExec</code> and <code>asyncExec</code>, so failed
 * assertions would not be noticed.
 */
public final class UI {
  public interface Task {
    void run( ) throws Exception;
  }

  private UI( ) {
  }

  public static void run( Task task ) {
    Throwable[] error = new Throwable[1];
    display().syncExec(( ) -> error[0] = execute(task));
    rethrow(error[0]);
  }

  /**
   * @param dialogTask Is executed while the dialog opened by the other task is shown.
   */
  public static void runWithDialog( Task openDialog, Task dialogTask ) {
    run(( ) -> {
      Throwable[] error = { new AssertionError("No dialog was opened") };
      display().asyncExec(( ) -> {
        error[0] = execute(dialogTask);
        if (error[0] != null) {
          // The test would never end
          Stream.of(display().getShells()).filter(shell -> !shell.isDisposed() && shell.getParent() != null)
              .forEach(Shell::close);
        }
      });
      openDialog.run();
      rethrow(error[0]);
    });
  }

  private static Display display( ) {
    return PlatformUI.getWorkbench().getDisplay();
  }

  private static Throwable execute( Task task ) {
    try {
      task.run();
      return null;
    }
    catch (Throwable e) {
      return e;
    }
  }

  private static void rethrow( Throwable error ) {
    if (error instanceof Error e) {
      throw e;
    }
    if (error instanceof RuntimeException e) {
      throw e;
    }
    if (error != null) {
      throw new AssertionError(error);
    }
  }
}
