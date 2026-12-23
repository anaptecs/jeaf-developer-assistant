package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.compare.CompareUI;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.layout.PixelConverter;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.part.EditorPart;

/**
 * Details and changes of a pull request.
 */
public final class PullRequestEditor extends EditorPart {
  static final String ID = "com.anaptecs.jeaf.developer.assistant.pullrequests.editor";

  private PullRequestSession session;

  private CTabFolder tabs;

  private PullRequestChanges changes;

  private final IAction nextDifference = createNavigation("Next Difference", 1);

  private final IAction previousDifference = createNavigation("Previous Difference", -1);

  /**
   * Opens the editor immediately, details and changes are shown as soon as they are loaded.
   */
  static void open( IWorkbenchPage page, PullRequestSession session, LocalRepository local, Logins logins ) {
    try {
      page.openEditor(new PullRequestEditorInput(session), ID);
      session.load(local, logins);
    }
    catch (PartInitException e) {
      ILog.of(PullRequestEditor.class).error("Unable to open the pull request", e);
    }
  }

  @Override
  public void init( IEditorSite site, IEditorInput input ) {
    setSite(site);
    setInput(input);
    setPartName(input.getName());
    session = ((PullRequestEditorInput) input).session();
  }

  @Override
  public void createPartControl( Composite parent ) {
    Composite content = new Composite(parent, SWT.NONE);
    GridLayoutFactory.fillDefaults().spacing(0, 0).applyTo(content);
    GridDataFactory.fillDefaults().grab(true, false).applyTo(new PullRequestHeader(content, session));
    tabs = new CTabFolder(content, SWT.TOP | SWT.FLAT);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(tabs);
    EclipseFonts.follow(tabs, JFaceResources.DIALOG_FONT, font -> {
      tabs.setFont(font);
      tabs.setTabHeight(new PixelConverter(font).convertHeightInCharsToPixels(2));
    });
    addTab("Overview", PullRequestsView.PLUGIN_ID, "icons/pull_request.png",
        new PullRequestOverview(tabs, session, this::showThread));
    changes = new PullRequestChanges(tabs, session);
    addTab("Changes", CompareUI.PLUGIN_ID, "icons/full/eview16/compare_view.png", changes);
    tabs.setSelection(0);
    tabs.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> setFocus()));
  }

  /**
   * @param step 1 for the next and -1 for the previous difference.
   */
  private IAction createNavigation( String text, int step ) {
    return new Action(text) {
      @Override
      public void run( ) {
        if (tabs.getSelection().getControl() == changes) {
          changes.showDifference(step);
        }
        else {
          showChanges();
        }
      }
    };
  }

  private void showChanges( ) {
    tabs.setSelection(1);
    setFocus();
  }

  private void showThread( String id ) {
    // Editor may be closed in the meantime
    if (!tabs.isDisposed()) {
      showChanges();
      changes.showThread(id);
    }
  }

  IAction getNextDifference( ) {
    return nextDifference;
  }

  IAction getPreviousDifference( ) {
    return previousDifference;
  }

  private void addTab( String title, String plugin, String icon, Control control ) {
    CTabItem tab = new CTabItem(tabs, SWT.NONE);
    tab.setText(title);
    tab.setImage(JFaceResources.getResources()
        .get(ResourceLocator.imageDescriptorFromBundle(plugin, icon).orElseThrow()));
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
