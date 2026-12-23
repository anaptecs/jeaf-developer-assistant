package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.layout.PixelConverter;
import org.eclipse.jface.preference.JFacePreferences;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.ToolBar;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;

/**
 * Part of the editor above the tabs: title, buttons to review and merge the pull request, branches and problems.
 */
final class PullRequestHeader extends Composite {
  private static final int COMMENT_LINES = 6;

  private final PullRequestSession session;

  private final IAction sendComments =
      createAction("Send Comments", "send_comments", ( ) -> review("Sending comments of", ReviewAction.COMMENT, ""));

  private final IAction approve = createAction("Approve", "approve", ( ) -> review("Approving", ReviewAction.APPROVE, ""));

  private final IAction requestChanges = createAction("Request Changes...",
      "org.eclipse.ltk.ui.refactoring", "icons/full/obj16/text_edit.png", this::requestChanges);

  private final IAction withdraw =
      createAction("Withdraw Review", "withdraw", ( ) -> review("Withdrawing review of", ReviewAction.WITHDRAW, ""));

  private final IAction merge = createAction("Merge...", "merge", this::merge);

  private final IAction refresh;

  /**
   * Only visible if there are problems.
   */
  private final Label problems;

  PullRequestHeader( Composite parent, PullRequestSession session ) {
    super(parent, SWT.NONE);
    this.session = session;
    refresh = createAction("Refresh", "refresh", session::refresh);
    refresh.setToolTipText("Load the details again");
    if (!session.isGitHub()) {
      // Bitbucket doesn't need a comment
      requestChanges.setText("Request Changes");
    }
    int line = new PixelConverter(this).convertHeightInCharsToPixels(1);
    GridLayoutFactory.fillDefaults().numColumns(2).margins(line, line).spacing(line, line / 2).applyTo(this);
    Label title = new Label(this, SWT.WRAP);
    title.setFont(JFaceResources.getHeaderFont());
    title.setText(escape(session.pullRequest().title() + " #" + session.pullRequest().number()));
    GridDataFactory.fillDefaults().align(SWT.FILL, SWT.CENTER).grab(true, false).applyTo(title);
    GridDataFactory.fillDefaults().align(SWT.END, SWT.BEGINNING).applyTo(createToolBar());
    createBranches();
    createDates();
    problems = new Label(this, SWT.WRAP);
    problems.setForeground(JFaceColors.getErrorText(getDisplay()));
    GridDataFactory.fillDefaults().grab(true, false).span(2, 1).applyTo(problems);
    session.addListener(this::updateHeader);
    updateHeader();
  }

  private void createBranches( ) {
    PullRequest pullRequest = session.pullRequest();
    Link branches = new Link(this, SWT.WRAP);
    branches.setText("<a>#" + pullRequest.number() + "</a> " + (pullRequest.draft() ? "(Draft) " : "")
        + escape(pullRequest.repository().fullName() + ": " + pullRequest.sourceBranch() + " \u2192 "
            + pullRequest.targetBranch()));
    branches.setToolTipText("Open the pull request in the browser");
    branches.addSelectionListener(
        SelectionListener.widgetSelectedAdapter(event -> WebLinks.open(pullRequest.webURL(), getShell())));
    GridDataFactory.fillDefaults().grab(true, false).span(2, 1).applyTo(branches);
  }

  private void createDates( ) {
    PullRequest pullRequest = session.pullRequest();
    Label dates = new Label(this, SWT.WRAP);
    dates.setText(escape("Created by " + pullRequest.author() + " on " + PullRequestPage.DATE.format(pullRequest.created())
        + ", updated on " + PullRequestPage.DATE.format(pullRequest.updated())));
    dates.setForeground(JFaceResources.getColorRegistry().get(JFacePreferences.QUALIFIER_COLOR));
    GridDataFactory.fillDefaults().grab(true, false).span(2, 1).applyTo(dates);
  }

  /**
   * & would be a mnemonic.
   */
  private static String escape( String text ) {
    return text.replace("&", "&&");
  }

  private void updateHeader( ) {
    updateButtons();
    List<String> messages = new ArrayList<>();
    if (session.hasNewCommits()) {
      messages.add(PullRequestServer.NEW_COMMITS);
    }
    if (session.details().value() != null) {
      messages.addAll(session.details().value().problems());
    }
    problems.setText(escape(String.join("\n", messages)));
    problems.setVisible(!messages.isEmpty());
    ((GridData) problems.getLayoutData()).exclude = messages.isEmpty();
    problems.requestLayout();
  }

  private ToolBar createToolBar( ) {
    ToolBarManager manager = new ToolBarManager(SWT.FLAT);
    for (IAction action : List.of(approve, requestChanges, sendComments, withdraw)) {
      manager.add(action);
    }
    manager.add(new Separator());
    manager.add(merge);
    manager.add(new Separator());
    manager.add(refresh);
    addDisposeListener(event -> manager.dispose());
    return manager.createControl(this);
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
    return createAction(text, PullRequestsView.PLUGIN_ID, "icons/" + icon + ".png", task);
  }

  private static IAction createAction( String text, String plugin, String icon, Runnable task ) {
    ImageDescriptor image = ResourceLocator.imageDescriptorFromBundle(plugin, icon).orElseThrow();
    return new Action(text, image) {
      @Override
      public void run( ) {
        task.run();
      }
    };
  }
}
