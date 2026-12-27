package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;

/**
 * Round picture in front of the name of a user, as high as a line of text.
 */
final class UserPicture extends Canvas {
  private final User user;

  UserPicture( Composite parent, User user ) {
    super(parent, SWT.DOUBLE_BUFFERED | SWT.NO_FOCUS);
    this.user = user;
    EclipseFonts.follow(this, JFaceResources.DIALOG_FONT, this::setFont);
    UserPictures pictures = UserPictures.get();
    pictures.follow(this, user.picture());
    addPaintListener(event -> {
      // Below each other with texts
      pictures.paint(event.gc, user, Controls.LABEL_MARGIN, 0, getSize().y);
    });
  }

  User getUser( ) {
    return user;
  }

  @Override
  public Point computeSize( int widthHint, int heightHint, boolean changed ) {
    GC gc = new GC(this);
    int size = gc.getFontMetrics().getHeight();
    gc.dispose();
    return new Point(size + Controls.LABEL_MARGIN, size);
  }
}
