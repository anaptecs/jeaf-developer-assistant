package com.anaptecs.jeaf.developer.assistant.markdown;

import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.actions.ActionFactory;
import org.eclipse.ui.part.EditorActionBarContributor;

/**
 * Connects the menu entries of Eclipse and their keys with the active editor.
 */
public final class MarkdownEditorContributor extends EditorActionBarContributor {
  @Override
  public void setActiveEditor( IEditorPart part ) {
    MarkdownEditor editor = (MarkdownEditor) part;
    getActionBars().setGlobalActionHandler(ActionFactory.UNDO.getId(), editor.getUndo());
    getActionBars().setGlobalActionHandler(ActionFactory.REDO.getId(), editor.getRedo());
    getActionBars().setGlobalActionHandler(ActionFactory.FIND.getId(), editor.getFind());
    getActionBars().updateActionBars();
  }
}
