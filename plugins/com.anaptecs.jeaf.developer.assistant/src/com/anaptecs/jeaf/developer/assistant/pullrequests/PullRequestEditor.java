package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.part.EditorPart;

/**
 * Details and changes of a pull request with buttons to review and merge it.
 */
public final class PullRequestEditor extends EditorPart {
  static final String ID = "com.anaptecs.jeaf.developer.assistant.pullrequests.editor";

  private PullRequestSession session;

  private CTabFolder tabs;

  @Override
  public void init( IEditorSite site, IEditorInput input ) {
    setSite(site);
    setInput(input);
    setPartName(input.getName());
    session = ((PullRequestEditorInput) input).session();
  }

  @Override
  public void createPartControl( Composite parent ) {
    GridLayoutFactory.fillDefaults().spacing(0, 0).applyTo(parent);
    GridDataFactory.fillDefaults().grab(true, false).applyTo(new PullRequestButtons(parent, session));
    GridDataFactory.fillDefaults().grab(true, false).applyTo(new Label(parent, SWT.SEPARATOR | SWT.HORIZONTAL));
    tabs = new CTabFolder(parent, SWT.BOTTOM | SWT.FLAT);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(tabs);
    addTab("Overview", new PullRequestOverview(tabs, session));
    addTab("Changes", new PullRequestChanges(tabs, session, ((PullRequestEditorInput) getEditorInput()).files()));
    tabs.setSelection(0);
  }

  private void addTab( String title, Control control ) {
    CTabItem tab = new CTabItem(tabs, SWT.NONE);
    tab.setText(title);
    tab.setControl(control);
  }

  @Override
  public void setFocus( ) {
    tabs.getSelection().getControl().setFocus();
  }

  @Override
  public void dispose( ) {
    if (session != null) {
      session.dispose();
    }
    super.dispose();
  }

  @Override
  public boolean isDirty( ) {
    return false;
  }

  @Override
  public boolean isSaveAsAllowed( ) {
    return false;
  }

  @Override
  public void doSave( IProgressMonitor monitor ) {
    // Nothing to save
  }

  @Override
  public void doSaveAs( ) {
    // Nothing to save
  }
}
