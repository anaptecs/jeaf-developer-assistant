package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PullRequestsViewTest {
  private PullRequestsView view;

  @BeforeEach
  void openView( ) throws Exception {
    ui(( ) -> {
      IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
      if (PlatformUI.getWorkbench().getIntroManager().getIntro() != null) {
        PlatformUI.getWorkbench().getIntroManager().closeIntro(PlatformUI.getWorkbench().getIntroManager().getIntro());
      }
      view = (PullRequestsView) page.showView(PullRequestsView.ID);
      page.setPartState(page.findViewReference(PullRequestsView.ID), IWorkbenchPage.STATE_MAXIMIZED);
    });
    waitForDescription("0 open pull requests in 0 repositories");
  }

  @AfterEach
  void closeView( ) throws Exception {
    ui(( ) -> view.getSite().getPage().hideView(view));
  }

  @Test
  void pullRequestsAndFilters( ) throws Exception {
    ui(( ) -> {
      view.show(new LoadResult(List.of(pullRequest(1, false, true, false), pullRequest(2, true, false, false),
          pullRequest(3, false, false, true)), List.of(), workspace()));

      assertEquals(List.of("#1 Title 1", "#2 Title 2 (Draft)", "#3 Title 3"), titles());
      assertTrue(view.getContentDescription().startsWith("3 open pull requests in 2 repositories, loaded at "));
      assertFalse(problemsText().getVisible());

      toggle("Created by me");
      assertEquals(List.of("#1 Title 1"), titles());
      assertTrue(view.getContentDescription().startsWith("1 of 3 open pull requests"));
      toggle("Waiting for my review");
      assertEquals(List.of("#1 Title 1", "#3 Title 3"), titles());
      toggle("Created by me");
      assertEquals(List.of("#3 Title 3"), titles());
    });
  }

  @Test
  void problems( ) throws Exception {
    ui(( ) -> {
      view.show(new LoadResult(List.of(pullRequest(1, false, false, false)),
          List.of("github.com: Login stored in EGit was rejected (HTTP 401).", "git.example.org: Server can't be reached."),
          workspace()));
      Text problems = problemsText();
      assertTrue(problems.getVisible());
      assertTrue(problems.getSize().y > 0);
      assertEquals(2, problems.getText().lines().count());
      assertEquals(1, titles().size());

      view.show(new LoadResult(List.of(), List.of(), workspace()));
      assertFalse(problems.getVisible());
    });
  }

  private static WorkspaceRepositories workspace( ) {
    URI server = URI.create("https://github.com");
    return new WorkspaceRepositories(Map.of(new RemoteRepository(ServerType.GITHUB, server, "anaptecs", "a"), List.of(),
        new RemoteRepository(ServerType.GITHUB, server, "anaptecs", "b"), List.of()), Set.of());
  }

  private static PullRequest pullRequest( int number, boolean draft, boolean createdByMe,
      boolean waitingForMyReview ) {
    RemoteRepository repository =
        new RemoteRepository(ServerType.GITHUB, URI.create("https://github.com"), "anaptecs", "jeaf-generator");
    return new PullRequest(repository, number, "Title " + number, "jane", "feature/x", "main",
        Instant.parse("2026-12-20T10:15:00Z"), draft, false, "https://github.com/anaptecs/jeaf-generator/pull/" + number,
        createdByMe, waitingForMyReview);
  }

  private List<String> titles( ) {
    return Stream.of(table().getItems()).map((TableItem item) -> item.getText(1)).toList();
  }

  private void toggle( String text ) {
    IAction action = Stream.of(view.getViewSite().getActionBars().getToolBarManager().getItems())
        .filter(ActionContributionItem.class::isInstance).map(item -> ((ActionContributionItem) item).getAction())
        .filter(candidate -> text.equals(candidate.getText())).findFirst().orElseThrow();
    action.setChecked(!action.isChecked());
    action.run();
  }

  private Table table( ) {
    return ((TableViewer) view.getSite().getSelectionProvider()).getTable();
  }

  private Text problemsText( ) {
    return Stream.of(table().getParent().getParent().getChildren()).filter(Text.class::isInstance)
        .map(Text.class::cast).findFirst().orElseThrow();
  }

  private void waitForDescription( String expected ) throws Exception {
    long end = System.currentTimeMillis() + 10000;
    String[] description = new String[1];
    do {
      Thread.sleep(50);
      ui(( ) -> description[0] = view.getContentDescription());
    }
    while (!description[0].startsWith(expected) && System.currentTimeMillis() < end);
    assertTrue(description[0].startsWith(expected), description[0]);
  }

  private interface UITask {
    void run( ) throws Exception;
  }

  private static void ui( UITask task ) throws Exception {
    Throwable[] error = new Throwable[1];
    Display display = PlatformUI.getWorkbench().getDisplay();
    display.syncExec(( ) -> {
      try {
        task.run();
      }
      catch (Throwable e) {
        error[0] = e;
      }
    });
    if (error[0] instanceof Error e) {
      throw e;
    }
    if (error[0] instanceof Exception e) {
      throw e;
    }
  }
}
