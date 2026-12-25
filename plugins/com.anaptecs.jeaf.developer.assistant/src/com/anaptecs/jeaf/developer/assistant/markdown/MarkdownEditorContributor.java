package com.anaptecs.jeaf.developer.assistant.markdown;

import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.IToolBarManager;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.actions.ActionFactory;
import org.eclipse.ui.actions.LabelRetargetAction;
import org.eclipse.ui.part.EditorActionBarContributor;

import com.anaptecs.jeaf.live.markdown.ToggleSourceAction;

/**
 * Button in the toolbar of Eclipse and connection of the menu entries with the active editor.
 */
public final class MarkdownEditorContributor extends EditorActionBarContributor {
  private static final String TOGGLE_SOURCE = "com.anaptecs.jeaf.developer.assistant.markdown.toggleSource";

  private LabelRetargetAction toggleSource;

  @Override
  public void contributeToToolBar( IToolBarManager toolBar ) {
    toggleSource = new LabelRetargetAction(TOGGLE_SOURCE, "Show Markdown Source", IAction.AS_CHECK_BOX);
    ResourceLocator.imageDescriptorFromBundle(ToggleSourceAction.class, "icons/source.png")
        .ifPresent(toggleSource::setImageDescriptor);
    getPage().addPartListener(toggleSource);
    toolBar.add(toggleSource);
  }

  @Override
  public void setActiveEditor( IEditorPart part ) {
    MarkdownEditor editor = (MarkdownEditor) part;
    getActionBars().setGlobalActionHandler(TOGGLE_SOURCE, editor.getToggleSource());
    getActionBars().setGlobalActionHandler(ActionFactory.UNDO.getId(), editor.getUndo());
    getActionBars().setGlobalActionHandler(ActionFactory.REDO.getId(), editor.getRedo());
    getActionBars().setGlobalActionHandler(ActionFactory.FIND.getId(), editor.getFind());
    getActionBars().updateActionBars();
  }

  @Override
  public void dispose( ) {
    getPage().removePartListener(toggleSource);
    toggleSource.dispose();
    super.dispose();
  }
}
