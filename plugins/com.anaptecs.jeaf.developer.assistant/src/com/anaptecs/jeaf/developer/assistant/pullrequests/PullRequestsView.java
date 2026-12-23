package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.IToolBarManager;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Text;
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

  private static final DateTimeFormatter LOADED = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT);

  private final Logins logins = new EGitLogins();

  private final PullRequestLoader loader = new PullRequestLoader(logins, GitHubServer.API);

  private Text problems;

  private AuthorPictures pictures;

  private CTabFolder tabs;

  private List<PullRequestList> lists;

  private LoadResult result;

  private Job loadJob;

  @Override
  public void createPartControl( Composite parent ) {
    GridLayoutFactory.fillDefaults().spacing(0, 0).applyTo(parent);
    problems = new Text(parent, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL);
    problems.setForeground(parent.getDisplay().getSystemColor(SWT.COLOR_RED));
    GridDataFactory.fillDefaults().grab(true, false).exclude(true).applyTo(problems);
    problems.setVisible(false);
    EclipseFonts.follow(problems, JFaceResources.DIALOG_FONT, problems::setFont);

    pictures = new AuthorPictures(parent.getDisplay(), loader, ( ) -> lists.forEach(PullRequestList::redraw));
    tabs = new CTabFolder(parent, SWT.TOP | SWT.FLAT);
    EclipseFonts.follow(tabs, EclipseFonts.TAB_FONT, tabs::setFont);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(tabs);
    lists = List.of(
        new PullRequestList(tabs, "To Review", PullRequest::waitingForMyReview,
            "No pull requests are waiting for your review.", pictures),
        new PullRequestList(tabs, "Created by Me", PullRequest::createdByMe, "You have no open pull requests.", pictures),
        new PullRequestList(tabs, "All", pullRequest -> true, "There are no open pull requests.", pictures));
    lists.forEach(list -> {
      list.addOpenListener(this::openInEclipse);
      list.setMenu(createContextMenu(list));
    });
    tabs.setSelection(0);
    createActions(getViewSite().getActionBars().getToolBarManager());
    refresh();
  }

  private void createActions( IToolBarManager toolBar ) {
    IAction refresh = new Action("Refresh") {
      @Override
      public void run( ) {
        refresh();
      }
    };
    refresh.setToolTipText("Load pull requests again");
    refresh.setImageDescriptor(
        ResourceLocator.imageDescriptorFromBundle(PLUGIN_ID, "icons/refresh.png").orElseThrow());
    toolBar.add(refresh);
  }

  private MenuManager createContextMenu( PullRequestList list ) {
    MenuManager menu = new MenuManager();
    menu.setRemoveAllWhenShown(true);
    menu.addMenuListener(manager -> {
      PullRequest pullRequest = list.selectedPullRequest();
      if (pullRequest != null) {
        manager.add(createAction("Open in Eclipse", ( ) -> openInEclipse(pullRequest)));
        manager.add(createAction("Open in Browser", ( ) -> openInBrowser(pullRequest)));
        manager.add(createAction("Check Out Branch", ( ) -> checkOut(pullRequest)));
      }
    });
    return menu;
  }

  private static IAction createAction( String text, Runnable task ) {
    return new Action(text) {
      @Override
      public void run( ) {
        task.run();
      }
    };
  }

  private void openInEclipse( PullRequest pullRequest ) {
    // Work tree is not changed, so any clone can be used
    PullRequestEditor.open(getSite().getPage(), new PullRequestSession(pullRequest, loader, ( ) -> {
      // Editor may be open longer than the view
      if (!tabs.isDisposed()) {
        refresh();
      }
    }), clones(pullRequest).get(0), logins);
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
    lists.forEach(list -> list.show(result.pullRequests()));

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
    setContentDescription(result.workspace().repositories().size() + " repositories, loaded at "
        + LOADED.format(LocalTime.now()));
  }

  private void openInBrowser( PullRequest pullRequest ) {
    WebLinks.open(pullRequest.webURL(), getSite().getShell());
  }

  @Override
  public void setFocus( ) {
    lists.get(tabs.getSelectionIndex()).setFocus();
  }

  @Override
  public void dispose( ) {
    if (loadJob != null) {
      loadJob.cancel();
    }
    if (pictures != null) {
      pictures.dispose();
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
        loadResult = loader.load(WorkspaceRepositories.find(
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
        if (loadJob == this && !tabs.isDisposed()) {
          show(newResult);
        }
      });
      return Status.OK_STATUS;
    }
  }
}
