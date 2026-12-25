package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;

import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;

/**
 * Description, comments and commits.
 */
final class DiscussionView extends Composite {
  private final PullRequestSession session;

  private final Consumer<String> threadOpener;

  private final Label noDescription;

  private final ServerText description;

  private final Composite commentsTitle;

  private final Composite threads;

  private final List<ThreadView> threadViews = new ArrayList<>();

  private final Composite commits;

  private List<Commit> shownCommits;

  /**
   * @param threadOpener Receives the ID of the conversation that should be shown on tab Changes.
   */
  DiscussionView( Composite parent, PullRequestSession session, Consumer<String> threadOpener ) {
    super(parent, SWT.NONE);
    OverviewColors.follow(this);
    this.session = session;
    this.threadOpener = threadOpener;
    setLayout(new ColumnLayout(0, 0));
    addListener(SWT.MouseDown, event -> ScrolledColumn.of(this).setFocus());
    OverviewControls.title(this, "Description", -1);
    noDescription = OverviewControls.muted(this, "No description", SWT.NONE);
    noDescription.setLayoutData(new Item(0.62, 0));
    description = new ServerText(this, session);
    description.getControl().setLayoutData(new Item(0.62, 0));
    commentsTitle = OverviewControls.composite(this, new ColumnLayout(0, 0));
    commentsTitle.setLayoutData(new Item(1.85, 0));
    threads = OverviewControls.composite(this, new ColumnLayout(0, 0));
    commits = OverviewControls.composite(this, new ColumnLayout(0, 0));
    commits.setLayoutData(new Item(1.85, 0));
  }

  void update( PullRequestDetails details ) {
    boolean described = !details.description().markdown().isBlank();
    noDescription.setVisible(!described);
    description.getControl().setVisible(described);
    description.show(details.description());
    updateThreads(details.threads());
    if (!Objects.equals(shownCommits, details.commits())) {
      shownCommits = details.commits();
      OverviewControls.clear(commits);
      OverviewControls.title(commits, "Commits", shownCommits.size());
      addCommits();
    }
  }

  private void updateThreads( List<CommentThread> newThreads ) {
    OverviewControls.clear(commentsTitle);
    OverviewControls.title(commentsTitle, "Comments", newThreads.stream().mapToInt(thread -> thread.comments().size()).sum());
    List<ThreadView> oldViews = new ArrayList<>(threadViews);
    threadViews.clear();
    for (CommentThread thread : newThreads) {
      ThreadView view = oldViews.stream().filter(other -> other.shows(thread)).findFirst().orElse(null);
      if (view == null) {
        view = new ThreadView(threads, session, threadOpener);
        view.setLayoutData(new Item(0.77, 0));
      }
      else {
        oldViews.remove(view);
      }
      view.update(thread);
      threadViews.add(view);
    }
    for (ThreadView view : oldViews) {
      if (view.getEditedComment() != null) {
        view.setMissing();
        threadViews.add(view);
      }
      else {
        view.dispose();
      }
    }
    Control previous = null;
    for (ThreadView view : threadViews) {
      if (previous == null) {
        view.moveAbove(null);
      }
      else {
        view.moveBelow(previous);
      }
      previous = view;
    }
  }

  private void addCommits( ) {
    Composite table = OverviewControls.table(commits, 4);
    table.setLayoutData(new Item(0.46, 0));
    for (Commit commit : shownCommits) {
      OverviewControls.codeLink(table, commit.id(), commit.url());
      OverviewControls.label(table, commit.message(), SWT.WRAP);
      OverviewControls.label(table, commit.author(), SWT.NONE);
      OverviewControls.muted(table, PullRequestPage.DATE.format(commit.created()), SWT.NONE);
    }
  }

  /**
   * @return Comment that is being changed or <code>null</code>.
   */
  CommentView getEditedComment( ) {
    return threadViews.stream().map(ThreadView::getEditedComment).filter(Objects::nonNull).findFirst().orElse(null);
  }
}
