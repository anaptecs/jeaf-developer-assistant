package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;

import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;

/**
 * Comment and its replies in a frame.
 */
abstract class ThreadView extends Composite {
  // Transparent, so that it fits to light and dark themes
  private static final Color GRAY = new Color(128, 128, 128);

  private static final Color HIGHLIGHT = new Color(31, 111, 235);

  private static final int FRAME_ALPHA = 89;

  private final PullRequestSession session;

  private final Composite header;

  private final List<CommentView> comments = new ArrayList<>();

  /**
   * <code>null</code> until it is shown.
   */
  private CommentThread thread;

  private boolean highlighted;

  ThreadView( Composite parent, PullRequestSession session, int headerColumns ) {
    super(parent, SWT.NONE);
    ControlColors.follow(this);
    this.session = session;
    setLayout(new ColumnLayout(0.92, 0.62));
    header = Controls.table(this, headerColumns);
    addListener(SWT.MouseDown, event -> ScrollArea.of(this).setFocus());
    addPaintListener(event -> paint(event.gc));
  }

  private void paint( GC gc ) {
    Point size = getSize();
    int arc = (int) (0.92 * EclipseFonts.getSize());
    gc.setAntialias(SWT.ON);
    gc.setForeground(highlighted ? HIGHLIGHT : GRAY);
    gc.setAlpha(highlighted ? 255 : FRAME_ALPHA);
    gc.drawRoundRectangle(0, 0, size.x - 1, size.y - 1, arc, arc);
    gc.setForeground(GRAY);
    gc.setAlpha(FRAME_ALPHA);
    // Lines above the replies
    for (CommentView reply : comments.subList(Math.min(1, comments.size()), comments.size())) {
      if (!reply.getVisible()) {
        continue;
      }
      Rectangle bounds = reply.getBounds();
      int y = bounds.y - (int) (0.46 * EclipseFonts.getSize());
      gc.drawLine(bounds.x, y, bounds.x + bounds.width - 1, y);
    }
  }

  void setHighlighted( boolean highlighted ) {
    if (this.highlighted != highlighted) {
      this.highlighted = highlighted;
      redraw();
    }
  }

  PullRequestSession getSession( ) {
    return session;
  }

  /**
   * @return Shown conversation or <code>null</code> before the first update.
   */
  CommentThread getThread( ) {
    return thread;
  }

  List<CommentView> getComments( ) {
    return comments;
  }

  /**
   * @return <code>true</code> if this conversation starts with the same comment.
   */
  boolean shows( CommentThread other ) {
    return thread.comments().get(0).id().equals(other.comments().get(0).id());
  }

  /**
   * @return Comment that is being changed or <code>null</code>.
   */
  CommentView getEditedComment( ) {
    return comments.stream().filter(CommentView::isEdited).findFirst().orElse(null);
  }

  /**
   * The conversation doesn't exist any more, but changed texts must not be lost.
   */
  void setMissing( ) {
    comments.stream().filter(CommentView::isEdited).forEach(CommentView::setMissing);
  }

  /**
   * Comments that are being changed are kept.
   */
  void update( CommentThread newThread ) {
    if (thread == null || thread.resolved() != newThread.resolved() || !Objects.equals(thread.anchor(), newThread.anchor())
        || thread.comments().size() != newThread.comments().size()) {
      Controls.clear(header);
      createHeader(header, newThread);
      header.setVisible(header.getChildren().length > 0);
    }
    thread = newThread;
    List<CommentView> oldViews = new ArrayList<>(comments);
    comments.clear();
    for (Comment comment : newThread.comments()) {
      CommentView view = oldViews.stream().filter(other -> other.getComment().id().equals(comment.id())).findFirst().orElse(null);
      if (view == null) {
        view = new CommentView(this, comment);
      }
      else {
        view.update(comment);
        oldViews.remove(view);
      }
      comments.add(view);
    }
    for (CommentView view : oldViews) {
      if (view.isEdited()) {
        view.setMissing();
        comments.add(view);
      }
      else {
        view.dispose();
      }
    }
    for (int i = 0; i < comments.size(); i++) {
      comments.get(i).moveBelow(i == 0 ? header : comments.get(i - 1));
      comments.get(i).setLayoutData(i > 0 ? new Item(0.92, 1.54) : header.getVisible() ? new Item(0.31, 0) : Item.DEFAULT);
    }
    redraw();
  }

  /**
   * @param emptyHeader Is not shown if nothing is added.
   */
  abstract void createHeader( Composite emptyHeader, CommentThread newThread );

  /**
   * @return <code>true</code> to mark comments that are not visible to others.
   */
  boolean marksDrafts( ) {
    return false;
  }

  /**
   * Is called after a changed text was sent.
   *
   * @param error Error message or <code>null</code>.
   */
  void finished( String error ) {
    // The error is shown below the text
  }

  static void addResolved( Composite header ) {
    Badge badge = new Badge(header, "Resolved", true);
    ControlColors.follow(badge);
    EclipseFonts.follow(badge, JFaceResources.DIALOG_FONT, badge::setFont);
  }
}
