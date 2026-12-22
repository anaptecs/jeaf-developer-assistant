package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.browser.LocationListener;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.Colors;

/**
 * Details of a pull request with actions to review and merge it.
 */
final class PullRequestOverview extends Composite {
  private static final int COMMENT_LINES = 6;

  private final PullRequest pullRequest;

  private final PullRequestLoader loader;

  private final Runnable changeListener;

  private final IAction approve = createAction("Approve", ( ) -> review("Approving", ReviewAction.APPROVE, ""));

  private final IAction requestChanges = createAction("Request Changes...", this::requestChanges);

  private final IAction withdraw =
      createAction("Withdraw Review", ( ) -> review("Withdrawing review of", ReviewAction.WITHDRAW, ""));

  private final IAction merge = createAction("Merge...", this::merge);

  private final IAction refresh = createAction("Refresh", ( ) -> run("Loading", ( ) -> {
  }, false));

  private final Composite content;

  private final Text message;

  /**
   * <code>null</code> if there is no browser.
   */
  private final Browser browser;

  private String browserError;

  private Loaded<PullRequestDetails> details;

  /**
   * Source branch when the pull request was opened. Tab Changes is not updated if there are new commits.
   */
  private String openedCommit;

  /**
   * @param changeListener Called after the pull request may have been changed.
   */
  PullRequestOverview( Composite parent, PullRequest pullRequest, PullRequestLoader loader,
      Loaded<PullRequestDetails> details, Runnable changeListener ) {
    super(parent, SWT.NONE);
    this.pullRequest = pullRequest;
    this.loader = loader;
    this.changeListener = changeListener;
    GridLayoutFactory.fillDefaults().spacing(0, 0).applyTo(this);

    if (pullRequest.repository().serverType() == ServerType.BITBUCKET_DATA_CENTER) {
      // Bitbucket doesn't need a comment
      requestChanges.setText("Request Changes");
    }
    refresh.setToolTipText("Load the details again");
    refresh.setImageDescriptor(ResourceLocator
        .imageDescriptorFromBundle(PullRequestsView.PLUGIN_ID, "icons/refresh.png").orElseThrow());
    ToolBarManager toolBar = new ToolBarManager(SWT.FLAT);
    List.of(approve, requestChanges, withdraw, merge, refresh).forEach(toolBar::add);
    GridDataFactory.fillDefaults().grab(true, false).indent(4, 2).applyTo(toolBar.createControl(this));
    GridDataFactory.fillDefaults().grab(true, false).applyTo(new Label(this, SWT.SEPARATOR | SWT.HORIZONTAL));

    content = new Composite(this, SWT.NONE);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(content);
    content.setLayout(new StackLayout());
    message = new Text(content, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP);
    browser = createBrowser();
    show(details);
  }

  private Browser createBrowser( ) {
    Browser newBrowser;
    try {
      newBrowser = new Browser(content, SWT.NONE);
    }
    catch (SWTError e) {
      // e.g. WebKit is not installed on Linux
      browserError = e.getMessage();
      return null;
    }
    newBrowser.setJavascriptEnabled(false);
    newBrowser.addLocationListener(LocationListener.changingAdapter(event -> {
      if (!event.location.startsWith("about:")) {
        event.doit = false;
        WebLinks.open(event.location, getShell());
      }
    }));
    return newBrowser;
  }

  private void show( Loaded<PullRequestDetails> newDetails ) {
    details = newDetails;
    if (openedCommit == null && details.error() == null) {
      openedCommit = details.value().headCommit();
    }
    updateActions(true);
    if (details.error() != null) {
      showMessage("Unable to load the details: " + details.error());
    }
    else if (browser == null) {
      showMessage("Unable to show the details: " + browserError);
    }
    else {
      setTopControl(browser);
      // The theme sets the colors of new controls before the next event is processed
      getDisplay().asyncExec(( ) -> {
        if (!browser.isDisposed() && details == newDetails) {
          browser.setText(PullRequestPage.create(pullRequest, details.value(), hasNewCommits(),
              new Colors(css(browser.getBackground()), css(browser.getForeground()),
                  css(JFaceColors.getHyperlinkText(getDisplay())))),
              false);
        }
      });
    }
  }

  private boolean hasNewCommits( ) {
    return details.error() == null && !details.value().headCommit().equals(openedCommit);
  }

  private void showMessage( String text ) {
    message.setText(text);
    setTopControl(message);
  }

  private void setTopControl( Control control ) {
    ((StackLayout) content.getLayout()).topControl = control;
    content.layout();
  }

  private static String css( Color color ) {
    return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
  }

  /**
   * @param idle <code>false</code> while the pull request is changed or loaded.
   */
  private void updateActions( boolean idle ) {
    PullRequestDetails current = details.value();
    boolean changeable = idle && current != null && current.open();
    boolean reviewable = changeable && !pullRequest.createdByMe() && !hasNewCommits();
    ReviewStatus myReview = current == null ? null : current.myReview();
    approve.setEnabled(reviewable && myReview != ReviewStatus.APPROVED);
    requestChanges.setEnabled(reviewable && myReview != ReviewStatus.CHANGES_REQUESTED);
    withdraw.setEnabled(changeable && myReview != null);
    merge.setEnabled(changeable && !hasNewCommits() && current.mergeability().state() == MergeState.MERGEABLE
        && current.mergeOptions() != null && !current.mergeOptions().methods().isEmpty());
    refresh.setEnabled(idle);

    String obstacle = pullRequest.createdByMe() ? "You can't review your own pull request"
        : hasNewCommits() ? PullRequestServer.NEW_COMMITS : null;
    approve.setToolTipText(obstacle != null ? obstacle : "Approve the pull request");
    requestChanges.setToolTipText(obstacle != null ? obstacle : "Request changes before the merge");
    withdraw.setToolTipText("Withdraw your approval or requested changes");
    merge.setToolTipText(hasNewCommits() ? PullRequestServer.NEW_COMMITS
        : current != null && current.mergeability().state() != MergeState.MERGEABLE ? current.mergeability().state().label
            : "Merge the pull request");
  }

  private void requestChanges( ) {
    if (pullRequest.repository().serverType() == ServerType.BITBUCKET_DATA_CENTER) {
      review("Requesting changes of", ReviewAction.REQUEST_CHANGES, "");
      return;
    }
    InputDialog dialog = new InputDialog(getShell(), "Request Changes", "Comment for the author:", "",
        text -> text.isBlank() ? "" : null) {
      @Override
      protected int getInputTextStyle( ) {
        return SWT.MULTI | SWT.BORDER | SWT.V_SCROLL | SWT.WRAP;
      }

      @Override
      protected Control createDialogArea( Composite parent ) {
        Control area = super.createDialogArea(parent);
        GridData layoutData = (GridData) getText().getLayoutData();
        layoutData.heightHint = COMMENT_LINES * getText().getLineHeight();
        return area;
      }
    };
    if (dialog.open() == Window.OK) {
      review("Requesting changes of", ReviewAction.REQUEST_CHANGES, dialog.getValue().strip());
    }
  }

  private void review( String name, ReviewAction action, String comment ) {
    String headCommit = details.value().headCommit();
    run(name, ( ) -> loader.review(pullRequest, headCommit, action, comment), true);
  }

  private void merge( ) {
    PullRequestDetails current = details.value();
    MergeDialog dialog =
        new MergeDialog(getShell(), pullRequest, current.mergeOptions(), current.mergeability().reasons());
    if (dialog.open() == Window.OK) {
      run("Merging", ( ) -> loader.merge(pullRequest, current.headCommit(), dialog.getRequest()), true);
    }
  }

  private void run( String name, PullRequestActionJob.Action action, boolean change ) {
    updateActions(false);
    new PullRequestActionJob(name + " pull request #" + pullRequest.number(), pullRequest, loader, action,
        newDetails -> {
          // Editor may be closed in the meantime
          if (!isDisposed()) {
            show(newDetails);
          }
          if (change) {
            changeListener.run();
          }
        }).schedule();
  }

  private static IAction createAction( String text, Runnable task ) {
    return new Action(text) {
      @Override
      public void run( ) {
        task.run();
      }
    };
  }

  @Override
  public boolean setFocus( ) {
    return ((StackLayout) content.getLayout()).topControl.setFocus();
  }
}
