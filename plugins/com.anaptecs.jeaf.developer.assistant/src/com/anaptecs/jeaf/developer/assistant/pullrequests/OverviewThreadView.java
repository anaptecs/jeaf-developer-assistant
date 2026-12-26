package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Consumer;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.ui.forms.widgets.Hyperlink;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;

/**
 * Conversation with a link to the commented lines.
 */
final class OverviewThreadView extends ThreadView {
  private final Consumer<String> threadOpener;

  /**
   * @param threadOpener Receives the ID of the conversation that should be shown on tab Changes.
   */
  OverviewThreadView( Composite parent, PullRequestSession session, Consumer<String> threadOpener ) {
    super(parent, session, 3);
    this.threadOpener = threadOpener;
  }

  @Override
  void createHeader( Composite header, CommentThread thread ) {
    Anchor anchor = thread.anchor();
    if (anchor != null) {
      Hyperlink link = Controls.link(header, anchor.fileName() + (anchor.line() > 0 ? ":" + anchor.lines() : ""), SWT.WRAP,
          ( ) -> threadOpener.accept(thread.id()));
      link.setToolTipText(anchor.path().replace("&", "&&"));
      Controls.muted(header, anchor.folder() + (anchor.outdated() ? " (outdated)" : ""), SWT.WRAP);
    }
    if (thread.resolved()) {
      addResolved(header);
    }
  }
}
