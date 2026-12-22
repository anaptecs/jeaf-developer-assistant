package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;

import com.google.gson.JsonObject;

/**
 * Details of a pull request with buttons to review and merge it.
 */
final class PullRequestOverview extends Composite {
  private final PullRequestSession session;

  private final PageBrowser page;

  private Loaded<PullRequestDetails> shownDetails;

  /**
   * Token of the current page, see {@link PageScript}.
   */
  private String token = "";

  /**
   * Width of the column with the status that was set by the user or 0.
   */
  private int statusWidth;

  PullRequestOverview( Composite parent, PullRequestSession session ) {
    super(parent, SWT.NONE);
    this.session = session;
    GridLayoutFactory.fillDefaults().spacing(0, 0).applyTo(this);
    GridDataFactory.fillDefaults().grab(true, false).applyTo(new PullRequestTitleBar(this, session));
    GridDataFactory.fillDefaults().grab(true, false).applyTo(new Label(this, SWT.SEPARATOR | SWT.HORIZONTAL));
    page = new PageBrowser(this, this::receive);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(page);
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
      token = PageScript.createToken();
      page.showPage(colors -> PullRequestPage.create(session.pullRequest(), details.value(), session.hasNewCommits(),
          statusWidth, token, colors));
    }
  }

  private void receive( String address ) {
    JsonObject message = PageScript.parse(address, token);
    if (message != null) {
      statusWidth = message.get("width").getAsInt();
    }
  }

  @Override
  public boolean setFocus( ) {
    return page.setFocus();
  }
}
