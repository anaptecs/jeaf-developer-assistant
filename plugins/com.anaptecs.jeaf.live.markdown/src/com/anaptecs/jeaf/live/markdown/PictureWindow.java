package com.anaptecs.jeaf.live.markdown;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;

/**
 * Shows a picture almost as large as the window of Eclipse. It is closed with Esc or a click.
 */
final class PictureWindow {
  private static final int BORDER = 1;

  /**
   * Icons and other small pictures would become blurred.
   */
  private static final int MAX_SCALE = 3;

  private static final double WINDOW_SHARE = 0.9;

  private PictureWindow( ) {
  }

  static void open( Control control, Image picture, String title ) {
    Shell shell = new Shell(control.getShell(), SWT.NO_TRIM | SWT.DOUBLE_BUFFERED);
    shell.setText(title);
    // The text may be changed or closed in the meantime
    Image image = new Image(shell.getDisplay(), picture, SWT.IMAGE_COPY);
    shell.addDisposeListener(event -> image.dispose());
    shell.setBounds(place(image.getBounds(), getMainWindow(control).getBounds(),
        control.getMonitor().getClientArea()));
    shell.setBackground(shell.getDisplay().getSystemColor(SWT.COLOR_LIST_BACKGROUND));
    shell.addListener(SWT.Paint, event -> {
      Rectangle source = image.getBounds();
      Point size = shell.getSize();
      event.gc.setInterpolation(SWT.HIGH);
      event.gc.drawImage(image, 0, 0, source.width, source.height, BORDER, BORDER, size.x - 2 * BORDER, size.y - 2 * BORDER);
      event.gc.setForeground(shell.getDisplay().getSystemColor(SWT.COLOR_WIDGET_NORMAL_SHADOW));
      event.gc.drawRectangle(0, 0, size.x - 1, size.y - 1);
    });
    shell.addListener(SWT.MouseDown, event -> {
      // Second click of a double-click on the picture in the text
      if (event.count <= 1) {
        shell.close();
      }
    });
    shell.addListener(SWT.KeyDown, event -> {
      if (event.character == SWT.ESC) {
        shell.close();
      }
    });
    shell.addListener(SWT.Deactivate, event -> shell.getDisplay().asyncExec(shell::dispose));
    shell.open();
  }

  /**
   * @return Window of Eclipse, also if the control is part of a dialog.
   */
  private static Shell getMainWindow( Control control ) {
    Shell shell = control.getShell();
    while (shell.getParent() instanceof Shell parent) {
      shell = parent;
    }
    return shell;
  }

  /**
   * @return Bounds in the center of the window, but completely on the screen.
   */
  static Rectangle place( Rectangle picture, Rectangle window, Rectangle screen ) {
    double scale = Math.min(MAX_SCALE, WINDOW_SHARE * Math.min((double) Math.min(window.width, screen.width) / picture.width,
        (double) Math.min(window.height, screen.height) / picture.height));
    int width = Math.max(1, (int) (picture.width * scale)) + 2 * BORDER;
    int height = Math.max(1, (int) (picture.height * scale)) + 2 * BORDER;
    int x = window.x + (window.width - width) / 2;
    int y = window.y + (window.height - height) / 2;
    return new Rectangle(Math.max(screen.x, Math.min(x, screen.x + screen.width - width)),
        Math.max(screen.y, Math.min(y, screen.y + screen.height - height)), width, height);
  }
}
