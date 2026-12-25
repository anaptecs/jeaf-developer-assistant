package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;

/**
 * Column that is scrolled with the mouse and, while it has the focus, with keys.
 */
final class ScrolledColumn extends ScrolledComposite {
  private final Composite content;

  /**
   * @param marginWidth Multiple of the font size.
   */
  ScrolledColumn( Composite parent, double marginWidth ) {
    super(parent, SWT.V_SCROLL);
    OverviewColors.follow(this);
    content = new Composite(this, SWT.NONE);
    OverviewColors.follow(content);
    content.setLayout(new ColumnLayout(marginWidth, 1.23));
    setContent(content);
    // Otherwise texts would be wrapped again whenever the scroll bar appears
    setAlwaysShowScrollBars(true);
    addListener(SWT.Resize, event -> updateContent());
    content.addListener(SWT.KeyDown, event -> event.doit = !scroll(event.keyCode, event.stateMask));
    content.addListener(SWT.MouseDown, event -> setFocus());
  }

  Composite getBody( ) {
    return content;
  }

  /**
   * @return Column that contains the control.
   */
  static ScrolledColumn of( Control control ) {
    Composite parent = control.getParent();
    while (!(parent instanceof ScrolledColumn)) {
      parent = parent.getParent();
    }
    return (ScrolledColumn) parent;
  }

  void updateContent( ) {
    int width = getClientArea().width;
    if (width > 0) {
      content.setSize(width, content.computeSize(width, SWT.DEFAULT, false).y);
      getVerticalBar().setIncrement((int) (3 * EclipseFonts.getSize()));
      getVerticalBar().setPageIncrement(Math.max(1, getClientArea().height * 9 / 10));
    }
  }

  /**
   * @return <code>true</code> if the key scrolls the column.
   */
  boolean scroll( int keyCode, int stateMask ) {
    if ((stateMask & SWT.MODIFIER_MASK) != 0) {
      return false;
    }
    Point origin = getOrigin();
    int line = getVerticalBar().getIncrement();
    int page = getVerticalBar().getPageIncrement();
    Integer top = switch (keyCode) {
      case SWT.ARROW_UP -> origin.y - line;
      case SWT.ARROW_DOWN -> origin.y + line;
      case SWT.PAGE_UP -> origin.y - page;
      case SWT.PAGE_DOWN, ' ' -> origin.y + page;
      case SWT.HOME -> 0;
      case SWT.END -> content.getSize().y;
      default -> null;
    };
    if (top == null) {
      return false;
    }
    setOrigin(0, Math.max(0, top));
    return true;
  }

  @Override
  public boolean setFocus( ) {
    // Not one of the links. Linux looks for a new focus while the controls are disposed.
    return !content.isDisposed() && content.forceFocus();
  }
}
