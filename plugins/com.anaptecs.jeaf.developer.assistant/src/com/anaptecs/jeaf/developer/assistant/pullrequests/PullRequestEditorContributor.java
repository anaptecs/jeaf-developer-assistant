package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.actions.ActionFactory;
import org.eclipse.ui.part.EditorActionBarContributor;

/**
 * Connects the menu entries Next and Previous and their keys with the active editor.
 */
public final class PullRequestEditorContributor extends EditorActionBarContributor {
  @Override
  public void setActiveEditor( IEditorPart part ) {
    PullRequestEditor editor = (PullRequestEditor) part;
    getActionBars().setGlobalActionHandler(ActionFactory.NEXT.getId(), editor.getNextDifference());
    getActionBars().setGlobalActionHandler(ActionFactory.PREVIOUS.getId(), editor.getPreviousDifference());
    getActionBars().updateActionBars();
  }
}
