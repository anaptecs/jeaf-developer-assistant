package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.resource.FontRegistry;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.util.IPropertyChangeListener;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.widgets.Control;

/**
 * Fonts from the Eclipse settings. Without them controls have the default font of the system, which is smaller on macOS.
 */
final class EclipseFonts {
  /**
   * Tabs of views and editors.
   */
  static final String TAB_FONT = "org.eclipse.ui.workbench.TAB_TEXT_FONT";

  interface FontUser {
    void setFont( Font font );
  }

  private EclipseFonts( ) {
  }

  /**
   * @return Size of the dialog font in pixels, unit for lengths that depend on it.
   */
  static double getSize( ) {
    // A point is one pixel on macOS
    return JFaceResources.getDialogFont().getFontData()[0].getHeight() * (Platform.OS.isMac() ? 1 : 4.0 / 3);
  }

  /**
   * @param user Is called with the current font and again whenever the setting is changed, until the control is disposed.
   */
  static void follow( Control control, String name, FontUser user ) {
    FontRegistry fonts = JFaceResources.getFontRegistry();
    IPropertyChangeListener listener = event -> {
      if (name.equals(event.getProperty())) {
        user.setFont(fonts.get(name));
      }
    };
    fonts.addListener(listener);
    control.addDisposeListener(event -> fonts.removeListener(listener));
    user.setFont(fonts.get(name));
  }
}
