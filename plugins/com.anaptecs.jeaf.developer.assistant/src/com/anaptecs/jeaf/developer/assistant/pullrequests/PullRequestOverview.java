package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;

/**
 * Details of a pull request.
 */
final class PullRequestOverview extends Composite {
  private final PullRequestSession session;

  private final PageBrowser page;

  private Loaded<PullRequestDetails> shownDetails;

  PullRequestOverview( Composite parent, PullRequestSession session ) {
    super(parent, SWT.NONE);
    this.session = session;
    setLayout(new FillLayout());
    page = new PageBrowser(this, null);
    session.addListener(this::updatePage);
    updatePage();
  }

  private void updatePage( ) {
    Loaded<PullRequestDetails> details = session.details();
    if (details == shownDetails) {
      return;
    }
    shownDetails = details;
    if (details.error() != null) {
      page.showMessage("Unable to load the details: " + details.error());
    }
    else {
      page.showPage(colors -> PullRequestPage.create(session.pullRequest(), details.value(), session.hasNewCommits(),
          colors));
    }
  }

  @Override
  public boolean setFocus( ) {
    return page.setFocus();
  }
}
