package com.anaptecs.jeaf.live.markdown;

import java.lang.reflect.Field;

import org.eclipse.core.runtime.ILog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.IME;

/**
 * Ends the input of an accent or another composed character on macOS. On the other systems this is done by SWT, for example
 * if the user clicks somewhere else. On macOS, the next character would be inserted at the old position. There is no API, so
 * internal classes have to be used.
 */
final class MacInput {
  static final boolean SUPPORTED = "cocoa".equals(SWT.getPlatform());

  private MacInput( ) {
  }

  /**
   * The characters typed so far stay in the text.
   */
  static void finish( StyledText text ) {
    try {
      set(text.getIME(), "startOffset", -1);
      set(text.getIME(), "text", "");
      Class<?> os = Class.forName("org.eclipse.swt.internal.cocoa.OS", true, Control.class.getClassLoader());
      Object view = Control.class.getField("view").get(text);
      long inputContext = send(os, view.getClass().getField("id").getLong(view), "inputContext");
      if (inputContext != 0) {
        send(os, inputContext, "discardMarkedText");
      }
    }
    catch (ReflectiveOperationException e) {
      ILog.of(MacInput.class).error("Unable to end the input of a composed character.", e);
    }
  }

  private static void set( IME ime, String name, Object value ) throws ReflectiveOperationException {
    Field field = IME.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(ime, value);
  }

  private static long send( Class<?> os, long object, String message ) throws ReflectiveOperationException {
    Object selector = os.getMethod("sel_registerName", String.class).invoke(null, message);
    return (long) os.getMethod("objc_msgSend", long.class, long.class).invoke(null, object, selector);
  }
}
