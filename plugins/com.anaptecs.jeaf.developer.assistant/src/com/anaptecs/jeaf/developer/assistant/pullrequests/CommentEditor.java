package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.events.VerifyEvent;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;

import com.anaptecs.jeaf.developer.assistant.markdown.MarkdownContextMenu;
import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.live.markdown.MarkdownMode;
import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Field for a comment with the buttons below. It is closed after the text was sent.
 */
final class CommentEditor extends Composite {
  interface Sender {
    /**
     * @param draft <code>true</code> if the comment is part of the unfinished review.
     * @param result Receives the error message or <code>null</code>.
     */
    void send( String text, boolean draft, Consumer<String> result );
  }

  // Grows with the text
  private static final Item FIELD = new Item(0, 0, 7, 25);

  private final MarkdownText field;

  private final String oldText;

  private final Label problem;

  private final Sender sender;

  private final Runnable closer;

  /**
   * Buttons that send the text and if they send a draft, the first visible one is also used for the keys.
   */
  private final Map<Button, Boolean> sendButtons = new LinkedHashMap<>();

  private final Button cancel;

  private final ScreenshotUpload screenshots;

  private boolean allowed = true;

  private boolean busy;

  /**
   * @param existing <code>true</code> to change a comment, <code>false</code> for a new one that is sent immediately or
   *        together with the review.
   * @param closer Has to dispose the editor.
   */
  CommentEditor( Composite parent, PullRequestSession session, String text, boolean existing, Sender sender, Runnable closer ) {
    super(parent, SWT.NONE);
    this.sender = sender;
    this.closer = closer;
    ControlColors.follow(this);
    setLayout(new ColumnLayout(0, 0));
    field = new MarkdownText(this, SWT.BORDER | SWT.V_SCROLL, MarkdownMode.LIVE);
    ControlColors.follow(field);
    field.setLayoutData(FIELD);
    // Bitbucket shows HTML as text
    field.setHtmlSupported(session.isGitHub());
    field.setMarkdown(text);
    oldText = getText();
    MarkdownContextMenu.install(field);
    MentionPopup.install(field, new PeopleSearch(session));
    field.addMarkdownListener(( offset, length, inserted ) -> {
      updateButtons();
      getDisplay().asyncExec(this::updateHeight);
    });
    field.addVerifyKeyListener(this::sendWithKeys);
    screenshots = new ScreenshotUpload(field, session, this::updateButtons, this::setProblem);
    problem = Controls.label(this, "", SWT.WRAP, ( ) -> JFaceColors.getErrorText(getDisplay()));
    problem.setLayoutData(new Item(0.31, 0));
    problem.setVisible(false);
    cancel = createButtons(existing ? List.of("Save") : List.of("Comment Now", "Add to Review"));
    updateButtons();
  }

  /**
   * @param sendTexts Texts of the buttons that send the comment immediately and as draft.
   * @return Button to cancel.
   */
  private Button createButtons( List<String> sendTexts ) {
    Composite row = Controls.composite(this, null);
    row.setLayoutData(new Item(0.46, 0));
    // All buttons are on the right
    GridDataFactory.fillDefaults().grab(true, false).applyTo(Controls.label(row, "", SWT.NONE));
    List<String> texts = new ArrayList<>(sendTexts);
    texts.add("Cancel");
    GridLayoutFactory.fillDefaults().numColumns(texts.size() + 1).applyTo(row);
    // Order of the operating system
    if (getDisplay().getDismissalAlignment() == SWT.RIGHT) {
      Collections.reverse(texts);
    }
    Map<String, Button> buttons = new HashMap<>();
    for (String text : texts) {
      Button button = new Button(row, SWT.PUSH);
      button.setText(text);
      EclipseFonts.follow(button, JFaceResources.DIALOG_FONT, button::setFont);
      GridDataFactory.fillDefaults().applyTo(button);
      buttons.put(text, button);
    }
    for (String text : sendTexts) {
      boolean draft = !text.equals(sendTexts.get(0));
      Button button = buttons.get(text);
      button.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> send(draft)));
      sendButtons.put(button, draft);
    }
    Button cancelButton = buttons.get("Cancel");
    cancelButton.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> closer.run()));
    return cancelButton;
  }

  private String getText( ) {
    return field.getMarkdown().strip();
  }

  /**
   * @return <code>true</code> if the text would be lost without this editor.
   */
  boolean hasUnsentText( ) {
    return busy || !getText().isEmpty();
  }

  /**
   * @param allowed <code>false</code> if the server would not accept the comment.
   */
  void setAllowed( boolean allowed ) {
    this.allowed = allowed;
    updateButtons();
  }

  /**
   * @param supported <code>false</code> if new comments have to be part of the unfinished review.
   */
  void setSendingNowSupported( boolean supported ) {
    Button now = sendButtons.keySet().iterator().next();
    if (now.getVisible() != supported) {
      now.setVisible(supported);
      ((GridData) now.getLayoutData()).exclude = !supported;
      now.requestLayout();
    }
  }

  private void updateHeight( ) {
    if (!isDisposed() && FIELD.limit(field.computeSize(field.getSize().x, SWT.DEFAULT).y) != field.getSize().y) {
      field.requestLayout();
    }
  }

  private void updateButtons( ) {
    boolean enabled = allowed && !busy && !getText().isEmpty() && !screenshots.isRunning();
    sendButtons.keySet().forEach(button -> button.setEnabled(enabled));
    cancel.setEnabled(!busy);
  }

  private void sendWithKeys( VerifyEvent event ) {
    if (event.character == SWT.CR && event.stateMask == SWT.MOD1) {
      event.doit = false;
      sendButtons.keySet().stream().filter(Control::getVisible).findFirst().filter(Control::isEnabled)
          .ifPresent(button -> send(sendButtons.get(button)));
    }
  }

  private void send( boolean draft ) {
    String text = getText();
    if (text.equals(oldText)) {
      closer.run();
      return;
    }
    setProblem("");
    setBusy(true);
    sender.send(text, draft, error -> {
      if (isDisposed()) {
        return;
      }
      setBusy(false);
      if (error == null) {
        closer.run();
      }
      else {
        setProblem(error);
      }
    });
  }

  private void setBusy( boolean busy ) {
    this.busy = busy;
    field.setEnabled(!busy);
    updateButtons();
  }

  void setProblem( String message ) {
    problem.setText(message.replace("&", "&&"));
    problem.setVisible(!message.isEmpty());
    problem.requestLayout();
  }

  /**
   * Another text may be written in the meantime, which must keep the focus.
   */
  void releaseFocus( ) {
    Control focus = getDisplay().getFocusControl();
    while (focus != null && focus != this) {
      focus = focus.getParent();
    }
    if (focus == this) {
      ScrollArea.of(this).setFocus();
    }
  }

  /**
   * Shows the complete editor and starts typing.
   */
  void open( ) {
    requestLayout();
    setFocus();
    // The size is known after the layout
    getDisplay().asyncExec(( ) -> {
      if (!isDisposed()) {
        ScrollArea.of(this).showControl(this);
      }
    });
  }

  @Override
  public boolean setFocus( ) {
    return !field.isDisposed() && field.setFocus();
  }
}
