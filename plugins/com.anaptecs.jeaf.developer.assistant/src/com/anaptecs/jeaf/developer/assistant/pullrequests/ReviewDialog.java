package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.preference.JFacePreferences;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;

import com.anaptecs.jeaf.developer.assistant.markdown.MarkdownContextMenu;
import com.anaptecs.jeaf.live.markdown.MarkdownMode;
import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Asks for the result of a review and a comment.
 */
final class ReviewDialog extends TitleAreaDialog {
  private static final int COMMENT_CHARACTERS = 62;

  private static final int COMMENT_LINES = 8;

  private final PullRequestSession session;

  private final PullRequest pullRequest;

  private final PullRequestDetails details;

  private final String obstacle;

  private MarkdownText commentText;

  private ScreenshotUpload screenshots;

  /**
   * Is only visible if a screenshot could not be uploaded.
   */
  private Label screenshotProblem;

  private String comment;

  private ReviewAction action = ReviewAction.COMMENT;

  /**
   * @param obstacle Reason why only comments are possible or <code>null</code>.
   * @param comment Initial text.
   */
  ReviewDialog( Shell parent, PullRequestSession session, PullRequestDetails details, String obstacle,
      String comment ) {
    super(parent);
    this.session = session;
    pullRequest = session.pullRequest();
    this.details = details;
    this.obstacle = obstacle;
    this.comment = comment;
    setHelpAvailable(false);
  }

  ReviewAction getAction( ) {
    return action;
  }

  String getComment( ) {
    return comment;
  }

  @Override
  protected void configureShell( Shell shell ) {
    super.configureShell(shell);
    shell.setText("Submit Review");
  }

  @Override
  protected boolean isResizable( ) {
    return true;
  }

  @Override
  public void create( ) {
    super.create();
    commentText.setFocus();
    validate();
  }

  @Override
  protected Control createDialogArea( Composite parent ) {
    Composite area = (Composite) super.createDialogArea(parent);
    setTitle("#" + pullRequest.number() + " " + pullRequest.title());

    int margin = convertHeightInCharsToPixels(1) / 2;
    Composite content = new Composite(area, SWT.NONE);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(content);
    GridLayoutFactory.swtDefaults().margins(margin, margin).applyTo(content);
    new Label(content, SWT.NONE).setText("Comment:");
    commentText = new MarkdownText(content, SWT.BORDER | SWT.V_SCROLL, MarkdownMode.LIVE);
    // Bitbucket shows HTML as text
    commentText.setHtmlSupported(pullRequest.repository().serverType() == ServerType.GITHUB);
    commentText.setMarkdown(comment);
    commentText.addMarkdownListener(( offset, length, inserted ) -> validate());
    MarkdownContextMenu.install(commentText);
    MentionPopup.install(commentText, new PeopleSearch(session));
    screenshots = new ScreenshotUpload(commentText, session, this::validate, this::showScreenshotProblem);
    GridDataFactory.fillDefaults().grab(true, true)
        .hint(convertWidthInCharsToPixels(COMMENT_CHARACTERS), convertHeightInCharsToPixels(COMMENT_LINES))
        .applyTo(commentText);
    screenshotProblem = new Label(content, SWT.WRAP);
    screenshotProblem.setForeground(JFaceColors.getErrorText(parent.getDisplay()));
    GridDataFactory.fillDefaults().hint(convertWidthInCharsToPixels(COMMENT_CHARACTERS), SWT.DEFAULT)
        .applyTo(screenshotProblem);
    showScreenshotProblem("");

    addChoice(content, ReviewAction.COMMENT, "Comment", "Send feedback without approving or requesting changes", null);
    addChoice(content, ReviewAction.APPROVE, "Approve", "Send feedback and approve the merge", obstacle);
    addChoice(content, ReviewAction.REQUEST_CHANGES, "Request changes",
        "Send feedback that must be addressed before the merge", obstacle);
    applyDialogFont(content);
    return area;
  }

  private void addChoice( Composite parent, ReviewAction choice, String text, String description, String problem ) {
    Button button = new Button(parent, SWT.RADIO);
    button.setText(text);
    button.setSelection(choice == action);
    button.setEnabled(problem == null);
    button.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> {
      if (button.getSelection()) {
        action = choice;
        validate();
      }
    }));
    GridDataFactory.fillDefaults().indent(0, convertHeightInCharsToPixels(1) / 2).applyTo(button);
    Label label = new Label(parent, SWT.NONE);
    label.setText(problem == null ? description : problem);
    label.setForeground(JFaceResources.getColorRegistry().get(JFacePreferences.QUALIFIER_COLOR));
    GridDataFactory.fillDefaults().indent(convertWidthInCharsToPixels(4), 0).applyTo(label);
  }

  private void showScreenshotProblem( String message ) {
    screenshotProblem.setText(message.replace("&", "&&"));
    screenshotProblem.setVisible(!message.isEmpty());
    ((GridData) screenshotProblem.getLayoutData()).exclude = message.isEmpty();
    screenshotProblem.requestLayout();
  }

  private void validate( ) {
    boolean commentRequired = switch (action) {
      case COMMENT -> !details.reviewStarted();
      // Bitbucket doesn't need a comment
      case REQUEST_CHANGES -> pullRequest.repository().serverType() == ServerType.GITHUB;
      default -> false;
    };
    boolean complete = !commentRequired || !commentText.getMarkdown().isBlank();
    getButton(IDialogConstants.OK_ID).setEnabled(complete && !screenshots.isRunning());
    setMessage(screenshots.isRunning() ? "The screenshot is being uploaded." : !complete ? "Enter a comment for the author."
        : details.reviewStarted() ? "Your collected comments (" + details.drafts() + ") are sent as well."
            : "Submit your review.");
  }

  @Override
  protected void createButtonsForButtonBar( Composite parent ) {
    createButton(parent, IDialogConstants.OK_ID, "Submit Review", true);
    createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, false);
  }

  @Override
  protected void okPressed( ) {
    comment = commentText.getMarkdown().strip();
    super.okPressed();
  }
}
