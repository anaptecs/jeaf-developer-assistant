package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.ControlListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.ToolBar;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;

/**
 * Title of a pull request with buttons to review and merge it.
 */
final class PullRequestTitleBar extends Composite {
  private static final int COMMENT_LINES = 6;

  private static final int MIN_TITLE_WIDTH = 300;

  private final PullRequestSession session;

  private final IAction sendComments =
      createAction("Send Comments", "send_comments", ( ) -> review("Sending comments of", ReviewAction.COMMENT, ""));

  private final IAction approve = createAction("Approve", "approve", ( ) -> review("Approving", ReviewAction.APPROVE, ""));

  private final IAction requestChanges = createAction("Request Changes...", "request_changes", this::requestChanges);

  private final IAction withdraw =
      createAction("Withdraw Review", "withdraw", ( ) -> review("Withdrawing review of", ReviewAction.WITHDRAW, ""));

  private final IAction merge = createAction("Merge...", "merge", this::merge);

  private final IAction refresh;

  private final GridLayout layout;

  private final ToolBar toolBar;

  PullRequestTitleBar( Composite parent, PullRequestSession session ) {
    super(parent, SWT.NONE);
    this.session = session;
    refresh = createAction("Refresh", "refresh", session::refresh);
    refresh.setToolTipText("Load the details again");
    if (!session.isGitHub()) {
      // Bitbucket doesn't need a comment
      requestChanges.setText("Request Changes");
    }
    layout = GridLayoutFactory.fillDefaults().margins(16, 6).spacing(16, 4).create();
    setLayout(layout);
    Label title = new Label(this, SWT.WRAP);
    title.setFont(JFaceResources.getHeaderFont());
    // & would be a mnemonic
    title.setText((session.pullRequest().title() + " #" + session.pullRequest().number()).replace("&", "&&"));
    GridDataFactory.fillDefaults().align(SWT.FILL, SWT.CENTER).grab(true, false).applyTo(title);
    toolBar = createToolBar();
    // Texts are gray by default on macOS
    toolBar.setForeground(title.getForeground());
    GridDataFactory.fillDefaults().align(SWT.BEGINNING, SWT.CENTER).applyTo(toolBar);
    addControlListener(ControlListener.controlResizedAdapter(event -> updateLayout()));
    session.addListener(this::updateButtons);
    updateButtons();
  }

  private ToolBar createToolBar( ) {
    ToolBarManager manager = new ToolBarManager(SWT.FLAT | SWT.RIGHT);
    for (IAction action : List.of(approve, requestChanges, sendComments, withdraw, merge, refresh)) {
      ActionContributionItem item = new ActionContributionItem(action);
      item.setMode(ActionContributionItem.MODE_FORCE_TEXT);
      manager.add(item);
    }
    addDisposeListener(event -> manager.dispose());
    return manager.createControl(this);
  }

  /**
   * Buttons are shown below the title if there is not enough space.
   */
  private void updateLayout( ) {
    int columns = getSize().x >= toolBar.computeSize(SWT.DEFAULT, SWT.DEFAULT).x + MIN_TITLE_WIDTH ? 2 : 1;
    if (columns != layout.numColumns) {
      layout.numColumns = columns;
      getDisplay().asyncExec(( ) -> {
        if (!isDisposed()) {
          getParent().layout();
          layout();
        }
      });
    }
  }

  private void updateButtons( ) {
    PullRequest pullRequest = session.pullRequest();
    PullRequestDetails current = session.details().value();
    boolean newCommits = session.hasNewCommits();
    boolean changeable = session.isIdle() && current != null && current.open();
    boolean reviewable = changeable && !pullRequest.createdByMe() && !newCommits;
    ReviewStatus myReview = current == null ? null : current.myReview();
    // Collected comments can also be sent with the same decision
    boolean drafts = current != null && current.reviewStarted();
    approve.setEnabled(reviewable && (myReview != ReviewStatus.APPROVED || drafts));
    requestChanges.setEnabled(reviewable && (myReview != ReviewStatus.CHANGES_REQUESTED || drafts));
    sendComments.setEnabled(session.isIdle() && drafts);
    withdraw.setEnabled(changeable && myReview != null);
    merge.setEnabled(changeable && !newCommits && current.mergeability().state() == MergeState.MERGEABLE
        && current.mergeOptions() != null && !current.mergeOptions().methods().isEmpty());
    refresh.setEnabled(session.isIdle());

    String obstacle = pullRequest.createdByMe() ? "You can't review your own pull request"
        : newCommits ? PullRequestServer.NEW_COMMITS : null;
    String withDrafts = drafts ? " and send your collected comments (" + current.drafts() + ")" : "";
    approve.setToolTipText(obstacle != null ? obstacle : "Approve the pull request" + withDrafts);
    requestChanges.setToolTipText(obstacle != null ? obstacle : "Request changes before the merge" + withDrafts);
    sendComments.setToolTipText(drafts
        ? "Send your collected comments (" + current.drafts() + ") without approving or requesting changes"
        : "There are no collected comments");
    withdraw.setToolTipText("Withdraw your approval or requested changes");
    merge.setToolTipText(newCommits ? PullRequestServer.NEW_COMMITS
        : current != null && current.mergeability().state() != MergeState.MERGEABLE ? current.mergeability().state().label
            : "Merge the pull request");
  }

  private void requestChanges( ) {
    if (!session.isGitHub()) {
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
    PullRequestDetails current = session.details().value();
    session.change(name, ( server, login ) -> server.review(session.pullRequest(), current.headCommit(), action, comment,
        current.reviewStarted(), login));
  }

  private void merge( ) {
    PullRequestDetails current = session.details().value();
    MergeDialog dialog =
        new MergeDialog(getShell(), session.pullRequest(), current.mergeOptions(), current.mergeWarnings());
    if (dialog.open() == Window.OK) {
      session.change("Merging", ( server, login ) -> server.merge(session.pullRequest(), current.headCommit(),
          dialog.getRequest(), login));
    }
  }

  private static IAction createAction( String text, String icon, Runnable task ) {
    ImageDescriptor image = ResourceLocator
        .imageDescriptorFromBundle(PullRequestsView.PLUGIN_ID, "icons/" + icon + ".png").orElseThrow();
    return new Action(text, image) {
      @Override
      public void run( ) {
        task.run();
      }
    };
  }
}
