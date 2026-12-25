package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.ui.forms.widgets.Hyperlink;

import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;

/**
 * Comment and its replies in a frame.
 */
final class ThreadView extends Composite {
  // Transparent, so that it fits to light and dark themes
  private static final Color GRAY = new Color(128, 128, 128);

  private static final int FRAME_ALPHA = 89;

  private final PullRequestSession session;

  private final Consumer<String> threadOpener;

  private final Composite location;

  private final List<CommentView> comments = new ArrayList<>();

  /**
   * <code>null</code> until it is shown.
   */
  private CommentThread thread;

  /**
   * @param threadOpener Receives the ID of the conversation that should be shown on tab Changes.
   */
  ThreadView( Composite parent, PullRequestSession session, Consumer<String> threadOpener ) {
    super(parent, SWT.NONE);
    OverviewColors.follow(this);
    this.session = session;
    this.threadOpener = threadOpener;
    setLayout(new ColumnLayout(0.92, 0.62));
    location = OverviewControls.table(this, 3);
    addListener(SWT.MouseDown, event -> ScrolledColumn.of(this).setFocus());
    addPaintListener(event -> paint(event.gc));
  }

  private void paint( GC gc ) {
    Point size = getSize();
    int arc = (int) (0.92 * EclipseFonts.getSize());
    gc.setAntialias(SWT.ON);
    gc.setForeground(GRAY);
    gc.setAlpha(FRAME_ALPHA);
    gc.drawRoundRectangle(0, 0, size.x - 1, size.y - 1, arc, arc);
    // Lines above the replies
    for (CommentView reply : comments.subList(Math.min(1, comments.size()), comments.size())) {
      Rectangle bounds = reply.getBounds();
      int y = bounds.y - (int) (0.46 * EclipseFonts.getSize());
      gc.drawLine(bounds.x, y, bounds.x + bounds.width - 1, y);
    }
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
    if (thread == null || thread.resolved() != newThread.resolved() || !same(thread.anchor(), newThread.anchor())) {
      updateLocation(newThread);
    }
    thread = newThread;
    List<CommentView> oldViews = new ArrayList<>(comments);
    comments.clear();
    for (Comment comment : newThread.comments()) {
      CommentView view = oldViews.stream().filter(other -> other.getComment().id().equals(comment.id())).findFirst().orElse(null);
      if (view == null) {
        view = new CommentView(this, session, comment);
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
      comments.get(i).moveBelow(i == 0 ? location : comments.get(i - 1));
      comments.get(i).setLayoutData(i > 0 ? new Item(0.92, 1.54) : location.getVisible() ? new Item(0.31, 0) : Item.DEFAULT);
    }
    redraw();
  }

  private static boolean same( Anchor anchor, Anchor other ) {
    return anchor == null ? other == null : anchor.equals(other);
  }

  private void updateLocation( CommentThread newThread ) {
    OverviewControls.clear(location);
    Anchor anchor = newThread.anchor();
    location.setVisible(anchor != null || newThread.resolved());
    if (anchor != null) {
      String id = newThread.id();
      Hyperlink link = OverviewControls.link(location, anchor.fileName() + (anchor.line() > 0 ? ":" + anchor.lines() : ""),
          SWT.WRAP, ( ) -> threadOpener.accept(id));
      link.setToolTipText(anchor.path().replace("&", "&&"));
      OverviewControls.muted(location, anchor.folder() + (anchor.outdated() ? " (outdated)" : ""), SWT.WRAP);
    }
    if (newThread.resolved()) {
      Badge badge = new Badge(location, "Resolved", true);
      OverviewColors.follow(badge);
      EclipseFonts.follow(badge, JFaceResources.DIALOG_FONT, badge::setFont);
    }
  }
}
