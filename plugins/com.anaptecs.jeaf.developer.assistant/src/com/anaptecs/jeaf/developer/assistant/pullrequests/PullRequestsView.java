package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.IToolBarManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.dialogs.ErrorDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.layout.TableColumnLayout;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.ColumnWeightData;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.jface.viewers.Viewer;
import org.eclipse.jface.viewers.ViewerFilter;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.part.ViewPart;
import org.eclipse.ui.progress.IWorkbenchSiteProgressService;

/**
 * View with the open pull requests of all projects in the workspace.
 */
public class PullRequestsView extends ViewPart {
  static final String ID = "com.anaptecs.jeaf.developer.assistant.pullrequests";

  static final String PLUGIN_ID = "com.anaptecs.jeaf.developer.assistant";

  /**
   * More lines can be reached by scrolling.
   */
  private static final int MAX_PROBLEM_LINES = 4;

  private static final DateTimeFormatter UPDATED =
      DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault());

  private static final DateTimeFormatter LOADED = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT);

  private final Logins logins = new EGitLogins();

  private Text problems;

  private TableViewer table;

  private IAction createdByMe;

  private IAction waitingForMyReview;

  private LoadResult result;

  private LocalTime loaded;

  private Job loadJob;

  @Override
  public void createPartControl( Composite parent ) {
    GridLayoutFactory.fillDefaults().spacing(0, 0).applyTo(parent);
    problems = new Text(parent, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL);
    problems.setForeground(parent.getDisplay().getSystemColor(SWT.COLOR_RED));
    GridDataFactory.fillDefaults().grab(true, false).exclude(true).applyTo(problems);
    problems.setVisible(false);

    Composite tableParent = new Composite(parent, SWT.NONE);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(tableParent);
    createTable(tableParent);
    createActions(getViewSite().getActionBars().getToolBarManager());
    createContextMenu();
    getSite().setSelectionProvider(table);
    refresh();
  }

  private void createTable( Composite parent ) {
    TableColumnLayout layout = new TableColumnLayout();
    parent.setLayout(layout);
    table = new TableViewer(parent, SWT.FULL_SELECTION | SWT.H_SCROLL | SWT.V_SCROLL);
    table.getTable().setHeaderVisible(true);
    table.getTable().setLinesVisible(true);
    table.setContentProvider(ArrayContentProvider.getInstance());
    addColumn(layout, "Repository", 20, pullRequest -> pullRequest.repository().fullName());
    addColumn(layout, "Pull Request", 40, pullRequest -> "#" + pullRequest.number() + " " + pullRequest.title()
        + (pullRequest.draft() ? " (Draft)" : ""));
    addColumn(layout, "Author", 12, PullRequest::author);
    addColumn(layout, "Branches", 20, pullRequest -> pullRequest.sourceBranch() + " → " + pullRequest.targetBranch());
    addColumn(layout, "Updated", 10, pullRequest -> UPDATED.format(pullRequest.updated()));
    table.addFilter(new ViewerFilter() {
      @Override
      public boolean select( Viewer viewer, Object parentElement, Object element ) {
        return isShown((PullRequest) element);
      }
    });
    table.addDoubleClickListener(event -> open(selectedPullRequest()));
  }

  private void addColumn( TableColumnLayout layout, String title, int weight, Function<PullRequest, String> text ) {
    TableViewerColumn column = new TableViewerColumn(table, SWT.NONE);
    column.getColumn().setText(title);
    column.getColumn().setMoveable(true);
    layout.setColumnData(column.getColumn(), new ColumnWeightData(weight, true));
    column.setLabelProvider(new ColumnLabelProvider() {
      @Override
      public String getText( Object element ) {
        return text.apply((PullRequest) element);
      }
    });
  }

  private void createActions( IToolBarManager toolBar ) {
    createdByMe = createFilter("Created by me", "Show pull requests created by me");
    waitingForMyReview = createFilter("Waiting for my review", "Show pull requests waiting for my review");
    IAction refresh = new Action("Refresh") {
      @Override
      public void run( ) {
        refresh();
      }
    };
    refresh.setToolTipText("Load pull requests again");
    refresh.setImageDescriptor(
        ResourceLocator.imageDescriptorFromBundle(PLUGIN_ID, "icons/refresh.png").orElseThrow());
    toolBar.add(createdByMe);
    toolBar.add(waitingForMyReview);
    toolBar.add(refresh);
  }

  private void createContextMenu( ) {
    MenuManager menu = new MenuManager();
    menu.setRemoveAllWhenShown(true);
    menu.addMenuListener(manager -> {
      PullRequest pullRequest = selectedPullRequest();
      if (pullRequest != null) {
        manager.add(createAction("Open in Browser", ( ) -> open(pullRequest)));
        manager.add(createAction("Show Changes", ( ) -> showChanges(pullRequest)));
        manager.add(createAction("Check Out Branch", ( ) -> checkOut(pullRequest)));
      }
    });
    table.getControl().setMenu(menu.createContextMenu(table.getControl()));
  }

  private static IAction createAction( String text, Runnable task ) {
    return new Action(text) {
      @Override
      public void run( ) {
        task.run();
      }
    };
  }

  private PullRequest selectedPullRequest( ) {
    return (PullRequest) table.getStructuredSelection().getFirstElement();
  }

  private void showChanges( PullRequest pullRequest ) {
    // Work tree is not changed, so any clone can be used
    new ShowChangesJob(pullRequest, clones(pullRequest).get(0), logins).schedule();
  }

  private void checkOut( PullRequest pullRequest ) {
    List<LocalRepository> clones = clones(pullRequest);
    LocalRepository clone = clones.size() == 1 ? clones.get(0) : selectClone(clones);
    if (clone == null) {
      return;
    }
    List<IProject> projects = openProjects().stream()
        .filter(project -> project.getLocation().toFile().toPath().startsWith(clone.workTree().toPath())).toList();
    // Cancelled by the user
    if (!IDE.saveAllEditors(projects.toArray(IProject[]::new), true)) {
      return;
    }
    new CheckOutJob(new PullRequestBranch(pullRequest, clone), projects, logins).schedule();
  }

  private List<LocalRepository> clones( PullRequest pullRequest ) {
    return result.workspace().repositories().get(pullRequest.repository());
  }

  private LocalRepository selectClone( List<LocalRepository> clones ) {
    ElementListSelectionDialog dialog =
        new ElementListSelectionDialog(getSite().getShell(), LabelProvider.createTextProvider(
            clone -> ((LocalRepository) clone).workTree().getPath()));
    dialog.setTitle("Check Out Branch");
    dialog.setMessage("The repository was cloned several times. Select the clone for the branch:");
    dialog.setElements(clones.toArray());
    return dialog.open() == Window.OK ? (LocalRepository) dialog.getFirstResult() : null;
  }

  private static List<IProject> openProjects( ) {
    return Stream.of(ResourcesPlugin.getWorkspace().getRoot().getProjects())
        .filter(project -> project.isOpen() && project.getLocation() != null).toList();
  }

  private IAction createFilter( String text, String toolTip ) {
    IAction filter = new Action(text, IAction.AS_CHECK_BOX) {
      @Override
      public void run( ) {
        table.refresh();
        updateDescription();
      }
    };
    filter.setToolTipText(toolTip);
    return filter;
  }

  /**
   * If both filters are active then pull requests matching at least one of them are shown.
   */
  private boolean isShown( PullRequest pullRequest ) {
    return !createdByMe.isChecked() && !waitingForMyReview.isChecked()
        || createdByMe.isChecked() && pullRequest.createdByMe()
        || waitingForMyReview.isChecked() && pullRequest.waitingForMyReview();
  }

  private void refresh( ) {
    if (loadJob != null) {
      loadJob.cancel();
    }
    setContentDescription("Loading pull requests...");
    loadJob = new LoadJob();
    getSite().getService(IWorkbenchSiteProgressService.class).schedule(loadJob, 0, true);
  }

  void show( LoadResult newResult ) {
    result = newResult;
    loaded = LocalTime.now();
    table.setInput(result.pullRequests());

    problems.setText(String.join(problems.getLineDelimiter(), result.problems()));
    boolean visible = !result.problems().isEmpty();
    problems.setVisible(visible);
    GridData layoutData = (GridData) problems.getLayoutData();
    layoutData.exclude = !visible;
    int height = problems.computeSize(problems.getParent().getClientArea().width, SWT.DEFAULT).y;
    int maxHeight = MAX_PROBLEM_LINES * problems.getLineHeight();
    layoutData.heightHint = Math.min(height, maxHeight);
    problems.getVerticalBar().setVisible(height > maxHeight);
    problems.getParent().layout();
    updateDescription();
  }

  private void updateDescription( ) {
    if (result != null) {
      int all = result.pullRequests().size();
      int shown = table.getTable().getItemCount();
      setContentDescription((shown == all ? "" : shown + " of ") + all + " open pull requests in "
          + result.workspace().repositories().size() + " repositories, loaded at " + LOADED.format(loaded));
    }
  }

  private void open( PullRequest pullRequest ) {
    try {
      PlatformUI.getWorkbench().getBrowserSupport().getExternalBrowser()
          .openURL(URI.create(pullRequest.webURL()).toURL());
    }
    catch (PartInitException | IOException e) {
      IStatus status = new Status(IStatus.ERROR, PLUGIN_ID, e.getMessage(), e);
      ILog.of(PullRequestsView.class).log(status);
      ErrorDialog.openError(getSite().getShell(), "Pull Requests", "Unable to open the pull request.", status);
    }
  }

  @Override
  public void setFocus( ) {
    table.getControl().setFocus();
  }

  @Override
  public void dispose( ) {
    if (loadJob != null) {
      loadJob.cancel();
    }
    super.dispose();
  }

  private final class LoadJob extends Job {
    LoadJob( ) {
      super("Loading pull requests");
    }

    @Override
    protected IStatus run( IProgressMonitor monitor ) {
      LoadResult loadResult;
      try {
        loadResult = new PullRequestLoader(logins, GitHubServer.API)
            .load(WorkspaceRepositories.find(
                openProjects().stream().map(project -> project.getLocation().toFile()).toList()), monitor);
      }
      catch (IOException e) {
        loadResult = new LoadResult(List.of(), List.of(e.getMessage()), WorkspaceRepositories.EMPTY);
      }
      catch (InterruptedException e) {
        return Status.CANCEL_STATUS;
      }
      LoadResult newResult = loadResult;
      PlatformUI.getWorkbench().getDisplay().asyncExec(( ) -> {
        // A newer job may be running or the view may be closed
        if (loadJob == this && !table.getControl().isDisposed()) {
          show(newResult);
        }
      });
      return Status.OK_STATUS;
    }
  }
}
