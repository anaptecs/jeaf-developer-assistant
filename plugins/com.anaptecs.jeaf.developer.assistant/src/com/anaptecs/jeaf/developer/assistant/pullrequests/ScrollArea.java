package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.OptionalInt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;

/**
 * Part of a tab that is scrolled together with the controls inside of it.
 */
interface ScrollArea {
  boolean setFocus( );

  /**
   * @return <code>true</code> if the key scrolls the area.
   */
  boolean scroll( int keyCode, int stateMask );

  /**
   * Scrolls until the control is visible.
   */
  void showControl( Control control );

  /**
   * @return Area that contains the control.
   */
  static ScrollArea of( Control control ) {
    Composite parent = control.getParent();
    while (!(parent instanceof ScrollArea)) {
      parent = parent.getParent();
    }
    return (ScrollArea) parent;
  }

  /**
   * @param top Current position.
   * @return New position or empty if the key doesn't scroll.
   */
  static OptionalInt getPosition( int keyCode, int stateMask, int top, int line, int page, int end ) {
    if ((stateMask & SWT.MODIFIER_MASK) != 0) {
      return OptionalInt.empty();
    }
    return switch (keyCode) {
      case SWT.ARROW_UP -> OptionalInt.of(Math.max(0, top - line));
      case SWT.ARROW_DOWN -> OptionalInt.of(top + line);
      case SWT.PAGE_UP -> OptionalInt.of(Math.max(0, top - page));
      case SWT.PAGE_DOWN, ' ' -> OptionalInt.of(top + page);
      case SWT.HOME -> OptionalInt.of(0);
      case SWT.END -> OptionalInt.of(end);
      default -> OptionalInt.empty();
    };
  }
}
