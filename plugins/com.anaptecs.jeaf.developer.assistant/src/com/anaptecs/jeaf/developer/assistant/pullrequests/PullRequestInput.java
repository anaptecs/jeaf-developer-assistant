package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.eclipse.compare.CompareConfiguration;
import org.eclipse.compare.CompareEditorInput;
import org.eclipse.compare.CompareUI;
import org.eclipse.compare.ITypedElement;
import org.eclipse.compare.structuremergeviewer.DiffNode;
import org.eclipse.compare.structuremergeviewer.Differencer;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffEntry.ChangeType;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.browser.LocationListener;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Text;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.Colors;

/**
 * Compare editor for a pull request with an additional tab for the details. Like on GitHub and Bitbucket, the old
 * version is on the left and the new version on the right.
 */
final class PullRequestInput extends CompareEditorInput {
  private final PullRequest pullRequest;

  private final Loaded<PullRequestDetails> details;

  private final DiffNode changes;

  /**
   * Shown instead of the changes or <code>null</code>.
   */
  private final String changesMessage;

  private CTabFolder tabs;

  PullRequestInput( PullRequest pullRequest, LocalRepository local, Loaded<PullRequestDetails> details,
      Loaded<List<DiffEntry>> entries ) {
    super(createConfiguration(pullRequest));
    this.pullRequest = pullRequest;
    this.details = details;
    setTitle("#" + pullRequest.number() + " " + pullRequest.title());
    changes = createTree(local, entries.error() == null ? entries.value() : List.of());
    changesMessage = entries.error() != null ? "Unable to load the changes: " + entries.error()
        : entries.value().isEmpty() ? "The pull request contains no changes." : null;
  }

  private static CompareConfiguration createConfiguration( PullRequest pullRequest ) {
    CompareConfiguration configuration = new CompareConfiguration();
    configuration.setLeftEditable(false);
    configuration.setRightEditable(false);
    configuration.setLeftLabel(pullRequest.targetBranch());
    configuration.setRightLabel(pullRequest.sourceBranch());
    return configuration;
  }

  /**
   * @return Root with one node per folder that contains changed files.
   */
  static DiffNode createTree( LocalRepository local, List<DiffEntry> entries ) {
    DiffNode root = new DiffNode(Differencer.NO_CHANGE);
    Map<String, DiffNode> folders = new TreeMap<>();
    // Sorted folders first, then their files
    entries.forEach(entry -> folders.put(folder(path(entry)), null));
    folders.replaceAll(( name, node ) -> name.isEmpty() ? root
        : new DiffNode(root, Differencer.CHANGE, null, new Folder(name), new Folder(name)));
    for (DiffEntry entry : entries) {
      ITypedElement left = entry.getChangeType() == ChangeType.ADD ? null
          : new ChangedFile(local, entry.getOldPath(), entry.getOldMode(), entry.getOldId().toObjectId());
      ITypedElement right = entry.getChangeType() == ChangeType.DELETE ? null
          : new ChangedFile(local, entry.getNewPath(), entry.getNewMode(), entry.getNewId().toObjectId());
      // Eclipse expects the new version on the left, therefore it shows additions as deletions and vice versa
      int kind = left == null ? Differencer.DELETION : right == null ? Differencer.ADDITION : Differencer.CHANGE;
      new DiffNode(folders.get(folder(path(entry))), kind, null, left, right);
    }
    return root;
  }

  private static String path( DiffEntry entry ) {
    return entry.getChangeType() == ChangeType.DELETE ? entry.getOldPath() : entry.getNewPath();
  }

  private static String folder( String path ) {
    int end = path.lastIndexOf('/');
    return end >= 0 ? path.substring(0, end) : "";
  }

  @Override
  protected Object prepareInput( IProgressMonitor monitor ) {
    return changes;
  }

  @Override
  public Control createContents( Composite parent ) {
    tabs = new CTabFolder(parent, SWT.BOTTOM | SWT.FLAT);
    addTab("Overview", details.error() == null ? createOverview()
        : createMessage("Unable to load the details: " + details.error()));
    addTab("Changes", changesMessage == null ? super.createContents(tabs) : createMessage(changesMessage));
    tabs.setSelection(0);
    return tabs;
  }

  private void addTab( String title, Control control ) {
    CTabItem tab = new CTabItem(tabs, SWT.NONE);
    tab.setText(title);
    tab.setControl(control);
  }

  private Control createOverview( ) {
    Browser browser;
    try {
      browser = new Browser(tabs, SWT.NONE);
    }
    catch (SWTError e) {
      // e.g. WebKit is not installed on Linux
      return createMessage("Unable to show the details: " + e.getMessage());
    }
    browser.setJavascriptEnabled(false);
    browser.addLocationListener(LocationListener.changingAdapter(event -> {
      if (!event.location.startsWith("about:")) {
        event.doit = false;
        WebLinks.open(event.location, browser.getShell());
      }
    }));
    // The theme sets the colors of new controls before the next event is processed
    browser.getDisplay().asyncExec(( ) -> {
      if (!browser.isDisposed()) {
        browser.setText(PullRequestPage.create(pullRequest, details.value(), new Colors(css(browser.getBackground()),
            css(browser.getForeground()), css(JFaceColors.getHyperlinkText(browser.getDisplay())))), false);
      }
    });
    return browser;
  }

  private static String css( Color color ) {
    return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
  }

  private Control createMessage( String message ) {
    Text text = new Text(tabs, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP);
    text.setText(message);
    return text;
  }

  @Override
  public boolean setFocus2( ) {
    if (tabs == null || tabs.isDisposed()) {
      return false;
    }
    // The super class only knows the changes
    boolean showsChanges = tabs.getSelectionIndex() == 1 && changesMessage == null;
    return showsChanges ? super.setFocus2() : tabs.getSelection().getControl().setFocus();
  }

  private record Folder(String name) implements ITypedElement {
    @Override
    public String getName( ) {
      return name;
    }

    @Override
    public String getType( ) {
      return ITypedElement.FOLDER_TYPE;
    }

    @Override
    public Image getImage( ) {
      return CompareUI.getImage(ITypedElement.FOLDER_TYPE);
    }
  }
}
