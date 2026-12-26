package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.forms.events.IHyperlinkListener;
import org.eclipse.ui.forms.widgets.Twistie;

import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;

/**
 * Conversation below the commented lines. It is collapsed when it is resolved.
 */
final class LineThreadView extends ThreadView {
  private final Consumer<String> resultListener;

  private final Composite actions;

  /**
   * <code>null</code> if nobody replies.
   */
  private CommentEditor reply;

  private boolean sendingNowSupported;

  private boolean expanded = true;

  /**
   * <code>null</code> if the conversation can't be collapsed.
   */
  private Twistie toggle;

  /**
   * @param resultListener Is called after a text was sent with the error message or <code>null</code>.
   */
  LineThreadView( Composite parent, PullRequestSession session, Consumer<String> resultListener ) {
    super(parent, session, 4);
    this.resultListener = resultListener;
    actions = Controls.composite(this, null);
    actions.setLayoutData(new Item(0.46, 0));
    GridLayoutFactory.fillDefaults().numColumns(2).spacing((int) (1.2 * EclipseFonts.getSize()), 0).applyTo(actions);
  }

  @Override
  void createHeader( Composite header, CommentThread thread ) {
    toggle = null;
    Anchor anchor = thread.anchor();
    // The line of other comments is visible
    String position = anchor.line() == 0 || !anchor.outdated() && !anchor.isRange() ? ""
        : (anchor.isRange() ? "Lines " : "Line ") + anchor.lines() + (anchor.outdated() ? " (outdated)" : "");
    if (thread.resolved()) {
      toggle = new Twistie(header, SWT.NONE);
      ControlColors.follow(toggle);
      toggle.addHyperlinkListener(IHyperlinkListener.linkActivatedAdapter(event -> setExpanded(toggle.isExpanded())));
      addResolved(header);
      int count = thread.comments().size();
      String author = thread.comments().get(0).author() + ", " + count + (count == 1 ? " comment" : " comments");
      Controls.muted(header, Stream.of(position, author).filter(text -> !text.isEmpty()).collect(Collectors.joining(" – ")),
          SWT.WRAP);
      // Not only the triangle
      for (Control control : header.getChildren()) {
        if (control != toggle) {
          control.setCursor(getDisplay().getSystemCursor(SWT.CURSOR_HAND));
          control.addListener(SWT.MouseUp, event -> setExpanded(!expanded));
        }
      }
    }
    else if (!position.isEmpty()) {
      Controls.muted(header, position, SWT.WRAP);
    }
  }

  @Override
  boolean marksDrafts( ) {
    return true;
  }

  @Override
  void finished( String error ) {
    resultListener.accept(error);
  }

  @Override
  void update( CommentThread newThread ) {
    CommentThread oldThread = getThread();
    super.update(newThread);
    boolean stateChanged = oldThread == null || oldThread.resolved() != newThread.resolved();
    boolean draft = newThread.comments().get(0).draft();
    if (stateChanged || oldThread.comments().get(0).draft() != draft) {
      Controls.clear(actions);
      Controls.link(actions, "Reply", SWT.NONE, this::openReply);
      // Collected comments are not visible to others, so there is nothing to resolve
      if (!draft) {
        Controls.link(actions, newThread.resolved() ? "Reopen" : "Resolve", SWT.NONE, this::changeState);
      }
    }
    setExpanded(!newThread.resolved() || (stateChanged ? hasUnsentText() : expanded));
  }

  /**
   * @param supported <code>false</code> if replies have to be part of the unfinished review.
   */
  void setSendingNowSupported( boolean supported ) {
    sendingNowSupported = supported;
    if (reply != null) {
      reply.setSendingNowSupported(supported);
    }
  }

  void setExpanded( boolean expanded ) {
    this.expanded = expanded;
    if (toggle != null) {
      toggle.setExpanded(expanded);
    }
    getComments().forEach(comment -> comment.setVisible(expanded));
    actions.setVisible(expanded);
    if (reply != null) {
      reply.setVisible(expanded);
    }
    actions.requestLayout();
    redraw();
  }

  /**
   * @return <code>true</code> if a text would be lost without this control.
   */
  boolean hasUnsentText( ) {
    return reply != null && reply.hasUnsentText() || getComments().stream().anyMatch(CommentView::hasUnsentText);
  }

  @Override
  void setMissing( ) {
    super.setMissing();
    if (reply != null) {
      reply.setProblem("The conversation was deleted in the meantime.");
    }
  }

  private void openReply( ) {
    if (reply == null) {
      reply = new CommentEditor(this, getSession(), "", false, this::sendReply, this::closeReply);
      reply.setLayoutData(new Item(0.77, 0));
      reply.moveAbove(actions);
      reply.setSendingNowSupported(sendingNowSupported);
    }
    reply.open();
  }

  private void sendReply( String text, boolean draft, Consumer<String> result ) {
    String id = getThread().id();
    getSession().changeComment("Commenting on",
        ( server, login ) -> server.reply(getSession().pullRequest(), id, text, draft, login), !draft, error -> {
          result.accept(error);
          resultListener.accept(error);
        });
  }

  private void closeReply( ) {
    CommentEditor closed = reply;
    reply = null;
    closed.releaseFocus();
    closed.dispose();
    actions.requestLayout();
  }

  private void changeState( ) {
    String id = getThread().id();
    boolean resolved = !getThread().resolved();
    Shell shell = getShell();
    getSession().changeComment("Changing comment of",
        ( server, login ) -> server.resolve(getSession().pullRequest(), id, resolved, login), false, error -> {
          if (error != null) {
            MessageDialog.openError(shell, "Pull Request", error);
          }
        });
  }
}
