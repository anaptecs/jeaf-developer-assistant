package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.OptionalInt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.widgets.Composite;

/**
 * Column that is scrolled with the mouse and, while it has the focus, with keys.
 */
final class ScrolledColumn extends ScrolledComposite implements ScrollArea {
  private final Composite content;

  /**
   * @param marginWidth Multiple of the font size.
   */
  ScrolledColumn( Composite parent, double marginWidth ) {
    super(parent, SWT.V_SCROLL);
    ControlColors.follow(this);
    content = new Composite(this, SWT.NONE);
    ControlColors.follow(content);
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

  void updateContent( ) {
    int width = getClientArea().width;
    if (width > 0) {
      content.setSize(width, content.computeSize(width, SWT.DEFAULT, false).y);
      getVerticalBar().setIncrement((int) (3 * EclipseFonts.getSize()));
      getVerticalBar().setPageIncrement(Math.max(1, getClientArea().height * 9 / 10));
    }
  }

  @Override
  public boolean scroll( int keyCode, int stateMask ) {
    OptionalInt top = ScrollArea.getPosition(keyCode, stateMask, getOrigin().y, getVerticalBar().getIncrement(),
        getVerticalBar().getPageIncrement(), content.getSize().y);
    top.ifPresent(y -> setOrigin(0, y));
    return top.isPresent();
  }

  @Override
  public boolean setFocus( ) {
    // Not one of the links. Linux looks for a new focus while the controls are disposed.
    return !content.isDisposed() && content.forceFocus();
  }
}
