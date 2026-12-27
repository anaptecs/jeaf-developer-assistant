package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Consumer;

import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Shell;

import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;

/**
 * Comment with its author. Own comments can be changed in place.
 */
final class CommentView extends Composite {
  private static final Item TEXT = new Item(0.31, 0);

  private static final Color DRAFT = new Color(191, 135, 0);

  private final ThreadView thread;

  private final PullRequestSession session;

  private final ServerText text;

  /**
   * <code>null</code> if it is not a draft.
   */
  private Badge draft;

  /**
   * <code>null</code> for comments of others.
   */
  private Composite actions;

  /**
   * <code>null</code> if the comment is not being changed.
   */
  private CommentEditor editor;

  private Comment comment;

  CommentView( ThreadView thread, Comment comment ) {
    super(thread, SWT.NONE);
    ControlColors.follow(this);
    this.thread = thread;
    session = thread.getSession();
    this.comment = comment;
    setLayout(new ColumnLayout(0, 0));
    createHeader();
    text = new ServerText(this, session);
    text.getControl().setLayoutData(TEXT);
    text.show(comment.text());
  }

  private void createHeader( ) {
    Composite header = Controls.composite(this, null);
    Controls.picture(header, comment.author());
    Controls.bold(header, comment.author().name());
    Controls.muted(header, Controls.DATE.format(comment.created()), SWT.NONE);
    int space = (int) (0.6 * EclipseFonts.getSize());
    GridLayoutFactory.fillDefaults().numColumns(5).spacing(space, 0).applyTo(header);
    if (comment.draft() && thread.marksDrafts()) {
      draft = new Badge(header, "Not sent yet", true);
      draft.setToolTipText("Not visible to others until you finish your review");
      ControlColors.follow(draft, ( ) -> DRAFT);
      EclipseFonts.follow(draft, JFaceResources.DIALOG_FONT, draft::setFont);
      GridDataFactory.fillDefaults().applyTo(draft);
    }
    if (comment.own()) {
      actions = Controls.composite(header, null);
      GridDataFactory.fillDefaults().align(SWT.END, SWT.CENTER).grab(true, false).applyTo(actions);
      GridLayoutFactory.fillDefaults().numColumns(2).spacing(2 * space, 0).applyTo(actions);
      Controls.link(actions, "Edit", SWT.NONE, this::edit);
      if (comment.canBeDeleted()) {
        Controls.link(actions, "Delete", SWT.NONE, this::delete);
      }
    }
  }

  Comment getComment( ) {
    return comment;
  }

  /**
   * @return <code>true</code> if a changed text would be lost without this control.
   */
  boolean hasUnsentText( ) {
    return editor != null && editor.hasUnsentText();
  }

  boolean isEdited( ) {
    return editor != null;
  }

  void update( Comment newComment ) {
    comment = newComment;
    text.show(comment.text());
    if (draft != null && !comment.draft() && draft.getVisible()) {
      draft.setVisible(false);
      ((GridData) draft.getLayoutData()).exclude = true;
      draft.requestLayout();
    }
  }

  /**
   * The comment doesn't exist any more, but its changed text must not be lost.
   */
  void setMissing( ) {
    editor.setProblem("The comment was deleted in the meantime.");
  }

  private void edit( ) {
    editor = new CommentEditor(this, session, comment.text().markdown(), true, this::save, this::closeEditor);
    editor.setLayoutData(TEXT);
    text.getControl().setVisible(false);
    actions.setVisible(false);
    editor.open();
  }

  private void save( String newText, boolean asDraft, Consumer<String> result ) {
    Comment changed = comment;
    session.changeComment("Changing comment of", ( server, login ) -> server.editComment(session.pullRequest(),
        changed.kind(), changed.id(), newText, login), false, error -> {
          result.accept(error);
          thread.finished(error);
        });
  }

  private void closeEditor( ) {
    CommentEditor closed = editor;
    editor = null;
    text.getControl().setVisible(true);
    actions.setVisible(true);
    closed.releaseFocus();
    closed.dispose();
    text.getControl().requestLayout();
  }

  @Override
  public boolean setFocus( ) {
    return editor != null ? editor.setFocus() : super.setFocus();
  }

  private void delete( ) {
    if (MessageDialog.openConfirm(getShell(), "Delete Comment", "Do you want to delete this comment?")) {
      Comment deleted = comment;
      Shell shell = getShell();
      session.changeComment("Deleting comment of",
          ( server, login ) -> server.deleteComment(session.pullRequest(), deleted.kind(), deleted.id(), login), true, error -> {
            if (error != null) {
              MessageDialog.openError(shell, "Pull Request", error);
            }
          });
    }
  }
}
