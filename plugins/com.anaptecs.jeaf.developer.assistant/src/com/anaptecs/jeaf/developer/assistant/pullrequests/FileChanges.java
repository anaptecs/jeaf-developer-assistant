package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.PlatformUI;

import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.developer.assistant.pullrequests.DiffView.Range;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.anaptecs.jeaf.developer.assistant.pullrequests.UnifiedDiff.Row;
import com.anaptecs.jeaf.developer.assistant.pullrequests.UnifiedDiff.Type;

/**
 * Changes of a file with the comments below the lines.
 */
final class FileChanges implements DiffView.Listener {
  /**
   * Comment that is being written.
   */
  private static final class Draft {
    private Range rows;

    private CommentEditor editor;
  }

  private static final Item FIRST = Item.DEFAULT;

  private static final Item NEXT = new Item(0.77, 0);

  private final ChangedFile file;

  private final UnifiedDiff diff;

  private final PullRequestSession session;

  private final BiConsumer<FileChanges, String> resultListener;

  private final DiffView view;

  private final List<LineThreadView> threads = new ArrayList<>();

  /**
   * Unfinished comments by their last row.
   */
  private final Map<Integer, Draft> newComments = new TreeMap<>();

  private boolean commentSupported;

  private boolean sendingNowSupported;

  /**
   * Error message or hint or <code>null</code>.
   */
  private Label notice;

  /**
   * @param resultListener Is called after a text was sent with the error message or <code>null</code>.
   */
  FileChanges( Composite parent, ChangedFile file, UnifiedDiff diff, PullRequestSession session,
      BiConsumer<FileChanges, String> resultListener ) {
    this.file = file;
    this.diff = diff;
    this.session = session;
    this.resultListener = resultListener;
    view = new DiffView(parent, diff, !session.isGitHub(), this);
    if (diff.message() != null) {
      Controls.muted(view.getBlock(DiffView.TOP), diff.message(), SWT.WRAP);
    }
    colorCode();
  }

  ChangedFile getFile( ) {
    return file;
  }

  DiffView getView( ) {
    return view;
  }

  void dispose( ) {
    view.dispose();
  }

  private void colorCode( ) {
    boolean dark = ControlColors.isDark(view);
    Job job = Job.create("Coloring " + file.name(), monitor -> {
      List<List<StyleRange>> styles = CodeStyles.create(file, diff, dark);
      PlatformUI.getWorkbench().getDisplay().asyncExec(( ) -> {
        if (!view.isDisposed() && dark == ControlColors.isDark(view)) {
          view.setCodeStyles(styles);
        }
      });
      return Status.OK_STATUS;
    });
    job.setSystem(true);
    job.schedule();
  }

  @Override
  public void backgroundChanged( ) {
    colorCode();
  }

  @Override
  public void lineOpened( int line ) {
    LocalFiles.open(file, line);
  }

  /**
   * @return <code>true</code> if a text would be lost without this object.
   */
  boolean hasUnsentText( ) {
    return threads.stream().anyMatch(LineThreadView::hasUnsentText)
        || newComments.values().stream().anyMatch(comment -> comment.editor.hasUnsentText());
  }

  /**
   * Comments that are being written are kept.
   *
   * @param newThreads Conversations of all files.
   */
  void update( List<CommentThread> newThreads ) {
    PullRequestDetails details = session.details().value();
    commentSupported = details != null && details.open() && !session.hasNewCommits();
    // GitHub only allows one unfinished review
    sendingNowSupported = details != null && !(session.isGitHub() && details.reviewStarted());
    view.setRedraw(false);
    try {
      view.setCommentsSupported(commentSupported);
      updateNotice(session.details().error() != null ? "Unable to load the comments: " + session.details().error()
          : session.hasNewCommits() ? PullRequestServer.NEW_COMMITS : "");
      updateThreads(newThreads.stream().filter(file::isSubjectOf).toList());
      newComments.values().forEach(this::updateEditor);
      updateLayout();
    }
    finally {
      view.setRedraw(true);
    }
  }

  private void updateNotice( String text ) {
    if (notice != null) {
      notice.dispose();
      notice = null;
    }
    if (!text.isEmpty()) {
      notice = Controls.label(view.getBlock(DiffView.TOP), text, SWT.WRAP, ( ) -> JFaceColors.getErrorText(view.getDisplay()));
      notice.moveAbove(null);
    }
  }

  private void updateThreads( List<CommentThread> newThreads ) {
    List<LineThreadView> oldViews = new ArrayList<>(threads);
    threads.clear();
    for (CommentThread thread : newThreads) {
      Composite block = view.getBlock(findRow(thread.anchor()));
      LineThreadView threadView = oldViews.stream().filter(other -> other.shows(thread)).findFirst().orElse(null);
      if (threadView == null) {
        threadView = new LineThreadView(block, session, this::finished);
      }
      else {
        oldViews.remove(threadView);
        if (threadView.getParent() != block) {
          threadView.setParent(block);
        }
      }
      threadView.setSendingNowSupported(sendingNowSupported);
      threadView.update(thread);
      threads.add(threadView);
    }
    for (LineThreadView threadView : oldViews) {
      if (threadView.hasUnsentText()) {
        threadView.setMissing();
        threads.add(threadView);
      }
      else {
        threadView.dispose();
      }
    }
    // Same order as on the server
    threads.forEach(threadView -> threadView.moveBelow(null));
  }

  /**
   * @return Row above the conversation or {@link DiffView#TOP} if the line is not part of the changes any more.
   */
  private int findRow( Anchor anchor ) {
    if (!anchor.outdated() && anchor.line() > 0) {
      for (int i = 0; i < diff.rows().size(); i++) {
        if (getLine(diff.rows().get(i), anchor.side()) == anchor.line()) {
          return i;
        }
      }
    }
    return DiffView.TOP;
  }

  private static int getLine( Row row, Side side ) {
    return side == Side.OLD ? row.oldLine() : row.newLine();
  }

  private void updateEditor( Draft comment ) {
    comment.editor.setAllowed(commentSupported);
    comment.editor.setSendingNowSupported(sendingNowSupported);
    comment.editor.moveBelow(null);
  }

  private void updateLayout( ) {
    view.removeEmptyBlocks();
    threads.forEach(FileChanges::updateSpace);
    newComments.values().forEach(comment -> updateSpace(comment.editor));
    view.setSelectedRows(newComments.values().stream().map(comment -> comment.rows).toList());
    view.layout(true, true);
  }

  private static void updateSpace( Composite control ) {
    control.setLayoutData(control.getParent().getChildren()[0] == control ? FIRST : NEXT);
  }

  @Override
  public void rowsSelected( Range rows ) {
    // The text is kept if the user selects other rows with the same end
    Draft comment = newComments.computeIfAbsent(rows.end(), row -> new Draft());
    comment.rows = rows;
    if (comment.editor == null) {
      comment.editor = new CommentEditor(view.getBlock(rows.end()), session, "", false,
          ( text, draft, result ) -> send(comment.rows, text, draft, result), ( ) -> close(comment));
      updateEditor(comment);
    }
    updateLayout();
    comment.editor.open();
  }

  private void close( Draft comment ) {
    newComments.values().remove(comment);
    comment.editor.releaseFocus();
    comment.editor.dispose();
    updateLayout();
  }

  private void send( Range rows, String text, boolean draft, Consumer<String> result ) {
    NewComment comment = new NewComment(createAnchor(rows), file.previousPath(), text, draft);
    String headCommit = session.details().value().headCommit();
    session.changeComment("Commenting on",
        ( server, login ) -> server.addComment(session.pullRequest(), headCommit, comment, login), !draft, error -> {
          result.accept(error);
          finished(error);
        });
  }

  /**
   * Unchanged lines at the start of a selection belong to the version of the last line.
   */
  private Anchor createAnchor( Range rows ) {
    Row first = diff.rows().get(rows.start());
    Row last = diff.rows().get(rows.end());
    Side side = last.type() == Type.REMOVED ? Side.OLD : Side.NEW;
    Side startSide = first.type() == Type.REMOVED ? Side.OLD : first.type() == Type.ADDED ? Side.NEW : side;
    return new Anchor(file.path(), startSide, getLine(first, startSide), side, getLine(last, side), false);
  }

  private void finished( String error ) {
    resultListener.accept(this, error);
  }

  /**
   * Scrolls to a conversation and marks it.
   */
  void showThread( String id ) {
    for (LineThreadView thread : threads) {
      boolean shown = thread.getThread().id().equals(id);
      thread.setHighlighted(shown);
      if (shown) {
        thread.setExpanded(true);
        view.layout(true, true);
        view.runAfterLayout(( ) -> {
          if (!thread.isDisposed()) {
            view.showInCenter(thread);
          }
        });
      }
    }
  }
}
