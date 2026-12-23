package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.IMessageProvider;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ComboViewer;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.BranchDeletion;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeMethod;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MessageType;

/**
 * Confirmation before a pull request is merged.
 */
final class MergeDialog extends TitleAreaDialog {
  private static final int MESSAGE_CHARACTERS = 62;

  private static final int MESSAGE_LINES = 8;

  private final PullRequest pullRequest;

  private final MergeOptions options;

  private final List<String> warnings;

  /**
   * Edited messages, so that they are not lost if another method is selected.
   */
  private final Map<MergeMethod, String> messages = new HashMap<>();

  private MergeMethod method;

  private Label messageLabel;

  private Text message;

  private Button deleteBranch;

  private MergeRequest request;

  /**
   * @param warnings Hints that don't prevent the merge.
   */
  MergeDialog( Shell parent, PullRequest pullRequest, MergeOptions options, List<String> warnings ) {
    super(parent);
    this.pullRequest = pullRequest;
    this.options = options;
    this.warnings = warnings;
    setHelpAvailable(false);
  }

  /**
   * @return Decision of the user or <code>null</code> if the dialog was cancelled.
   */
  MergeRequest getRequest( ) {
    return request;
  }

  @Override
  protected void configureShell( Shell shell ) {
    super.configureShell(shell);
    shell.setText("Merge Pull Request");
  }

  @Override
  protected boolean isResizable( ) {
    return true;
  }

  @Override
  protected Control createDialogArea( Composite parent ) {
    Composite area = (Composite) super.createDialogArea(parent);
    setTitle("#" + pullRequest.number() + " " + pullRequest.title());
    if (warnings.isEmpty()) {
      setMessage("Merge into " + pullRequest.targetBranch() + " of " + pullRequest.repository().fullName());
    }
    else {
      setMessage(String.join(" ", warnings), IMessageProvider.WARNING);
    }

    int margin = convertHeightInCharsToPixels(1) / 2;
    Composite content = new Composite(area, SWT.NONE);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(content);
    GridLayoutFactory.swtDefaults().numColumns(2).margins(margin, margin).applyTo(content);
    addBranch(content, "Source branch:", pullRequest.sourceBranch());
    addBranch(content, "Target branch:", pullRequest.targetBranch());

    new Label(content, SWT.NONE).setText("Merge method:");
    ComboViewer methods = new ComboViewer(content, SWT.READ_ONLY);
    methods.setContentProvider(ArrayContentProvider.getInstance());
    methods.setLabelProvider(LabelProvider.createTextProvider(element -> ((MergeMethod) element).label()));
    methods.setInput(options.methods());

    messageLabel = new Label(content, SWT.NONE);
    GridDataFactory.fillDefaults().span(2, 1).indent(0, margin).applyTo(messageLabel);
    message = new Text(content, SWT.MULTI | SWT.BORDER | SWT.V_SCROLL | SWT.WRAP);
    GridDataFactory.fillDefaults().span(2, 1).grab(true, true)
        .hint(convertWidthInCharsToPixels(MESSAGE_CHARACTERS), convertHeightInCharsToPixels(MESSAGE_LINES)).applyTo(message);

    deleteBranch = new Button(content, SWT.CHECK);
    GridDataFactory.fillDefaults().span(2, 1).indent(0, margin).applyTo(deleteBranch);
    BranchDeletion deletion = options.branchDeletion();
    deleteBranch.setText("Delete source branch on the server" + switch (deletion) {
      case AUTOMATIC -> " (done automatically)";
      case OPTIONAL -> "";
      case NOT_POSSIBLE -> " (no permission)";
    });
    deleteBranch.setSelection(deletion == BranchDeletion.AUTOMATIC);
    deleteBranch.setEnabled(deletion == BranchDeletion.OPTIONAL);

    methods.addSelectionChangedListener(
        event -> select((MergeMethod) event.getStructuredSelection().getFirstElement()));
    methods.setSelection(new StructuredSelection(options.methods().get(0)));
    applyDialogFont(content);
    return area;
  }

  private static void addBranch( Composite parent, String label, String branch ) {
    new Label(parent, SWT.NONE).setText(label);
    // & marks a mnemonic
    new Label(parent, SWT.NONE).setText(branch.replace("&", "&&"));
  }

  private void select( MergeMethod newMethod ) {
    if (method != null) {
      messages.put(method, message.getText());
    }
    method = newMethod;
    boolean editable = method.messageType() != MessageType.NONE;
    messageLabel.setText(switch (method.messageType()) {
      case COMPLETE -> "Commit message, the first line is the subject:";
      case WITHOUT_SUBJECT -> "Additional text for the commit message (optional):";
      case NONE -> "This method does not create a merge commit.";
    });
    messageLabel.requestLayout();
    message.setText(messages.getOrDefault(method, method.message()).replace("\n", message.getLineDelimiter()));
    message.setEnabled(editable);
  }

  @Override
  protected void createButtonsForButtonBar( Composite parent ) {
    createButton(parent, IDialogConstants.OK_ID, "Merge", true);
    createButton(parent, IDialogConstants.CANCEL_ID, IDialogConstants.CANCEL_LABEL, false);
  }

  @Override
  protected void okPressed( ) {
    // An automatic deletion is done by the server
    request = new MergeRequest(method, message.getText().replace(message.getLineDelimiter(), "\n"),
        options.branchDeletion() == BranchDeletion.OPTIONAL && deleteBranch.getSelection());
    super.okPressed();
  }
}
