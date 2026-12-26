package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Supplier;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;

/**
 * Colors of the controls. Themes only know the colors of some controls and replace all colors that were set
 * before, so that they are checked whenever a control is drawn.
 */
final class ControlColors {
  /**
   * Contains controls that follow the colors of the current theme.
   */
  interface Source {
    /**
     * @return Control with the colors of the current theme.
     */
    Control getColorReference( );
  }

  private ControlColors( ) {
  }

  /**
   * Uses the colors of texts.
   *
   * @param control Part of a {@link Source}.
   */
  static void follow( Control control ) {
    Control reference = getReference(control);
    follow(control, reference, reference::getForeground);
  }

  static void follow( Control control, Supplier<Color> foreground ) {
    follow(control, getReference(control), foreground);
  }

  private static void follow( Control control, Control reference, Supplier<Color> foreground ) {
    update(control, reference, foreground);
    control.addListener(SWT.Paint, event -> update(control, reference, foreground));
  }

  private static void update( Control control, Control reference, Supplier<Color> foreground ) {
    Color background = reference.getBackground();
    if (!background.equals(control.getBackground())) {
      control.setBackground(background);
    }
    Color color = foreground.get();
    if (!color.equals(control.getForeground())) {
      control.setForeground(color);
    }
  }

  private static Control getReference( Control control ) {
    Composite parent = control.getParent();
    while (!(parent instanceof Source)) {
      parent = parent.getParent();
    }
    return ((Source) parent).getColorReference();
  }

  static boolean isDark( Control control ) {
    return getReference(control).getBackground().getRGB().getHSB()[2] < 0.5;
  }

  /**
   * Colors behind texts have to be opaque.
   *
   * @param alpha Share of the color between 0 and 1.
   */
  static Color mix( Color color, Color background, double alpha ) {
    return new Color(mix(color.getRed(), background.getRed(), alpha), mix(color.getGreen(), background.getGreen(), alpha),
        mix(color.getBlue(), background.getBlue(), alpha));
  }

  private static int mix( int color, int background, double alpha ) {
    return (int) Math.round(color * alpha + background * (1 - alpha));
  }
}
