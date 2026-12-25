package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Supplier;

import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Control;

/**
 * Colors of the controls of the overview. Themes only know the colors of some controls and replace all colors that were set
 * before, so that they are checked whenever a control is drawn.
 */
final class OverviewColors {
  private OverviewColors( ) {
  }

  /**
   * Uses the colors of texts.
   *
   * @param control Part of a {@link PullRequestOverview}.
   */
  static void follow( Control control ) {
    Control reference = PullRequestOverview.of(control).getColorReference();
    follow(control, reference, reference::getForeground);
  }

  static void follow( Control control, Supplier<Color> foreground ) {
    follow(control, PullRequestOverview.of(control).getColorReference(), foreground);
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
}
