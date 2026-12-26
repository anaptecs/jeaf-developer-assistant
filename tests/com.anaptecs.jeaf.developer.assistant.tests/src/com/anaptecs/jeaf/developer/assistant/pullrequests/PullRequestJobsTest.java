package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.eclipse.compare.CompareConfiguration;
import org.eclipse.compare.structuremergeviewer.Differencer;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.resource.FontRegistry;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.custom.ST;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.swt.widgets.TreeItem;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.forms.widgets.ExpandableComposite;
import org.eclipse.ui.forms.widgets.Hyperlink;
import org.eclipse.ui.forms.widgets.Twistie;
import org.eclipse.ui.actions.ActionFactory;
import org.eclipse.ui.intro.IIntroManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.anaptecs.jeaf.developer.assistant.UI;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Request;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.BranchDeletion;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeMethod;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MessageType;
import com.anaptecs.jeaf.live.markdown.MarkdownText;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Tests the jobs with a project in the workspace.
 */
class PullRequestJobsTest {
  private static final Logins NO_LOGINS = server -> Optional.empty();

  private static final PullRequest PULL_REQUEST = PullRequestBranchTest.pullRequest(false);

  @TempDir
  Path folder;

  private Git clone;

  private LocalRepository local;

  private IProject project;

  private String headCommit;

  @BeforeAll
  static void measureFileSystemFirst( ) {
    PullRequestBranchTest.measureFileSystemFirst();
  }

  @BeforeEach
  void createProject( ) throws Exception {
    try (Git server = Git.init().setInitialBranch("main").setDirectory(folder.resolve("server").toFile()).call()) {
      PullRequestBranchTest.commit(server, "project/Hello.java", "class Hello {\n  int a = 1;\n}\n");
      clone = Git.cloneRepository().setURI(folder.resolve("server").toUri().toString())
          .setDirectory(folder.resolve("clone").toFile()).call();
      server.checkout().setCreateBranch(true).setName(PULL_REQUEST.sourceBranch()).call();
      PullRequestBranchTest.commit(server, "project/Hello.java", "class Hello {\n  int a = 2;\n  int b = 3;\n}\n");
      headCommit = PullRequestBranchTest.commit(server, "project/docs/Added.txt", "added\n").name();
    }
    local = new LocalRepository(clone.getRepository().getDirectory(), clone.getRepository().getWorkTree(), "origin");
    project = ResourcesPlugin.getWorkspace().getRoot().getProject("project");
    IProjectDescription description = ResourcesPlugin.getWorkspace().newProjectDescription("project");
    description.setLocationURI(folder.resolve("clone/project").toUri());
    project.create(description, null);
    project.open(null);
  }

  /**
   * The welcome page would cover the editors, so that their pages have no height.
   */
  @BeforeEach
  void closeWelcomePage( ) {
    ui(( ) -> {
      IIntroManager welcome = PlatformUI.getWorkbench().getIntroManager();
      welcome.closeIntro(welcome.getIntro());
    });
  }

  @AfterEach
  void deleteProject( ) throws Exception {
    // Also after failed tests
    ui(( ) -> {
      PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().closeAllEditors(false);
      PullRequestOverview.getSettings().put(PullRequestOverview.STATUS_WIDTH, (String) null);
    });
    project.delete(IResource.NEVER_DELETE_PROJECT_CONTENT, null);
    clone.close();
  }

  @Test
  void checkOut( ) throws Exception {
    IStatus status = checkOutJob().run(new NullProgressMonitor());
    assertTrue(status.isOK(), status.toString());
    assertEquals(PULL_REQUEST.sourceBranch(), clone.getRepository().getBranch());
    // Project was refreshed
    assertTrue(project.getFile("docs/Added.txt").exists());
    IFile changed = project.getFile("Hello.java");
    assertTrue(changed.isSynchronized(IResource.DEPTH_ZERO));
    try (InputStream content = changed.getContents()) {
      assertTrue(new String(content.readAllBytes()).contains("int b"));
    }
  }

  @Test
  void localChanges( ) throws Exception {
    PullRequestBranchTest.write(clone, "project/Hello.java", "local change");
    IStatus status = checkOutJob().run(new NullProgressMonitor());
    assertEquals(IStatus.ERROR, status.getSeverity());
    assertEquals("Branch feature/x was not checked out, because these files contain local changes:\nproject/Hello.java",
        status.getMessage());
    assertEquals("main", clone.getRepository().getBranch());
  }

  @Test
  void openPullRequest( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(details()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> {
        assertEquals("#7 Title", editor.getTitle());
        assertEquals(List.of("Overview", "Changes"), Stream.of(tabs.getItems()).map(CTabItem::getText).toList());
        assertEquals(0, tabs.getSelectionIndex());
        Tree files = find(tabs, Tree.class, tree -> true);
        assertEquals(List.of("project", "project/docs"), Stream.of(files.getItems()).map(TreeItem::getText).toList());
        assertEquals(List.of("> Hello.java (2)"),
            Stream.of(files.getItem(0).getItems()).map(TreeItem::getText).toList());
        assertEquals("> Hello.java (2)", files.getSelection()[0].getText());
        CompareConfiguration icons = new CompareConfiguration();
        assertSame(icons.getImage(FileIcons.getModified("Hello.java"), Differencer.NO_CHANGE),
            files.getItem(0).getItem(0).getImage());
        assertSame(icons.getImage(FileIcons.get("Added.txt"), Differencer.ADDITION),
            files.getItem(1).getItem(0).getImage());
        icons.dispose();
      });
      ui(( ) -> assertTrue(overviewTexts(tabs).contains("**Important** change")));
      ui(( ) -> {
        tabs.setSelection(1);
        editor.setFocus();
        Tree files = find(tabs, Tree.class, tree -> true);
        assertSame(files.getItem(0), files.getTopItem());
      });
      close(editor);
    }
  }

  @Test
  void branches( ) {
    ui(( ) -> {
      checkBranches("feature/x", true);
      // Shortened to the width of the header
      checkBranches("feature/" + "x".repeat(150), false);
    });
  }

  private static void checkBranches( String sourceBranch, boolean sameLine ) {
    PullRequest pullRequest = new PullRequest(PULL_REQUEST.repository(), 7, "<a>Title</a> & more", "jane", sourceBranch, "main", "", "",
        Instant.EPOCH, true, false, "", false, false, Instant.EPOCH, "", null);
    Shell shell = new Shell();
    shell.setLayout(new FillLayout());
    try {
      // The clipboard of the system must not be changed by a test
      List<String> clipboard = new ArrayList<>();
      PullRequestHeader header =
          new PullRequestHeader(shell, new PullRequestSession(pullRequest, null, null), clipboard::add);
      shell.setSize(700, 300);
      // The header requests its layout, which is done by the event loop
      while (shell.getDisplay().readAndDispatch()) {
        assertFalse(shell.isDisposed());
      }
      Hyperlink number = find(header, Hyperlink.class, link -> true);
      Label title = find(header, Label.class, label -> label.getText().equals("<a>Title</a> && more"));
      assertEquals("#7", number.getText());
      assertFalse(number.isUnderlined());
      assertEquals(SWT.BOLD, title.getFont().getFontData()[0].getStyle() & SWT.BOLD);
      assertEquals(title.getFont(), number.getFont());
      assertTrue(find(header, Badge.class, badge -> badge.getText().equals("Draft")) != null);
      Badge source = find(header, Badge.class, badge -> badge.getText().equals(sourceBranch));
      Badge target = find(header, Badge.class, badge -> badge.getText().equals("main"));
      assertEquals(sameLine, source.getLocation().y == target.getLocation().y);
      assertTrue(source.getSize().x > 0);
      assertTrue(source.getSize().x <= source.getParent().getClientArea().width);
      assertTrue(target.getLocation().y + target.getSize().y <= target.getParent().getSize().y);

      Event click = new Event();
      click.button = 1;
      for (Control control : List.of(find(header, Label.class, label -> label.getText().equals("anaptecs/a:")), source, target)) {
        control.notifyListeners(SWT.MouseUp, click);
      }
      assertEquals(List.of("https://github.com/anaptecs/a.git", sourceBranch, "main"), clipboard);
    }
    finally {
      shell.dispose();
    }
  }

  @Test
  void openBeforeDetailsAreLoaded( ) throws Exception {
    CountDownLatch answer = new CountDownLatch(1);
    try (FakeServer server = new FakeServer(request -> {
      await(answer);
      return Response.ok(details());
    })) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabsWhileLoading(editor);
      // Inactive windows have no focus
      ui(( ) -> {
        tabs.getShell().forceActive();
        editor.setFocus();
      });
      // Changes don't wait for the details
      waitFor(( ) -> find(tabs, Tree.class, tree -> true).getItemCount() == 2, "Files are not shown");
      ui(( ) -> {
        assertEquals("Loading details...", find(tabs, Text.class, Text::getVisible).getText());
        assertEquals("> Hello.java", find(tabs, Tree.class, tree -> true).getSelection()[0].getText());
        assertEquals(List.of(), enabledActions(tabs));
      });

      answer.countDown();
      assertSame(tabs, tabs(editor));
      // The tabs would draw a frame around the title
      ui(( ) -> {
        assertNotSame(tabs, tabs.getDisplay().getFocusControl());
      });
      // Keys scroll the overview. The window may become inactive if another program is used during the test.
      waitFor(( ) -> tabs.getDisplay().getFocusControl() == find(tabs, ScrolledColumn.class, column -> true).getBody()
          || tabs.getDisplay().getActiveShell() != tabs.getShell(), "Overview has no focus");
      ui(( ) -> assertEquals("> Hello.java (2)", find(tabs, Tree.class, tree -> true).getSelection()[0].getText()));
      close(editor);
    }
  }

  @Test
  void openFetchedPullRequest( ) throws Exception {
    PullRequest pullRequest = fetchPullRequest();
    // Another fetch would fail
    clone.remoteSetUrl().setRemoteName("origin").setRemoteUri(new URIish(folder.resolve("missing").toUri().toString())).call();
    try (FakeServer server = new FakeServer(request -> Response.ok(details(headCommit, pullRequest.targetCommit())))) {
      assertEquals(List.of("project/Hello.java", "project/docs/Added.txt"), openAndGetFiles(pullRequest, server));
    }
  }

  @Test
  void openWithOutdatedList( ) throws Exception {
    PullRequest pullRequest = fetchPullRequest();
    try (Git git = Git.open(folder.resolve("server").toFile())) {
      String newCommit = PullRequestBranchTest.commit(git, "project/docs/New.txt", "new\n").name();
      try (FakeServer server = new FakeServer(request -> Response.ok(details(newCommit, pullRequest.targetCommit())))) {
        assertEquals(List.of("project/Hello.java", "project/docs/Added.txt", "project/docs/New.txt"),
            openAndGetFiles(pullRequest, server));
      }

      // First commit of the source branch is now part of the target branch
      PullRequest nextPullRequest = fetchPullRequest();
      git.checkout().setName("main").call();
      String target = git.merge().include(git.getRepository().resolve(headCommit + "~1")).call().getNewHead().name();
      try (FakeServer server = new FakeServer(request -> Response.ok(details(newCommit, target)))) {
        assertEquals(List.of("project/docs/Added.txt", "project/docs/New.txt"), openAndGetFiles(nextPullRequest, server));
      }
    }
  }

  /**
   * @return Pull request with the commits that were fetched.
   */
  private PullRequest fetchPullRequest( ) throws Exception {
    new PullRequestBranch(PULL_REQUEST, local).fetch(NO_LOGINS);
    return PullRequestBranchTest.pullRequest(false,
        clone.getRepository().resolve("origin/" + PULL_REQUEST.sourceBranch()).name(),
        clone.getRepository().resolve("origin/main").name());
  }

  private String details( String sourceCommit, String targetCommit ) {
    return details().replace(headCommit, sourceCommit).replace("fedcba", targetCommit);
  }

  /**
   * @return Files that are shown after details and changes were loaded.
   */
  private List<String> openAndGetFiles( PullRequest pullRequest, FakeServer server ) throws Exception {
    open(pullRequest, server, uri -> Optional.of(new ServerLogin("user", "token")), ( ) -> {
    });
    IEditorPart editor = waitForEditor();
    CTabFolder tabs = tabs(editor);
    // Outdated changes are replaced by a job
    waitFor(( ) -> Job.getJobManager().find(null).length == 0
        || Stream.of(Job.getJobManager().find(null)).noneMatch(job -> job.getName().startsWith("Loading changes of pull")),
        "Changes were not loaded");
    // Its result may still have to be shown
    ui(( ) -> {
    });
    List<String> files = getInUI(( ) -> {
      assertTrue(enabledActions(tabs).contains("Refresh"));
      assertNull(find(tabs.getParent(), Label.class,
          label -> label.getVisible() && label.getText().contains(PullRequestServer.NEW_COMMITS)));
      return Stream.of(find(tabs, Tree.class, tree -> true).getItems())
          .flatMap(folder -> Stream.of(folder.getItems()).map(item -> folder.getText() + "/"
              + item.getText().replaceAll("^> | \\(\\d+\\)$", ""))).toList();
    });
    close(editor);
    return files;
  }

  @Test
  void earlierBuilds( ) throws Exception {
    AtomicBoolean available = new AtomicBoolean();
    try (FakeServer server = new FakeServer(request -> request.resource().contains("/commits/older") && !available.get()
        ? new Response(503, "") : BitbucketServerTest.answerDetails(request))) {
      PullRequest pullRequest = new PullRequest(
          new RemoteRepository(ServerType.BITBUCKET_DATA_CENTER, server.uri(), "team", "jobs"), 1, "Title", "jane",
          PULL_REQUEST.sourceBranch(), "main", "", "", Instant.EPOCH, false, false, "https://git.example.org/pr/1", false,
          false, Instant.EPOCH, "", PullRequestSummary.EMPTY);
      open(pullRequest, server, uri -> Optional.of(new ServerLogin("user", "secret")), ( ) -> {
      });
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> {
        ExpandableComposite section = TestControls.section(tabs, "1 earlier build");
        assertEquals(0, earlierBuildRequests(server));
        TestControls.toggle(section);
        assertTrue(overviewTexts(tabs).contains("Loading..."));
      });
      waitFor(( ) -> overviewTexts(tabs).contains("Unable to load the builds: Server answered with HTTP 503."),
          "Error is not shown");
      // Next try
      available.set(true);
      ui(( ) -> {
        ExpandableComposite section = TestControls.section(tabs, "1 earlier build");
        TestControls.toggle(section);
        TestControls.toggle(section);
      });
      waitFor(( ) -> !TestControls.links(tabs, "Build #0").isEmpty(), "Builds are not shown");
      assertEquals(2, earlierBuildRequests(server));

      // Not loaded again
      ui(( ) -> {
        ExpandableComposite section = TestControls.section(tabs, "1 earlier build");
        TestControls.toggle(section);
        assertEquals(List.of(), TestControls.links(tabs, "Build #0"));
        TestControls.toggle(section);
        assertEquals(1, TestControls.links(tabs, "Build #0").size());
      });
      assertEquals(2, earlierBuildRequests(server));
      close(editor);
    }
  }

  private static long earlierBuildRequests( FakeServer server ) {
    return server.requests.stream().filter(request -> request.resource().contains("/commits/older")).count();
  }

  private static void await( CountDownLatch latch ) {
    try {
      assertTrue(latch.await(10, TimeUnit.SECONDS));
    }
    catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void mergeStateIsShownLater( ) throws Exception {
    CountDownLatch checked = new CountDownLatch(1);
    try (FakeServer server = new FakeServer(request -> {
      if (request.body().contains("bodyHTML")) {
        return Response.ok(details().replace("\"mergeable\": \"MERGEABLE\"", "\"mergeable\": \"UNKNOWN\""));
      }
      await(checked);
      return Response.ok(GitHubServerTest.state("CLEAN", headCommit));
    })) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> assertTrue(overviewTexts(tabs).contains("Checking...")));
      ui(( ) -> assertEquals(List.of("Submit Review", "Withdraw Review", "Refresh"), enabledActions(tabs)));

      checked.countDown();
      waitFor(( ) -> overviewTexts(tabs).contains("Can be merged"), "Merge state is not shown");
      ui(( ) -> assertEquals(List.of("Submit Review", "Withdraw Review", "Merge...", "Refresh"), enabledActions(tabs)));
      close(editor);
    }
  }

  @Test
  void showThreadBeforeFilesAreLoaded( ) throws Exception {
    PullRequestDetails details;
    try (FakeServer server = new FakeServer(request -> Response.ok(details()))) {
      details = new GitHubServer(new JsonClient(), server.uri()).loadDetails(PULL_REQUEST, new ServerLogin("user", "token"));
    }
    PullRequestBranch branch = new PullRequestBranch(PULL_REQUEST, local);
    branch.fetch(NO_LOGINS);
    List<ChangedFile> files = branch.changes();
    String thread = details.threads().stream().filter(other -> other.anchor() != null).findFirst().orElseThrow().id();
    PullRequestSession session = new PullRequestSession(PULL_REQUEST, null, null);
    PullRequestChanges[] changes = new PullRequestChanges[1];
    try {
      ui(( ) -> {
        Shell shell = new Shell();
        shell.setLayout(new FillLayout());
        shell.setSize(1000, 700);
        changes[0] = new PullRequestChanges(shell, session);
        shell.open();
        session.setDetails(new Loaded<>(details, null));
        changes[0].showThread(thread);
        session.setFiles(new Loaded<>(files, null), headCommit);
      });
      waitFor(( ) -> isExpanded(changes[0]), "Comment is not shown");
    }
    finally {
      ui(( ) -> changes[0].getShell().dispose());
    }
  }

  @Test
  void reviewPullRequest( ) throws Exception {
    AtomicReference<String> currentCommit = new AtomicReference<>(headCommit);
    AtomicInteger changes = new AtomicInteger();
    try (FakeServer server = new FakeServer(
        request -> Response.ok(GitHubServerTest.DETAILS.replace("abcdef", currentCommit.get())))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")), changes::incrementAndGet);
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      // Changes were already requested by the user, merge is blocked
      ui(( ) -> assertEquals(List.of("Submit Review", "Withdraw Review", "Refresh"), enabledActions(tabs)));

      UI.runWithDialog(( ) -> {
        click(tabs, "Submit Review");
        // No further changes until the answer is there
        assertEquals(List.of(), enabledActions(tabs));
      }, ( ) -> {
        Shell dialog = reviewDialog();
        find(dialog, MarkdownText.class, MarkdownText::getEditable).replaceMarkdown(0, 0, "Nice");
        choose(dialog, "Approve");
        press(dialog, "Submit Review");
      });
      waitFor(( ) -> changes.get() == 1, "Listener was not called");
      assertEquals(1, server.requests.stream().filter(request -> request.body().contains("\"event\":\"APPROVE\",\"body\":\"Nice\"")).count());
      ui(( ) -> assertEquals(List.of("Submit Review", "Withdraw Review", "Refresh"), enabledActions(tabs)));

      // Tab Changes still shows the old commits
      currentCommit.set("123456");
      ui(( ) -> click(tabs, "Refresh"));
      waitFor(( ) -> enabledActions(tabs).contains("Refresh"), "Details were not loaded");
      ui(( ) -> assertEquals(List.of("Submit Review", "Withdraw Review", "Refresh"), enabledActions(tabs)));
      waitFor(( ) -> find(tabs.getParent(), Label.class,
          label -> label.getVisible() && label.getText().contains(PullRequestServer.NEW_COMMITS)) != null, "Hint is not shown");
      UI.runWithDialog(( ) -> click(tabs, "Submit Review"), ( ) -> {
        assertFalse(find(reviewDialog(), Button.class, button -> "Approve".equals(button.getText())).getEnabled());
        press(reviewDialog(), IDialogConstants.CANCEL_LABEL);
      });
      // Only for changes on the server
      assertEquals(1, changes.get());
      close(editor);
    }
  }

  private static int fontSize( Control control ) {
    return control.getFont().getFontData()[0].getHeight();
  }

  @Test
  void followFontsOfEclipse( ) throws Exception {
    FontRegistry fonts = JFaceResources.getFontRegistry();
    FontData[] dialogFont = getInUI(( ) -> fonts.getFontData(JFaceResources.DIALOG_FONT));
    FontData[] textFont = getInUI(( ) -> fonts.getFontData(JFaceResources.TEXT_FONT));
    try (FakeServer server = new FakeServer(request -> Response.ok(details()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      CTabFolder tabs = tabs(waitForEditor());
      ui(( ) -> {
        tabs.getShell().setSize(1500, 800);
        IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        page.setPartState(page.getActivePartReference(), IWorkbenchPage.STATE_MAXIMIZED);
      });
      waitForFile(tabs, "class Hello {");
      DiffView diff = getInUI(( ) -> diff(tabs));
      int margin = getInUI(diff::getLeftMargin);
      int dialogSize = 19;

      // Without loading the page again
      ui(( ) -> {
        fonts.put(JFaceResources.DIALOG_FONT, new FontData[] { new FontData(dialogFont[0].getName(), dialogSize, SWT.NORMAL) });
        fonts.put(JFaceResources.TEXT_FONT, new FontData[] { new FontData("Courier", 21, SWT.NORMAL) });
      });
      ui(( ) -> {
        assertEquals(dialogSize, fontSize(tabs));
        assertEquals(dialogSize, fontSize(find(tabs.getParent(), Label.class, label -> label.getText().startsWith("Created by"))));
        assertEquals(21, fontSize(find(tabs.getParent(), Badge.class, badge -> true)));
        assertEquals(21, fontSize(TestControls.links(tabs, "bbb").get(0)));
        assertEquals(dialogSize, fontSize(find(tabs.getParent(), ToolBar.class, toolBar -> true)));
        assertEquals(dialogSize, fontSize(find(tabs.getItem(1).getControl(), Link.class, link -> true)));
      });
      ui(( ) -> {
        assertEquals("Courier", diff.getFont().getFontData()[0].getName());
        assertEquals(21, fontSize(diff));
        assertTrue(diff.getLeftMargin() > margin);
        assertEquals(dialogSize, fontSize(TestControls.links(diff, "Reply").isEmpty() ? find(diff, Badge.class, badge -> true)
            : TestControls.links(diff, "Reply").get(0)));
      });
    }
    finally {
      ui(( ) -> {
        fonts.put(JFaceResources.DIALOG_FONT, dialogFont);
        fonts.put(JFaceResources.TEXT_FONT, textFont);
      });
    }
  }

  @Test
  void commentLines( ) throws Exception {
    AtomicReference<String> error = new AtomicReference<>("Not allowed");
    try (FakeServer server = new FakeServer(request -> Response.ok(!request.body().contains("\"mutation(") ? details()
        : error.get() != null ? "{\"data\":{},\"errors\":[{\"message\":\"" + error.get() + "\"}]}"
            : "{\"data\":{\"addPullRequestReviewThread\":{\"thread\":{\"id\":\"T2\"}}}}"))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> tabs.setSelection(1));
      waitFor(( ) -> diff(tabs) != null && !TestControls.all(diff(tabs), LineThreadView.class).isEmpty(), "Comments are not shown");
      DiffView view = getInUI(( ) -> diff(tabs));
      ui(( ) -> {
        assertEquals(List.of("class Hello {", "  int a = 1;", "  int a = 2;", "  int b = 3;", "}"), view.getText().lines().toList());
        // Below the commented line
        assertFalse(view.getBlock(2).getChildren().length == 0);

        // From the removed to the added line
        TestControls.gutter(view, 1, 2);
        assertEquals(view.getLineBackground(1), view.getLineBackground(2));
        assertNotEquals(view.getLineBackground(2), view.getLineBackground(3));
        assertEquals(Set.of("Comment Now", "Add to Review", "Cancel"),
            TestControls.all(view, Button.class).stream().map(Button::getText).collect(Collectors.toSet()));
        assertFalse(TestControls.button(view, "Add to Review").getEnabled());
      });
      String text = "50% + \u00fc\n<b>\\";
      write(getInUI(( ) -> editor(tabs)), text);
      ui(( ) -> TestControls.press(view, "Add to Review"));
      waitFor(( ) -> TestControls.texts(view).contains("Not allowed"), "Error is not shown");
      JsonObject input = JsonParser.parseString(server.requests.stream().map(Request::body)
          .filter(body -> body.contains("\"mutation(")).findFirst().orElseThrow()).getAsJsonObject()
          .getAsJsonObject("variables").getAsJsonObject("input");
      input.remove("pullRequestId");
      assertEquals(JsonParser.parseString("""
          { "path": "project/Hello.java", "line": 2, "side": "RIGHT", "startLine": 2, "startSide": "LEFT",
            "body": "50% + \u00fc\\n<b>\\\\" }
          """), input);

      // Text is kept while another file is shown
      select(tabs, 1);
      waitForFile(tabs, "added");
      assertNull(getInUI(( ) -> editor(tabs)));
      select(tabs, 0);
      waitForFile(tabs, "class Hello {");
      ui(( ) -> {
        assertEquals(text, editor(tabs).getMarkdown());
        assertEquals(diff(tabs).getLineBackground(1), diff(tabs).getLineBackground(2));
      });

      error.set(null);
      ui(( ) -> TestControls.press(diff(tabs), "Add to Review"));
      waitFor(( ) -> editor(tabs) == null, "Editor was not closed");

      // Own comment, the conversation is resolved
      ui(( ) -> {
        TestControls.click(TestControls.all(diff(tabs), Twistie.class).get(0));
        TestControls.click(TestControls.links(diff(tabs), "Edit").get(0));
        assertEquals("Why?", editor(tabs).getMarkdown());
      });
      close(editor);
    }
  }

  @Test
  void commentIsNotSentWhileAnotherFileIsShown( ) throws Exception {
    CountDownLatch otherFile = new CountDownLatch(1);
    try (FakeServer server = new FakeServer(request -> {
      if (!request.body().contains("\"mutation(")) {
        return Response.ok(details());
      }
      await(otherFile);
      return Response.ok("{\"data\":{},\"errors\":[{\"message\":\"Not allowed\"}]}");
    })) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> tabs.setSelection(1));
      waitForFile(tabs, "class Hello {");
      ui(( ) -> TestControls.gutter(diff(tabs), 1, 1));
      write(getInUI(( ) -> editor(tabs)), "Text");
      ui(( ) -> TestControls.press(diff(tabs), "Comment Now"));
      select(tabs, 1);
      waitForFile(tabs, "added");
      otherFile.countDown();
      waitFor(( ) -> messageDialog() != null, "Error is not shown");
      ui(( ) -> {
        assertNotNull(find(messageDialog(), Label.class,
            label -> label.getText().startsWith("The comment on Hello.java was not sent.") && label.getText().endsWith("Not allowed")));
        messageDialog().close();
      });
      select(tabs, 0);
      waitForFile(tabs, "class Hello {");
      ui(( ) -> {
        assertEquals("Text", editor(tabs).getMarkdown());
        assertTrue(TestControls.button(diff(tabs), "Comment Now").getEnabled());
        assertTrue(TestControls.texts(diff(tabs)).contains("Not allowed"));
      });
      close(editor);
    }
  }

  private static Shell messageDialog( ) {
    return Stream.of(PlatformUI.getWorkbench().getDisplay().getShells()).filter(shell -> "Pull Request".equals(shell.getText()))
        .findFirst().orElse(null);
  }

  @Test
  void navigateDifferences( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(details()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      // Same action as the menu Navigate and its key
      IAction next = getInUI(( ) -> ((IEditorSite) editor.getSite()).getActionBars()
          .getGlobalActionHandler(ActionFactory.NEXT.getId()));
      ui(next::run);
      assertEquals(1, getInUI(tabs::getSelectionIndex));
      waitForFile(tabs, "class Hello {");
      assertEquals(List.of(), getInUI(( ) -> difference(tabs)));
      ui(next::run);
      assertEquals(List.of("int a = 1;", "int a = 2;", "int b = 3;"), getInUI(( ) -> difference(tabs)));

      // Next file with the button
      clickToolItem(tabs, "Next Difference");
      waitFor(( ) -> difference(tabs).equals(List.of("added")), "Next file is not shown");
      clickToolItem(tabs, "Next Difference");
      assertEquals(List.of("added"), getInUI(( ) -> difference(tabs)));
      clickToolItem(tabs, "Previous Difference");
      waitFor(( ) -> difference(tabs).size() == 3, "Previous file is not shown");
      close(editor);
    }
  }

  private static List<String> difference( CTabFolder tabs ) {
    return diff(tabs) == null ? List.of() : diff(tabs).getCurrentDifference().stream().map(row -> row.text().strip()).toList();
  }

  private static void clickToolItem( CTabFolder tabs, String text ) {
    ui(( ) -> Stream.of(find(tabs.getItem(1).getControl(), ToolBar.class, bar -> true).getItems())
        .filter(item -> text.equals(item.getToolTipText())).findFirst().orElseThrow()
        .notifyListeners(SWT.Selection, new Event()));
  }

  @Test
  void openCommentFromOverview( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(details()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      CTabFolder tabs = tabs(waitForEditor());
      // First while another file is shown, then again for the same file
      select(tabs, 1);
      waitForFile(tabs, "added");
      for (int i = 0; i < 2; i++) {
        ui(( ) -> TestControls.click(TestControls.links(tabs, "Hello.java:2").get(0)));
        waitFor(( ) -> isExpanded(diff(tabs)), "Comment is not shown");
        assertEquals(1, getInUI(tabs::getSelectionIndex));
        ui(( ) -> {
          TestControls.click(TestControls.all(diff(tabs), Twistie.class).get(0));
          assertFalse(isExpanded(diff(tabs)));
          tabs.setSelection(0);
        });
      }
    }
  }

  @Test
  void replyWithMention( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(details()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> tabs.setSelection(1));
      waitFor(( ) -> diff(tabs) != null && !TestControls.all(diff(tabs), Twistie.class).isEmpty(), "Comments are not shown");
      ui(( ) -> {
        TestControls.click(TestControls.all(diff(tabs), Twistie.class).get(0));
        TestControls.click(TestControls.links(diff(tabs), "Reply").get(0));
      });
      MarkdownText field = getInUI(( ) -> editor(tabs));
      write(field, "Hello @");
      waitFor(( ) -> proposals(field).equals(List.of("jane", "anna", "ben", "carl")), "People are not shown");
      ui(( ) -> {
        assertFalse(press(field, SWT.CR));
        assertEquals("Hello @jane ", field.getMarkdown());
        TestControls.press(diff(tabs), "Comment Now");
      });
      waitFor(( ) -> server.requests.stream().anyMatch(request -> request.body().contains("Hello @jane")), "Reply was not sent");
      close(editor);
    }
  }

  @Test
  void mentionPeopleInReview( ) throws Exception {
    AtomicReference<String> answer = new AtomicReference<>("{\"data\":{\"repository\":{\"mentionableUsers\":{\"nodes\":["
        + "{\"login\":\"berta\",\"name\":\"Berta\"},{\"login\":\"ben\",\"name\":\"Ben Smith\"}]}}}}");
    PullRequestDetails details = loadDetails();
    try (FakeServer server = new FakeServer(request -> Response.ok(answer.get()))) {
      PullRequestSession session = new PullRequestSession(PULL_REQUEST,
          new PullRequestLoader(uri -> Optional.of(new ServerLogin("user", "token")), server.uri()), null);
      ReviewDialog[] dialog = new ReviewDialog[1];
      ui(( ) -> {
        session.setDetails(new Loaded<>(details, null));
        dialog[0] = new ReviewDialog(PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell(), session,
            details, null, "");
        dialog[0].setBlockOnOpen(false);
        dialog[0].open();
      });
      try {
        MarkdownText comment = getInUI(( ) -> find(dialog[0].getShell(), MarkdownText.class, MarkdownText::getEditable));

        // Only the people of the pull request
        write(comment, "Hello @");
        waitFor(( ) -> proposals(comment).equals(List.of("jane", "anna", "ben", "carl")), "People are not shown");
        write(comment, "mail@");
        waitFor(( ) -> proposals(comment).isEmpty(), "List is not closed");
        assertEquals(0, server.requests.size());

        write(comment, "Hello @be");
        waitFor(( ) -> proposals(comment).equals(List.of("ben Ben Smith", "berta Berta")), "Users of the server are not shown");
        ui(( ) -> {
          assertFalse(press(comment, SWT.ARROW_DOWN));
          assertFalse(press(comment, SWT.CR));
          assertEquals("Hello @berta ", comment.getMarkdown());
          assertEquals(13, comment.getMarkdownSelection().x);
          assertEquals(List.of(), proposals(comment));
        });

        // Formatted text before the name, and Enter doesn't continue the list
        write(comment, "- **Hello** @be");
        waitFor(( ) -> !proposals(comment).isEmpty(), "People are not shown");
        ui(( ) -> {
          assertFalse(press(comment, SWT.CR));
          assertEquals("- **Hello** @ben ", comment.getMarkdown());
        });

        write(comment, "@be");
        waitFor(( ) -> !proposals(comment).isEmpty(), "People are not shown");
        ui(( ) -> {
          // Only closes the list
          Event escape = new Event();
          escape.detail = SWT.TRAVERSE_ESCAPE;
          escape.doit = true;
          comment.notifyListeners(SWT.Traverse, escape);
          assertFalse(escape.doit);
          assertFalse(press(comment, SWT.ESC));
          assertEquals(List.of(), proposals(comment));
          // Next one closes the dialog
          escape.doit = true;
          comment.notifyListeners(SWT.Traverse, escape);
          assertTrue(escape.doit);
        });

        answer.set("{\"data\":{\"repository\":null},\"errors\":[{\"path\":[\"repository\"],\"message\":\"Not allowed\"}]}");
        write(comment, "@x");
        waitFor(( ) -> proposals(comment).equals(List.of("Unable to search: Not allowed")), "Error is not shown");
        ui(( ) -> assertTrue(press(comment, SWT.CR)));
      }
      finally {
        ui(( ) -> dialog[0].close());
      }
    }
  }

  private static void write( MarkdownText field, String text ) {
    ui(( ) -> {
      field.replaceMarkdown(0, field.getMarkdown().length(), text);
      field.setMarkdownSelection(text.length(), 0);
    });
  }

  /**
   * @return <code>true</code> if the key is processed by the text field.
   */
  private static boolean press( MarkdownText field, int key ) {
    Event event = new Event();
    event.keyCode = key;
    event.character = key == SWT.CR ? SWT.CR : 0;
    event.doit = true;
    field.notifyListeners(ST.VerifyKey, event);
    return event.doit;
  }

  private static List<String> proposals( MarkdownText field ) {
    return Stream.of(field.getShell().getShells()).map(popup -> find(popup, Table.class, table -> true))
        .filter(Objects::nonNull).flatMap(table -> Stream.of(table.getItems())).map(TableItem::getText).toList();
  }

  /**
   * @return Shown file or <code>null</code>.
   */
  private static DiffView diff( CTabFolder tabs ) {
    return find(tabs.getItem(1).getControl(), DiffView.class, Control::getVisible);
  }

  /**
   * @return Visible text field or <code>null</code>.
   */
  private static MarkdownText editor( CTabFolder tabs ) {
    return TestControls.all(diff(tabs), MarkdownText.class).stream().filter(MarkdownText::getEditable).findFirst().orElse(null);
  }

  private static boolean isExpanded( Control root ) {
    return TestControls.all(root, Twistie.class).stream().anyMatch(Twistie::isExpanded);
  }

  private static void waitForFile( CTabFolder tabs, String firstLine ) throws Exception {
    waitFor(( ) -> diff(tabs) != null && diff(tabs).getLine(0).equals(firstLine), "File is not shown");
  }

  private static void select( CTabFolder tabs, int folder ) {
    ui(( ) -> {
      Tree files = find(tabs, Tree.class, tree -> true);
      TreeItem item = files.getItem(folder).getItem(0);
      files.setSelection(item);
      Event event = new Event();
      event.item = item;
      files.notifyListeners(SWT.Selection, event);
    });
  }

  /**
   * Details that match the commits of the test.
   */
  private String details( ) {
    return GitHubServerTest.DETAILS.replace("abcdef", headCommit).replace("src/A.java", "project/Hello.java")
        .replace("\"line\": 12, \"startLine\": 12", "\"line\": 2, \"startLine\": 2");
  }

  @Test
  void keepCommentAfterError( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(request.body().contains("\"mutation(")
        ? "{\"data\":null,\"errors\":[{\"message\":\"Not allowed.\"}]}" : details()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      UI.runWithDialog(( ) -> click(tabs, "Submit Review"), ( ) -> {
        find(reviewDialog(), MarkdownText.class, MarkdownText::getEditable).replaceMarkdown(0, 0, "**Why?**");
        press(reviewDialog(), "Submit Review");
      });
      waitFor(( ) -> enabledActions(tabs).contains("Refresh"), "Review was not finished");
      UI.runWithDialog(( ) -> click(tabs, "Submit Review"), ( ) -> {
        assertEquals("**Why?**", find(reviewDialog(), MarkdownText.class, MarkdownText::getEditable).getMarkdown());
        press(reviewDialog(), IDialogConstants.CANCEL_LABEL);
      });
      close(editor);
    }
  }

  @Test
  void requiredComment( ) throws Exception {
    PullRequestDetails details = loadDetails();
    ui(( ) -> {
      ReviewDialog dialog = new ReviewDialog(PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell(),
          new PullRequestSession(PULL_REQUEST, null, null), details, null, "");
      dialog.setBlockOnOpen(false);
      dialog.open();
      Shell shell = dialog.getShell();
      Button submit = find(shell, Button.class, button -> "Submit Review".equals(button.getText()));
      assertFalse(submit.getEnabled());
      choose(shell, "Approve");
      assertTrue(submit.getEnabled());
      choose(shell, "Request changes");
      assertFalse(submit.getEnabled());
      find(shell, MarkdownText.class, MarkdownText::getEditable).replaceMarkdown(0, 0, " Too long\nSplit it\n");
      assertTrue(submit.getEnabled());
      press(shell, "Submit Review");
      assertEquals(ReviewAction.REQUEST_CHANGES, dialog.getAction());
      assertEquals("Too long\nSplit it", dialog.getComment());
    });
  }

  private static PullRequestDetails loadDetails( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(GitHubServerTest.DETAILS))) {
      return new GitHubServer(new JsonClient(), server.uri()).loadDetails(PULL_REQUEST, new ServerLogin("user", "token"));
    }
  }

  private static Shell reviewDialog( ) {
    return Stream.of(PlatformUI.getWorkbench().getDisplay().getShells())
        .filter(shell -> "Submit Review".equals(shell.getText())).findFirst().orElseThrow();
  }

  private static void choose( Shell dialog, String text ) {
    Stream.of("Comment", "Approve", "Request changes").forEach(name -> {
      Button button = find(dialog, Button.class, choice -> name.equals(choice.getText()));
      button.setSelection(name.equals(text));
      button.notifyListeners(SWT.Selection, new Event());
    });
  }

  @Test
  void mergeDialog( ) throws Exception {
    MergeMethod squash = new MergeMethod("SQUASH", "Squash and merge", MessageType.COMPLETE, "Title (#7)\n\nText");
    MergeMethod rebase = new MergeMethod("REBASE", "Rebase and merge", MessageType.NONE, "");
    MergeOptions options = new MergeOptions(List.of(squash, rebase), BranchDeletion.OPTIONAL);
    ui(( ) -> {
      MergeDialog dialog = openDialog(options);
      Text message = find(dialog.getShell(), Text.class, Text::getEditable);
      assertEquals("Title (#7)\n\nText", message.getText().replace(message.getLineDelimiter(), "\n"));
      message.setText("Edited");
      Combo methods = find(dialog.getShell(), Combo.class, combo -> true);
      select(methods, 1);
      assertFalse(message.getEnabled());
      assertEquals("", message.getText());
      select(methods, 0);
      assertEquals("Edited", message.getText());
      Button deleteBranch = find(dialog.getShell(), Button.class, button -> button.getText().startsWith("Delete"));
      assertFalse(deleteBranch.getSelection());
      deleteBranch.setSelection(true);
      press(dialog.getShell(), "Merge");
      assertEquals(new MergeRequest(squash, "Edited", true), dialog.getRequest());

      // Branch is deleted by the server
      MergeDialog automatic = openDialog(new MergeOptions(List.of(rebase), BranchDeletion.AUTOMATIC));
      Button checkbox = find(automatic.getShell(), Button.class, button -> button.getText().startsWith("Delete"));
      assertTrue(checkbox.getSelection());
      assertFalse(checkbox.getEnabled());
      press(automatic.getShell(), "Merge");
      assertEquals(new MergeRequest(rebase, "", false), automatic.getRequest());

      MergeDialog cancelled = openDialog(options);
      press(cancelled.getShell(), IDialogConstants.CANCEL_LABEL);
      assertNull(cancelled.getRequest());
    });
  }

  private static MergeDialog openDialog( MergeOptions options ) {
    MergeDialog dialog = new MergeDialog(PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell(), PULL_REQUEST,
        options, List.of());
    dialog.setBlockOnOpen(false);
    dialog.open();
    return dialog;
  }

  private static void select( Combo combo, int index ) {
    combo.select(index);
    combo.notifyListeners(SWT.Selection, new Event());
  }

  private static void press( Shell dialog, String text ) {
    find(dialog, Button.class, button -> text.equals(button.getText())).notifyListeners(SWT.Selection,
        new Event());
  }

  private static void click( CTabFolder tabs, String action ) {
    buttons(tabs).filter(button -> action.equals(name(button))).findFirst().orElseThrow().notifyListeners(SWT.Selection,
        new Event());
  }

  /**
   * @return Buttons of the header.
   */
  private static Stream<ToolItem> buttons( CTabFolder tabs ) {
    return Stream.of(find(tabs.getParent(), ToolBar.class, buttons -> true).getItems())
        .filter(button -> button.getData() instanceof ActionContributionItem);
  }

  private static String name( ToolItem button ) {
    return ((ActionContributionItem) button.getData()).getAction().getText();
  }

  private static List<String> enabledActions( CTabFolder tabs ) {
    return buttons(tabs).filter(ToolItem::getEnabled).map(PullRequestJobsTest::name).toList();
  }

  @Test
  void openPullRequestWithProblems( ) throws Exception {
    clone.remoteSetUrl().setRemoteName("origin").setRemoteUri(new URIish("https://github.com/anaptecs/a.git")).call();
    try (FakeServer server = new FakeServer(request -> Response.ok("{}"))) {
      open(server, NO_LOGINS);
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> {
        assertEquals("Unable to load the details: No login stored in EGit for https://github.com.",
            find(tabs, Text.class, Text::getVisible).getText());
        assertEquals(List.of("Refresh"), enabledActions(tabs));
        assertEquals("Unable to load the changes: No login stored in EGit for https://github.com.",
            find(tabs.getItem(1).getControl(), Text.class, text -> true).getText());
      });
      close(editor);
    }
  }

  @Test
  void fileIcons( ) throws Exception {
    ui(( ) -> {
      Image plainFile = PlatformUI.getWorkbench().getSharedImages().getImage(ISharedImages.IMG_OBJ_FILE);
      assertSame(JFaceResources.getResources().get(PlatformUI.getWorkbench().getEditorRegistry()
          .findEditor("org.eclipse.jdt.ui.CompilationUnitEditor").getImageDescriptor()), FileIcons.get("Hello.java"));
      assertSame(plainFile, FileIcons.get("file.unknown-type"));
      // Opened by other programs
      assertSame(plainFile, FileIcons.get("document.pdf"));
    });
  }

  private void open( FakeServer server, Logins logins ) {
    open(server, logins, ( ) -> {
    });
  }

  private void open( FakeServer server, Logins logins, Runnable changeListener ) {
    open(PULL_REQUEST, server, logins, changeListener);
  }

  private void open( PullRequest pullRequest, FakeServer server, Logins logins, Runnable changeListener ) {
    ui(( ) -> PullRequestEditor.open(PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage(),
        new PullRequestSession(pullRequest, new PullRequestLoader(logins, server.uri()), changeListener), local, logins));
  }

  private static List<String> overviewTexts( CTabFolder tabs ) {
    return TestControls.texts(tabs.getItem(0).getControl());
  }

  /**
   * @return Tabs after details and changes were loaded.
   */
  private static CTabFolder tabs( IEditorPart editor ) throws Exception {
    CTabFolder tabs = tabsWhileLoading(editor);
    waitFor(( ) -> enabledActions(tabs).contains("Refresh"), "Pull request was not loaded");
    return tabs;
  }

  /**
   * Content of the editor is created later than the editor itself.
   */
  private static CTabFolder tabsWhileLoading( IEditorPart editor ) throws Exception {
    CTabFolder[] tabs = new CTabFolder[1];
    waitFor(( ) -> {
      tabs[0] = findTabs(editor.getSite().getShell());
      return tabs[0] != null;
    }, "Tabs were not created");
    return tabs[0];
  }

  private static void close( IEditorPart editor ) {
    ui(( ) -> editor.getSite().getPage().closeEditor(editor, false));
  }

  private CheckOutJob checkOutJob( ) {
    return new CheckOutJob(new PullRequestBranch(PULL_REQUEST, local), List.of(project), NO_LOGINS);
  }

  private static IEditorPart waitForEditor( ) throws Exception {
    IEditorPart[] editor = new IEditorPart[1];
    waitFor(( ) -> {
      editor[0] = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().getActiveEditor();
      return editor[0] != null;
    }, "Editor was not opened");
    return editor[0];
  }

  private static CTabFolder findTabs( Composite parent ) {
    return find(parent, CTabFolder.class,
        tabs -> tabs.getItemCount() > 0 && "Overview".equals(tabs.getItem(0).getText()));
  }

  /**
   * @return First matching control or <code>null</code>.
   */
  private static <T extends Control> T find( Control control, Class<T> type, Predicate<T> filter ) {
    if (type.isInstance(control) && filter.test(type.cast(control))) {
      return type.cast(control);
    }
    if (control instanceof Composite composite) {
      for (Control child : composite.getChildren()) {
        T match = find(child, type, filter);
        if (match != null) {
          return match;
        }
      }
    }
    return null;
  }

  private static void waitFor( Callable<Boolean> condition, String message ) throws Exception {
    long end = System.currentTimeMillis() + 10000;
    while (!getInUI(condition)) {
      assertTrue(System.currentTimeMillis() < end, message);
      Thread.sleep(50);
    }
  }

  private static void ui( UI.Task task ) {
    UI.run(task);
  }

  private static <T> T getInUI( Callable<T> task ) throws Exception {
    return PlatformUI.getWorkbench().getDisplay().syncCall(task::call);
  }
}
