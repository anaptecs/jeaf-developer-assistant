package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.eclipse.jface.resource.FontRegistry;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Builds;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Label;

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
    waitForDescription("0 repositories, loaded at ");
  }

  @AfterEach
  void closeView( ) throws Exception {
    ui(( ) -> view.getSite().getPage().hideView(view));
  }

  @Test
  void tabs( ) throws Exception {
    ui(( ) -> {
      assertEquals(List.of("To Review (0)", "Created by Me (0)", "All (0)"), tabTitles());
      view.show(new LoadResult(List.of(pullRequest(1, false, true, false), pullRequest(2, true, false, false),
          pullRequest(3, false, false, true)), List.of(), workspace()));

      assertEquals(List.of("To Review (1)", "Created by Me (1)", "All (3)"), tabTitles());
      assertEquals(0, tabFolder().getSelectionIndex());
      assertEquals(List.of("Title 3"), titles(0));
      assertEquals(List.of("Title 1"), titles(1));
      assertEquals(List.of("Title 1", "Title 2", "Title 3"), titles(2));
      assertTrue(view.getContentDescription().startsWith("2 repositories, loaded at "));
      assertFalse(problemsText().getVisible());

      // Refresh keeps the tab
      tabFolder().setSelection(2);
      view.show(new LoadResult(List.of(), List.of(), workspace()));
      assertEquals(2, tabFolder().getSelectionIndex());
      assertEquals(List.of(), titles(2));
    });
  }

  @Test
  void toolTip( ) throws Exception {
    ui(( ) -> {
      PullRequestLabelProvider labelProvider = new PullRequestLabelProvider(table(0), null);
      String[] lines = labelProvider.getToolTipText(pullRequest(1, false, false, false)).split("\n");
      assertEquals("Title 1", lines[0]);
      assertEquals("feature/x → main", lines[1]);
      assertTrue(lines[2].startsWith("Updated "), lines[2]);
      assertEquals(List.of("Approved by Anna, Carl", "Changes requested by Ben",
          "Builds: 4, latest failed"), List.of(lines).subList(3, lines.length));
    });
  }

  @Test
  void builds( ) throws Exception {
    assertEquals("✗ 3 builds", PullRequestLabelProvider.builds(pullRequest(new Builds(3, CheckState.FAILED))).text());
    assertEquals("● 2 builds", PullRequestLabelProvider.builds(pullRequest(new Builds(2, CheckState.RUNNING))).text());
    assertEquals("✓ 1 build", PullRequestLabelProvider.builds(pullRequest(new Builds(1, CheckState.SUCCESSFUL))).text());
    assertEquals("No builds", PullRequestLabelProvider.builds(pullRequest(Builds.NONE)).text());
    // Builds could not be loaded
    assertNull(PullRequestLabelProvider.builds(pullRequest(null)));
    ui(( ) -> {
      PullRequestLabelProvider labelProvider = new PullRequestLabelProvider(table(0), null);
      assertTrue(labelProvider.getToolTipText(pullRequest(Builds.NONE)).endsWith("\nNo builds"));
      assertFalse(labelProvider.getToolTipText(pullRequest(null)).toLowerCase().contains("builds"));
    });
  }

  @Test
  void fonts( ) throws Exception {
    FontRegistry fonts = JFaceResources.getFontRegistry();
    ui(( ) -> {
      FontData[] tabFont = fonts.getFontData(EclipseFonts.TAB_FONT);
      try {
        fonts.put(EclipseFonts.TAB_FONT, new FontData[] { new FontData(tabFont[0].getName(), 21, SWT.NORMAL) });
        assertEquals(21, tabFolder().getFont().getFontData()[0].getHeight());
      }
      finally {
        fonts.put(EclipseFonts.TAB_FONT, tabFont);
      }
    });

    // Eclipse changes the font of the table after it was created
    ui(( ) -> {
      Table table = table(0);
      GC gc = new GC(table);
      Font large = new Font(table.getDisplay(), tableFont(table).getName(), 30, SWT.NORMAL);
      try {
        PullRequestLabelProvider labelProvider = new PullRequestLabelProvider(table, null);
        int height = measure(labelProvider, gc);
        table.setFont(large);
        assertTrue(measure(labelProvider, gc) > height);
        assertEquals(29, gc.getFont().getFontData()[0].getHeight());
      }
      finally {
        table.setFont(null);
        large.dispose();
        gc.dispose();
      }
    });
  }

  private static FontData tableFont( Table table ) {
    return table.getFont().getFontData()[0];
  }

  private static int measure( PullRequestLabelProvider labelProvider, GC gc ) {
    Event event = new Event();
    event.gc = gc;
    labelProvider.measure(event, null);
    return event.height;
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
      assertEquals(1, titles(2).size());

      view.show(new LoadResult(List.of(), List.of(), workspace()));
      assertFalse(problems.getVisible());
    });
  }

  private static WorkspaceRepositories workspace( ) {
    URI server = URI.create("https://github.com");
    return new WorkspaceRepositories(Map.of(new RemoteRepository(ServerType.GITHUB, server, "anaptecs", "a"), List.of(),
        new RemoteRepository(ServerType.GITHUB, server, "anaptecs", "b"), List.of()), Set.of());
  }

  private static PullRequest pullRequest( Builds builds ) {
    return pullRequest(1, false, false, false, builds);
  }

  private static PullRequest pullRequest( int number, boolean draft, boolean createdByMe,
      boolean waitingForMyReview ) {
    return pullRequest(number, draft, createdByMe, waitingForMyReview, new Builds(4, CheckState.FAILED));
  }

  private static PullRequest pullRequest( int number, boolean draft, boolean createdByMe, boolean waitingForMyReview,
      Builds builds ) {
    RemoteRepository repository =
        new RemoteRepository(ServerType.GITHUB, URI.create("https://github.com"), "anaptecs", "jeaf-generator");
    return new PullRequest(repository, number, "Title " + number, "jane", "feature/x", "main",
        Instant.parse("2026-12-20T10:15:00Z"), draft, false, "https://github.com/anaptecs/jeaf-generator/pull/" + number,
        createdByMe, waitingForMyReview, Instant.parse("2026-12-19T10:15:00Z"), "",
        new PullRequestSummary(List.of(new Label("bug", "d73a4a")), List.of("Anna", "Carl"), List.of("Ben"),
            builds, 2));
  }

  private List<String> titles( int tab ) {
    return Stream.of(table(tab).getItems()).map(TableItem::getText).toList();
  }

  private List<String> tabTitles( ) {
    return Stream.of(tabFolder().getItems()).map(CTabItem::getText).toList();
  }

  private Table table( int tab ) {
    return (Table) ((Composite) tabFolder().getItem(tab).getControl()).getChildren()[0];
  }

  private CTabFolder tabFolder( ) {
    return controls(view.getSite().getShell()).filter(CTabFolder.class::isInstance).map(CTabFolder.class::cast)
        .filter(folder -> folder.getItemCount() > 0 && folder.getItem(0).getText().startsWith("To Review"))
        .findFirst().orElseThrow();
  }

  private static Stream<Control> controls( Composite parent ) {
    return Stream.of(parent.getChildren()).flatMap(control -> Stream.concat(Stream.of(control),
        control instanceof Composite composite ? controls(composite) : Stream.empty()));
  }

  private Text problemsText( ) {
    return Stream.of(tabFolder().getParent().getChildren()).filter(Text.class::isInstance).map(Text.class::cast)
        .findFirst().orElseThrow();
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
