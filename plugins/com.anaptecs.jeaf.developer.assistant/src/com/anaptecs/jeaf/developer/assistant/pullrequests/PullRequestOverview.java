package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Consumer;

import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.swt.SWT;
import org.eclipse.swt.browser.ProgressListener;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.ui.PlatformUI;
import org.osgi.framework.FrameworkUtil;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.EarlierBuilds;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

/**
 * Details of a pull request.
 */
final class PullRequestOverview extends Composite {
  /**
   * Setting with the width of the column with the status, missing until it is changed by the user.
   */
  static final String STATUS_WIDTH = "statusWidth";

  private static final Gson GSON = new Gson();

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
    setLayout(new FillLayout());
    page = new PageBrowser(this, this::receive);
    if (page.getBrowser() != null) {
      page.getBrowser().addProgressListener(ProgressListener.completedAdapter(event -> updateMergeStatus()));
    }
    session.addListener(this::updatePage);
    updatePage();
  }

  private void updatePage( ) {
    Loaded<PullRequestDetails> details = session.details();
    if (details == shownDetails) {
      return;
    }
    boolean samePage = shownDetails != null && shownDetails.value() != null && details.value() != null
        && shownDetails.value().hasSameContent(details.value());
    shownDetails = details;
    if (samePage) {
      // Keeps the scroll position
      updateMergeStatus();
    }
    else if (details.isLoading()) {
      page.showMessage("Loading details...");
    }
    else if (details.error() != null) {
      page.showMessage("Unable to load the details: " + details.error());
    }
    else {
      token = PageScript.createToken();
      page.showPage(
          theme -> PullRequestPage.create(session.pullRequest(), details.value(), getStatusWidth(), token, theme));
    }
  }

  /**
   * Also called after the page was loaded, because the merge state may be known earlier.
   */
  private void updateMergeStatus( ) {
    if (shownDetails != null && shownDetails.value() != null && page.getBrowser() != null) {
      execute("document.getElementById('merge').innerHTML = "
          + GSON.toJson(PullRequestPage.createMergeStatus(shownDetails.value().mergeability())));
    }
  }

  /**
   * Executes a script if the current page is already loaded.
   */
  private void execute( String script ) {
    page.getBrowser().execute("if (typeof TOKEN !== 'undefined' && TOKEN === '" + token + "') " + script + ";");
  }

  private void loadEarlierBuilds( ) {
    PullRequestDetails details = shownDetails.value();
    String requestingPage = token;
    session.loadBuilds(details.unloadedBuilds().keySet(), loaded -> {
      if (token.equals(requestingPage)) {
        EarlierBuilds builds = PullRequestPage.createEarlierBuilds(details, loaded);
        execute("showEarlierBuilds(" + GSON.toJson(builds.title()) + ", " + GSON.toJson(builds.content()) + ")");
      }
    });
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
        case "builds" -> loadEarlierBuilds();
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
