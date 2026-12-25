package com.anaptecs.jeaf.live.markdown;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.resource.ResourceLocator;

/**
 * Button that switches a text between live editing and source. It is pressed while the source is shown, no matter how the
 * mode was changed, and disabled for texts that are only displayed.
 */
public final class ToggleSourceAction extends Action {
  /**
   * Command of Eclipse that does the same.
   */
  public static final String COMMAND = SourceCommand.ID;

  private static final String NAME = "Show Markdown Source";

  private final MarkdownText text;

  public ToggleSourceAction( MarkdownText text ) {
    super(NAME, IAction.AS_CHECK_BOX);
    this.text = text;
    ResourceLocator.imageDescriptorFromBundle(ToggleSourceAction.class, "icons/source.png")
        .ifPresent(this::setImageDescriptor);
    text.addModeListener(this::update);
    update();
  }

  private void update( ) {
    setChecked(text.getMode() == MarkdownMode.SOURCE);
    setEnabled(text.getMode() != MarkdownMode.DISPLAY);
    setToolTipText(text.getSourceShortcut() == null ? NAME : NAME + " (" + text.getSourceShortcut() + ")");
  }

  @Override
  public void run( ) {
    text.toggleSource();
    text.setFocus();
  }
}
