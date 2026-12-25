package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.events.VerifyEvent;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

import com.anaptecs.jeaf.developer.assistant.markdown.MarkdownContextMenu;
import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.live.markdown.MarkdownMode;
import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Comment with its author. Own comments can be changed in place.
 */
final class CommentView extends Composite {
  private static final Item TEXT = new Item(0.31, 0);

  private static final Item FIELD = new Item(0, 0, 7, 25);

  private final PullRequestSession session;

  private final ServerText text;

  /**
   * <code>null</code> for comments of others.
   */
  private Composite actions;

  /**
   * <code>null</code> if the comment is not being changed.
   */
  private Editor editor;

  private Comment comment;

  CommentView( Composite parent, PullRequestSession session, Comment comment ) {
    super(parent, SWT.NONE);
    OverviewColors.follow(this);
    this.session = session;
    this.comment = comment;
    setLayout(new ColumnLayout(0, 0));
    createHeader();
    text = new ServerText(this, session);
    text.getControl().setLayoutData(TEXT);
    text.show(comment.text());
  }

  private void createHeader( ) {
    Composite header = OverviewControls.composite(this, null);
    OverviewControls.bold(header, comment.author());
    OverviewControls.muted(header, PullRequestPage.DATE.format(comment.created()), SWT.NONE);
    int space = (int) (0.6 * EclipseFonts.getSize());
    GridLayoutFactory.fillDefaults().numColumns(3).spacing(space, 0).applyTo(header);
    if (comment.own()) {
      actions = OverviewControls.composite(header, null);
      GridDataFactory.fillDefaults().align(SWT.END, SWT.CENTER).grab(true, false).applyTo(actions);
      GridLayoutFactory.fillDefaults().numColumns(2).spacing(2 * space, 0).applyTo(actions);
      OverviewControls.link(actions, "Edit", SWT.NONE, this::edit);
      if (comment.canBeDeleted()) {
        OverviewControls.link(actions, "Delete", SWT.NONE, this::delete);
      }
    }
  }

  Comment getComment( ) {
    return comment;
  }

  boolean isEdited( ) {
    return editor != null;
  }

  void update( Comment newComment ) {
    comment = newComment;
    text.show(comment.text());
  }

  /**
   * The comment doesn't exist any more, but its changed text must not be lost.
   */
  void setMissing( ) {
    editor.setProblem("The comment was deleted in the meantime.");
  }

  private void edit( ) {
    editor = new Editor();
    text.getControl().setVisible(false);
    actions.setVisible(false);
    editor.requestLayout();
    editor.setFocus();
    // The size is known after the layout
    getDisplay().asyncExec(( ) -> {
      if (editor != null && !editor.isDisposed()) {
        ScrolledColumn.of(this).showControl(editor);
      }
    });
  }

  private void closeEditor( ) {
    Editor closed = editor;
    editor = null;
    text.getControl().setVisible(true);
    actions.setVisible(true);
    ScrolledColumn.of(this).setFocus();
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

  /**
   * Field with the buttons below.
   */
  private final class Editor extends Composite {
    private final MarkdownText field;

    private final String oldText;

    private final Label problem;

    private final Button save;

    private final Button cancel;

    private final ScreenshotUpload screenshots;

    private Editor( ) {
      super(CommentView.this, SWT.NONE);
      OverviewColors.follow(this);
      setLayoutData(TEXT);
      setLayout(new ColumnLayout(0, 0));
      field = new MarkdownText(this, SWT.BORDER | SWT.V_SCROLL, MarkdownMode.LIVE);
      OverviewColors.follow(field);
      // Grows with the text
      field.setLayoutData(FIELD);
      // Bitbucket shows HTML as text
      field.setHtmlSupported(session.isGitHub());
      field.setMarkdown(comment.text().markdown());
      oldText = field.getMarkdown().strip();
      MarkdownContextMenu.install(field);
      MentionPopup.install(field, new PeopleSearch(session));
      field.addMarkdownListener(( offset, length, inserted ) -> {
        updateButtons();
        getDisplay().asyncExec(this::updateHeight);
      });
      field.addVerifyKeyListener(this::saveWithKeys);
      screenshots = new ScreenshotUpload(field, session, this::updateButtons, this::setProblem);
      problem = OverviewControls.label(this, "", SWT.WRAP, ( ) -> JFaceColors.getErrorText(getDisplay()));
      problem.setLayoutData(TEXT);
      problem.setVisible(false);

      Composite buttons = OverviewControls.composite(this, null);
      buttons.setLayoutData(new Item(0.46, 0));
      // Order of the operating system
      boolean saveFirst = getDisplay().getDismissalAlignment() == SWT.LEFT;
      Button first = createButton(buttons);
      Button second = createButton(buttons);
      save = saveFirst ? first : second;
      cancel = saveFirst ? second : first;
      save.setText("Save");
      cancel.setText("Cancel");
      GridLayoutFactory.fillDefaults().numColumns(2).applyTo(buttons);
      GridDataFactory.fillDefaults().align(SWT.END, SWT.CENTER).grab(true, false).applyTo(first);
      save.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> save()));
      cancel.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> closeEditor()));
      updateButtons();
    }

    private void updateHeight( ) {
      if (!isDisposed() && FIELD.limit(field.computeSize(field.getSize().x, SWT.DEFAULT).y) != field.getSize().y) {
        field.requestLayout();
      }
    }

    private static Button createButton( Composite parent ) {
      Button button = new Button(parent, SWT.PUSH);
      EclipseFonts.follow(button, JFaceResources.DIALOG_FONT, button::setFont);
      return button;
    }

    private void updateButtons( ) {
      save.setEnabled(!field.getMarkdown().isBlank() && !screenshots.isRunning());
    }

    private void saveWithKeys( VerifyEvent event ) {
      if (event.character == SWT.CR && event.stateMask == SWT.MOD1) {
        event.doit = false;
        if (save.isEnabled()) {
          save();
        }
      }
    }

    private void save( ) {
      String newText = field.getMarkdown().strip();
      if (newText.equals(oldText)) {
        closeEditor();
        return;
      }
      Comment changed = comment;
      setProblem("");
      setBusy(true);
      session.changeComment("Changing comment of", ( server, login ) -> server.editComment(session.pullRequest(),
          changed.kind(), changed.id(), newText, login), false, error -> {
            if (isDisposed()) {
              return;
            }
            setBusy(false);
            if (error == null) {
              closeEditor();
            }
            else {
              setProblem(error);
            }
          });
    }

    private void setBusy( boolean busy ) {
      field.setEnabled(!busy);
      cancel.setEnabled(!busy);
      save.setEnabled(!busy);
    }

    private void setProblem( String message ) {
      problem.setText(message.replace("&", "&&"));
      problem.setVisible(!message.isEmpty());
      problem.requestLayout();
    }

    @Override
    public boolean setFocus( ) {
      return !field.isDisposed() && field.setFocus();
    }
  }
}
