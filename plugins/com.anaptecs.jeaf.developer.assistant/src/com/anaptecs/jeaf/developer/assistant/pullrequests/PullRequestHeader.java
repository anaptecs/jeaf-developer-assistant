package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.action.ToolBarManager;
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
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.events.MouseListener;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.RowLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.forms.events.IHyperlinkListener;
import org.eclipse.ui.forms.widgets.Hyperlink;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;

/**
 * Part of the editor above the tabs: title, buttons to review and merge the pull request, branches and problems.
 */
final class PullRequestHeader extends Composite {
  private final PullRequestSession session;

  private final Consumer<String> clipboard;

  private final IAction submitReview = createAction("Submit Review", "submit_review", this::submitReview);

  private final IAction withdraw = createAction("Withdraw Review", "withdraw", this::withdraw);

  private final IAction merge = createAction("Merge...", "merge", this::merge);

  private final IAction refresh;

  /**
   * Only visible if there are problems.
   */
  private final Label problems;

  /**
   * Kept after an error, so that it doesn't have to be written again.
   */
  private String unsentComment = "";

  PullRequestHeader( Composite parent, PullRequestSession session ) {
    this(parent, session, PullRequestHeader::copyToClipboard);
  }

  /**
   * @param clipboard Receives copied texts.
   */
  PullRequestHeader( Composite parent, PullRequestSession session, Consumer<String> clipboard ) {
    super(parent, SWT.NONE);
    this.session = session;
    this.clipboard = clipboard;
    refresh = createAction("Refresh", "refresh", session::refresh);
    refresh.setToolTipText("Load the details again");
    Control title = createTitle();
    GridDataFactory.fillDefaults().align(SWT.FILL, SWT.CENTER).grab(true, false).applyTo(title);
    GridDataFactory.fillDefaults().align(SWT.END, SWT.BEGINNING).applyTo(createToolBar());
    createBranches();
    createDates();
    problems = new Label(this, SWT.WRAP);
    problems.setForeground(JFaceColors.getErrorText(getDisplay()));
    GridDataFactory.fillDefaults().grab(true, false).span(2, 1).applyTo(problems);
    EclipseFonts.follow(this, JFaceResources.DIALOG_FONT, font -> {
      Stream.of(getChildren()).filter(control -> control != title).forEach(control -> control.setFont(font));
      int line = new PixelConverter(font).convertHeightInCharsToPixels(1);
      GridLayoutFactory.fillDefaults().numColumns(2).margins(line, line).spacing(line, line / 2).applyTo(this);
      requestLayout();
    });
    session.addListener(this::updateHeader);
    updateHeader();
  }

  private Control createTitle( ) {
    PullRequest pullRequest = session.pullRequest();
    Composite row = new Composite(this, SWT.NONE);
    // The link of SWT is always underlined
    Hyperlink number = new Hyperlink(row, SWT.NONE) {
      {
        // Same height as the title
        marginHeight = 0;
      }
    };
    number.setText("#" + pullRequest.number());
    number.setToolTipText("Open the pull request in the browser");
    number.setForeground(JFaceColors.getHyperlinkText(getDisplay()));
    number.setCursor(getDisplay().getSystemCursor(SWT.CURSOR_HAND));
    number.addHyperlinkListener(
        IHyperlinkListener.linkActivatedAdapter(event -> WebLinks.open(pullRequest.webURL(), getShell())));
    GridDataFactory.fillDefaults().align(SWT.BEGINNING, SWT.BEGINNING).applyTo(number);
    Label title = new Label(row, SWT.WRAP);
    title.setText(escape(pullRequest.title()));
    GridDataFactory.fillDefaults().align(SWT.FILL, SWT.BEGINNING).grab(true, false).applyTo(title);
    EclipseFonts.follow(row, JFaceResources.HEADER_FONT, font -> {
      Font bold = JFaceResources.getFontRegistry().getBold(JFaceResources.HEADER_FONT);
      number.setFont(bold);
      title.setFont(bold);
      // Together with the margins of the controls as wide as a space
      int space = textWidth(title, " ") - (margins(number, number.getText()) + margins(title, pullRequest.title())) / 2;
      GridLayoutFactory.fillDefaults().numColumns(2).spacing(Math.max(0, space), 0).applyTo(row);
      row.requestLayout();
    });
    return row;
  }

  /**
   * @return Width of the left and right margin.
   */
  private static int margins( Control control, String text ) {
    return control.computeSize(SWT.DEFAULT, SWT.DEFAULT).x - textWidth(control, text);
  }

  private static int textWidth( Control control, String text ) {
    GC gc = new GC(control);
    int width = gc.textExtent(text).x;
    gc.dispose();
    return width;
  }

  private void createBranches( ) {
    PullRequest pullRequest = session.pullRequest();
    Composite row = new Composite(this, SWT.NONE);
    GridDataFactory.fillDefaults().grab(true, false).span(2, 1).applyTo(row);
    if (pullRequest.draft()) {
      new Badge(row, "Draft", true);
    }
    Label repository = new Label(row, SWT.NONE);
    repository.setText(escape(pullRequest.repository().fullName() + ":"));
    copyOnClick(repository, pullRequest.repository().cloneURL());
    Badge source = createBranch(row, pullRequest.sourceBranch());
    new Label(row, SWT.NONE).setText("\u2192");
    Badge target = createBranch(row, pullRequest.targetBranch());
    EclipseFonts.follow(row, JFaceResources.DIALOG_FONT, font -> {
      Stream.of(row.getChildren()).filter(control -> control != source && control != target)
          .forEach(control -> control.setFont(font));
      repository.setFont(JFaceResources.getFontRegistry().getBold(JFaceResources.DIALOG_FONT));
      RowLayout layout = new RowLayout();
      layout.center = true;
      layout.marginLeft = layout.marginTop = layout.marginRight = layout.marginBottom = 0;
      layout.spacing = new PixelConverter(font).convertWidthInCharsToPixels(1);
      row.setLayout(layout);
      row.requestLayout();
    });
    EclipseFonts.follow(row, JFaceResources.TEXT_FONT, font -> {
      source.setFont(font);
      target.setFont(font);
      row.requestLayout();
    });
  }

  private Badge createBranch( Composite parent, String branch ) {
    Badge badge = new Badge(parent, branch, false);
    copyOnClick(badge, branch);
    return badge;
  }

  private void copyOnClick( Control control, String text ) {
    control.setToolTipText("Click to copy " + escape(text));
    control.setCursor(getDisplay().getSystemCursor(SWT.CURSOR_HAND));
    control.addMouseListener(MouseListener.mouseUpAdapter(event -> {
      if (event.button == 1) {
        clipboard.accept(text);
      }
    }));
  }

  private static void copyToClipboard( String text ) {
    Clipboard clipboard = new Clipboard(PlatformUI.getWorkbench().getDisplay());
    clipboard.setContents(new Object[] { text }, new Transfer[] { TextTransfer.getInstance() });
    clipboard.dispose();
  }

  private void createDates( ) {
    PullRequest pullRequest = session.pullRequest();
    Composite row = new Composite(this, SWT.NONE);
    GridDataFactory.fillDefaults().grab(true, false).span(2, 1).applyTo(row);
    Label created = new Label(row, SWT.NONE);
    created.setText("Created by");
    new UserPicture(row, new User(pullRequest.author(), pullRequest.authorPicture()));
    Label dates = new Label(row, SWT.WRAP);
    dates.setText(escape(pullRequest.author() + " on " + Controls.DATE.format(pullRequest.created())
        + ", updated on " + Controls.DATE.format(pullRequest.updated())));
    GridDataFactory.fillDefaults().align(SWT.FILL, SWT.CENTER).grab(true, false).applyTo(dates);
    EclipseFonts.follow(row, JFaceResources.DIALOG_FONT, font -> {
      for (Label label : List.of(created, dates)) {
        label.setForeground(JFaceResources.getColorRegistry().get(JFacePreferences.QUALIFIER_COLOR));
        label.setFont(font);
      }
      // Together with the margins of the labels as wide as a space
      int space = new PixelConverter(font).convertWidthInCharsToPixels(1) / 2;
      GridLayoutFactory.fillDefaults().numColumns(3).spacing(space, 0).applyTo(row);
      row.requestLayout();
    });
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
    // Text next to the icon
    ToolBarManager manager = new ToolBarManager(SWT.FLAT | SWT.RIGHT);
    ActionContributionItem submitItem = new ActionContributionItem(submitReview);
    submitItem.setMode(ActionContributionItem.MODE_FORCE_TEXT);
    manager.add(submitItem);
    manager.add(new Separator());
    manager.add(withdraw);
    manager.add(new Separator());
    manager.add(merge);
    manager.add(new Separator());
    manager.add(refresh);
    addDisposeListener(event -> manager.dispose());
    ToolBar toolBar = manager.createControl(this);
    // Text would be gray on macOS
    toolBar.setForeground(getForeground());
    return toolBar;
  }

  private void updateButtons( ) {
    PullRequestDetails current = session.details().value();
    boolean newCommits = session.hasNewCommits();
    boolean changeable = session.isIdle() && current != null && current.open();
    ReviewStatus myReview = current == null ? null : current.myReview();
    submitReview.setEnabled(session.isIdle() && current != null);
    withdraw.setEnabled(changeable && myReview != null);
    merge.setEnabled(changeable && !newCommits && current.mergeability().state() == MergeState.MERGEABLE
        && current.mergeOptions() != null && !current.mergeOptions().methods().isEmpty());
    refresh.setEnabled(session.isIdle());

    submitReview.setToolTipText("Comment, approve or request changes" + (current != null && current.reviewStarted()
        ? " and send your collected comments (" + current.drafts() + ")" : ""));
    withdraw.setToolTipText("Withdraw your approval or requested changes");
    merge.setToolTipText(newCommits ? PullRequestServer.NEW_COMMITS
        : current != null && current.mergeability().state() != MergeState.MERGEABLE ? current.mergeability().state().label
            : "Merge the pull request");
  }

  private void submitReview( ) {
    PullRequestDetails current = session.details().value();
    String obstacle = !current.open() ? "The pull request is not open"
        : session.pullRequest().createdByMe() ? "You can't review your own pull request"
            : session.hasNewCommits() ? PullRequestServer.NEW_COMMITS : null;
    ReviewDialog dialog = new ReviewDialog(getShell(), session, current, obstacle, unsentComment);
    if (dialog.open() == Window.OK) {
      ReviewAction action = dialog.getAction();
      String comment = dialog.getComment();
      session.change("Reviewing", ( server, login ) -> server.review(session.pullRequest(), current.headCommit(), action,
          comment, current.reviewStarted(), login), error -> unsentComment = error == null ? "" : comment);
    }
  }

  private void withdraw( ) {
    PullRequestDetails current = session.details().value();
    session.change("Withdrawing review of", ( server, login ) -> server.review(session.pullRequest(),
        current.headCommit(), ReviewAction.WITHDRAW, "", current.reviewStarted(), login));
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
    ImageDescriptor image =
        ResourceLocator.imageDescriptorFromBundle(PullRequestsView.PLUGIN_ID, "icons/" + icon + ".png").orElseThrow();
    return new Action(text, image) {
      @Override
      public void run( ) {
        task.run();
      }
    };
  }
}
