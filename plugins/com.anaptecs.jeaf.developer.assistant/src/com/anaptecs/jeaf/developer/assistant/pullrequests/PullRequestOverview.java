package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Consumer;

import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.PlatformUI;
import org.osgi.framework.FrameworkUtil;

import com.google.gson.JsonObject;

/**
 * Details of a pull request with buttons to review and merge it.
 */
final class PullRequestOverview extends Composite {
  /**
   * Setting with the width of the column with the status, missing until it is changed by the user.
   */
  static final String STATUS_WIDTH = "statusWidth";

  private final PullRequestSession session;

  private final Consumer<String> threadOpener;

  private final PageBrowser page;

  private Loaded<PullRequestDetails> shownDetails;

  /**
   * Token of the current page, see {@link PageScript}.
   */
  private String token = "";

  /**
   * @param threadOpener Receives the ID of the conversation that should be shown on tab Changes.
   */
  PullRequestOverview( Composite parent, PullRequestSession session, Consumer<String> threadOpener ) {
    super(parent, SWT.NONE);
    this.session = session;
    this.threadOpener = threadOpener;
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
          getStatusWidth(), token, colors));
    }
  }

  /**
   * @return Settings that are kept after a restart.
   */
  static IDialogSettings getSettings( ) {
    return PlatformUI.getDialogSettingsProvider(FrameworkUtil.getBundle(PullRequestOverview.class)).getDialogSettings();
  }

  private static int getStatusWidth( ) {
    return getSettings().get(STATUS_WIDTH) != null ? getSettings().getInt(STATUS_WIDTH) : 0;
  }

  private void receive( String address ) {
    JsonObject message = PageScript.parse(address, token);
    if (message != null) {
      switch (JsonClient.text(message, "action")) {
        // 0 for the default
        case "resize" -> getSettings().put(STATUS_WIDTH, message.get("width").getAsInt());
        // The browser is still busy with the address
        case "show" -> getDisplay().asyncExec(( ) -> threadOpener.accept(JsonClient.text(message, "thread")));
        default -> throw new IllegalArgumentException(message.toString());
      }
    }
  }

  @Override
  public boolean setFocus( ) {
    return page.setFocus();
  }
}
