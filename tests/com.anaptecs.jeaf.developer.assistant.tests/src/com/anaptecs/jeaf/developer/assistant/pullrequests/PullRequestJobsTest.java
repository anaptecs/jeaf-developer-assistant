package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.resource.FontRegistry;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.swt.SWT;
import org.eclipse.swt.browser.Browser;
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
import org.eclipse.ui.forms.widgets.Hyperlink;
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
import com.google.gson.Gson;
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
      Browser overview = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      waitFor(( ) -> overview.getText().contains("<b>Important</b> change"), "Details are not shown");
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
      Browser overview = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      waitFor(overview, "document.querySelector('.status')", "Details are not shown");
      if (Platform.OS.isMac()) {
        // Keys scroll the page. The window may become inactive if another program is used during the test.
        waitFor(( ) -> tabs.getDisplay().getFocusControl() == overview
            || tabs.getDisplay().getActiveShell() != tabs.getShell(), "Page has no focus");
      }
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
      Browser page = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      String section = "document.getElementById('earlier-builds')";
      waitFor(page, section + "?.textContent === '1 earlier buildLoading...'", "Number of builds is not shown");
      assertEquals(0, earlierBuildRequests(server));

      script(page, section + ".open = true");
      waitFor(page, section + ".textContent.includes('Unable to load the builds: Server answered with HTTP 503.')",
          "Error is not shown");
      // Next try
      available.set(true);
      script(page, section + ".open = false");
      waitFor(page, "!buildsRequested", "Error was not processed");
      script(page, section + ".open = true");
      waitFor(page, section + ".open && " + section + ".querySelector('a')?.textContent === 'Build #0'",
          "Builds are not shown");
      assertEquals(2, earlierBuildRequests(server));

      // Not loaded again
      script(page, section + ".open = false");
      script(page, section + ".open = true");
      assertEquals("true", script(page, "buildsRequested"));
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
      Browser overview = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      waitFor(overview, "document.querySelector('.merge')?.textContent.includes('Checking...')", "Details are not shown");
      ui(( ) -> assertEquals(List.of("Submit Review", "Withdraw Review", "Refresh"), enabledActions(tabs)));
      script(overview, "window.samePage = true");

      checked.countDown();
      waitFor(overview, "document.querySelector('.merge').textContent.includes('Can be merged')", "Merge state is not shown");
      // Scroll position would be lost if the page was loaded again
      assertEquals("true", script(overview, "window.samePage"));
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
      Browser page = getInUI(( ) -> find(changes[0], Browser.class, browser -> true));
      waitFor(page, "document.querySelector('.thread.shown')", "Comment is not shown");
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
      Browser overview = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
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

  @Test
  void resizeStatus( ) throws Exception {
    AtomicReference<String> reviewer = new AtomicReference<>("anna");
    try (FakeServer server =
        new FakeServer(request -> Response.ok(details().replace("\"anna\"", "\"" + reviewer.get() + "\"")))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> tabs.getShell().setSize(1500, 600));
      Browser page = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      String width = "Math.round(document.querySelector('.status').getBoundingClientRect().width)";
      String lines = "Math.max(...[...document.querySelectorAll('.status .list td')].map(cell => cell.getClientRects().length"
          + " && Math.round(cell.offsetHeight / 20)))";
      waitFor(page, "document.querySelector('.status')", "Details are not shown");
      int defaultWidth = Integer.parseInt(script(page, width));

      // Wide enough for one line
      reviewer.set("somebody with a long name (department and location)");
      ui(( ) -> click(tabs, "Refresh"));
      waitFor(page, "document.body.textContent.includes('somebody')", "Details were not loaded");
      int longWidth = Integer.parseInt(script(page, width));
      assertTrue(longWidth > defaultWidth, defaultWidth + " " + longWidth);
      assertEquals("1", script(page, lines));

      // Neither a small editor nor the divider make the lines shorter
      ui(( ) -> tabs.getShell().setSize(1100, 600));
      waitFor(page, "document.querySelector('.columns').clientWidth < 900", "Size was not changed");
      assertEquals("" + longWidth, script(page, width));
      String event = ".dispatchEvent(new MouseEvent('%s', { bubbles: true, cancelable: true,"
          + " clientX: document.querySelector('.columns').getBoundingClientRect().right - 300 }))";
      for (String type : List.of("mousedown", "mousemove", "mouseup")) {
        script(page, "document.getElementById('divider')" + event.formatted(type));
      }
      assertEquals("" + longWidth, script(page, width));
      assertEquals("1", script(page, lines));
      // Kept after a refresh
      waitFor(( ) -> PullRequestOverview.getSettings().get(PullRequestOverview.STATUS_WIDTH) != null, "Width was not stored");
      reviewer.set("dora");
      ui(( ) -> click(tabs, "Refresh"));
      waitFor(page, "document.body.textContent.includes('dora')", "Details were not loaded");
      assertEquals("300", script(page, width));
      close(editor);

      // Also used for the next pull request
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      CTabFolder nextTabs = tabs(waitForEditor());
      Browser nextPage = getInUI(( ) -> find(nextTabs, Browser.class, browser -> true));
      waitFor(nextPage, "document.querySelector('.status')", "Details are not shown");
      assertEquals("300", script(nextPage, width));

      // Back to the default
      script(nextPage, "document.getElementById('divider').dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))");
      assertNotEquals("300", script(nextPage, width));
      waitFor(( ) -> PullRequestOverview.getSettings().getInt(PullRequestOverview.STATUS_WIDTH) == 0, "Width was not reset");
    }
  }

  @Test
  void mergeStatusOnOneLine( ) throws Exception {
    JsonObject details = JsonParser.parseString(details()).getAsJsonObject();
    JsonObject pullRequest = details.getAsJsonObject("data").getAsJsonObject("repository").getAsJsonObject("pullRequest");
    for (String reviews : List.of("reviewRequests", "latestOpinionatedReviews", "reviews")) {
      pullRequest.add(reviews, JsonParser.parseString("{ \"totalCount\": 0, \"nodes\": [] }"));
    }
    try (FakeServer server = new FakeServer(request -> Response.ok(details.toString()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      CTabFolder tabs = tabs(waitForEditor());
      ui(( ) -> tabs.getShell().setSize(1500, 800));
      Browser page = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      waitFor(page, "document.querySelector('.merge')", "Details are not shown");
      assertEquals("true", script(page, "document.querySelector('.status').textContent.includes('Reviewers 0')"));
      assertEquals("true", script(page, "document.querySelector('.merge').offsetHeight < 30"));
      assertEquals("true", script(page, "[...document.querySelectorAll('.status .list td')].every(cell => cell.offsetHeight < 30)"));
      // Neither cut off nor wider than the column
      assertEquals("true", script(page, "(status => status.scrollWidth <= status.clientWidth)(document.querySelector('.status'))"));
    }
  }

  private static int fontSize( Control control ) {
    return control.getFont().getFontData()[0].getHeight();
  }

  @Test
  void followFontsOfEclipse( ) throws Exception {
    AtomicReference<String> description = new AtomicReference<>("Important");
    FontRegistry fonts = JFaceResources.getFontRegistry();
    FontData[] dialogFont = getInUI(( ) -> fonts.getFontData(JFaceResources.DIALOG_FONT));
    FontData[] textFont = getInUI(( ) -> fonts.getFontData(JFaceResources.TEXT_FONT));
    try (FakeServer server = new FakeServer(
        request -> Response.ok(details().replace("Important", description.get())))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      CTabFolder tabs = tabs(waitForEditor());
      ui(( ) -> {
        tabs.getShell().setSize(1500, 800);
        IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        page.setPartState(page.getActivePartReference(), IWorkbenchPage.STATE_MAXIMIZED);
      });
      Browser overview = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      Browser diff = getInUI(( ) -> find(tabs.getItem(1).getControl(), Browser.class, browser -> true));
      waitFor(overview, "document.querySelector('.status')", "Details are not shown");
      waitFor(diff, "document.querySelector('td.code')", "File is not shown");
      String size = "getComputedStyle(document.body).fontSize";
      String code = "(style => style.fontSize + ' ' + style.fontFamily)(getComputedStyle(document.querySelector('td.code')))";
      String columns = "getComputedStyle(document.querySelector('.columns')).display";
      String lines = "Math.max(...[...document.querySelectorAll('.merge, .status .list td')].map(cell => Math.round(cell.offsetHeight"
          + " / parseFloat(" + size + ") / 1.5)))";
      String defaultSize = script(overview, size);
      assertEquals("grid 1", script(overview, columns + " + ' ' + " + lines));

      // Small screens limit the size of the window
      waitFor(( ) -> overview.getSize().x > tabs.getShell().getSize().x * 0.9, "Editor is not maximized");
      int width = getInUI(( ) -> overview.getSize().x);
      waitFor(overview, "Math.abs(innerWidth - " + width + ") < 3", "Page does not have the size of the editor");
      // Two columns need 54 times the font size, a point is 4/3 pixels except for macOS
      int dialogSize = (int) (width / 54 * 0.9 / (Platform.OS.isMac() ? 1 : 4.0 / 3));

      // Without loading the pages again
      ui(( ) -> {
        fonts.put(JFaceResources.DIALOG_FONT, new FontData[] { new FontData(dialogFont[0].getName(), dialogSize, SWT.NORMAL) });
        fonts.put(JFaceResources.TEXT_FONT, new FontData[] { new FontData("Courier", 21, SWT.NORMAL) });
      });
      ui(( ) -> {
        assertEquals(dialogSize, fontSize(tabs));
        assertEquals(dialogSize, fontSize(find(tabs.getParent(), Label.class, label -> label.getText().startsWith("Created by"))));
        assertEquals(21, fontSize(find(tabs.getParent(), Badge.class, badge -> true)));
        assertEquals(dialogSize, fontSize(find(tabs.getParent(), ToolBar.class, toolBar -> true)));
        assertEquals(dialogSize, fontSize(find(tabs.getItem(1).getControl(), Link.class, link -> true)));
      });
      String unit = Platform.OS.isMac() ? "px" : "pt";
      assertNotEquals(defaultSize, script(overview, size));
      assertEquals(dialogSize + unit, script(overview, "document.documentElement.style.fontSize"));
      assertEquals("21" + unit, script(diff, "document.documentElement.style.getPropertyValue('--code-size')"));
      assertTrue(script(diff, code).contains("Courier"), script(diff, code));
      assertEquals("grid 1", script(overview, columns + " + ' ' + " + lines));

      // Less space for two columns than with a small font
      ui(( ) -> tabs.getShell().setSize(tabs.getShell().getSize().x * 7 / 10, 800));
      waitFor(overview, columns + " === 'flex'", "Columns are not below each other");
      assertEquals("true", script(overview, "document.documentElement.scrollHeight > innerHeight"));
      assertEquals("1", script(overview, lines));

      // Also for new pages
      description.set("Changed");
      ui(( ) -> click(tabs, "Refresh"));
      waitFor(overview, "document.documentElement.style.fontSize === '' && document.querySelector('.status')", "Details were not loaded");
      assertNotEquals(defaultSize, script(overview, size));
    }
    finally {
      ui(( ) -> {
        fonts.put(JFaceResources.DIALOG_FONT, dialogFont);
        fonts.put(JFaceResources.TEXT_FONT, textFont);
      });
    }
  }

  @Test
  void scrollColumnsSeparately( ) throws Exception {
    String reviewer = "{ \"requestedReviewer\": { \"login\": \"anna\" } }";
    String reviewers = IntStream.range(0, 50).mapToObj(i -> reviewer.replace("anna", "anna" + i)).collect(Collectors.joining(","));
    try (FakeServer server = new FakeServer(
        request -> Response.ok(details().replace(reviewer, reviewers).replace("First", "First<br>".repeat(100))))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      CTabFolder tabs = tabs(waitForEditor());
      ui(( ) -> tabs.getShell().setSize(1500, 800));
      Browser page = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      waitFor(page, "document.querySelector('.status')", "Details are not shown");
      String position = "['.main', '.status'].map(column => document.querySelector(column).scrollTop) + ' ' + scrollY";
      script(page, "[document.querySelector('.main').scrollTop = 50, scrollTo(0, 50)]");
      assertEquals("50,0 0", script(page, position));
      script(page, "document.querySelector('.status').scrollTop = 30");
      assertEquals("50,30 0", script(page, position));
      // Keys need a focused column
      script(page, "dispatchEvent(new Event('focus'))");
      assertEquals("main", script(page, "document.activeElement.className"));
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
      Browser page = getInUI(( ) -> find(tabs.getItem(1).getControl(), Browser.class, browser -> true));
      waitFor(page, "document.querySelectorAll('tr.comments .comment').length === 2", "Comments are not shown");
      assertEquals("|1||2|3|", script(page, "'|' + [...document.querySelectorAll('tr.line')].slice(0, 4)"
          + ".map(row => row.dataset.new || '').join('|') + '|'"));
      // Below the commented line
      assertEquals("2", script(page, "document.querySelector('tr.comments').previousElementSibling.dataset.new"));

      // From the removed to the added line
      String event = ".dispatchEvent(new MouseEvent('%s', { bubbles: true }))";
      script(page, "document.querySelector('tr.removed button.add')" + event.formatted("mousedown"));
      script(page, "document.querySelector('tr.added td.code')" + event.formatted("mouseover"));
      script(page, "document.querySelector('tr.added td.code')" + event.formatted("mouseup"));
      assertEquals("2", script(page, "String(document.querySelectorAll('tr.selected').length)"));
      assertEquals("Comment Now,Add to Review,Cancel", script(page, "[...document.querySelectorAll('.editor button')]"
          + ".map(button => button.textContent).join()"));
      assertEquals("true", script(page, "String(document.querySelector('[data-act=draft]').disabled)"));
      write(page, "50% + \u00fc\n<b>\\");
      script(page, "document.querySelector('[data-act=draft]').click()");
      waitFor(page, "document.querySelector('.editor .problem').textContent === 'Not allowed'", "Error is not shown");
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
      waitFor(page, "document.querySelector('td.code')?.textContent === 'added'", "File is not shown");
      assertEquals("0", script(page, "String(document.querySelectorAll('.editor').length)"));
      select(tabs, 0);
      waitFor(page, "document.querySelector('.editor textarea')?.value === '50% + \u00fc\\n<b>\\\\'", "Text is missing");
      assertEquals("2", script(page, "String(document.querySelectorAll('tr.selected').length)"));

      error.set(null);
      script(page, "document.querySelector('[data-act=draft]').click()");
      waitFor(page, "!document.querySelector('.editor')", "Editor was not closed");

      // Own comment
      script(page, "document.querySelector('.comment [data-act=edit]').click()");
      assertEquals("Why?", script(page, "document.querySelector('.editor textarea').value"));
      close(editor);
    }
  }

  @Test
  void navigateDifferences( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(details()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      Browser page = getInUI(( ) -> find(tabs.getItem(1).getControl(), Browser.class, browser -> true));
      // Same action as the menu Navigate and its key
      IAction next = getInUI(( ) -> ((IEditorSite) editor.getSite()).getActionBars()
          .getGlobalActionHandler(ActionFactory.NEXT.getId()));
      ui(next::run);
      assertEquals(1, getInUI(tabs::getSelectionIndex));
      waitFor(page, "document.querySelectorAll('tr.comments .comment').length === 2", "Comments are not shown");
      String marked = "[...document.querySelectorAll('tr.current td.code')].map(cell => cell.textContent.trim()).join('|')";
      assertEquals("", script(page, marked));
      ui(next::run);
      assertEquals("int a = 1;|int a = 2;|int b = 3;", script(page, marked));

      // Next file with the button
      clickToolItem(tabs, "Next Difference");
      waitFor(page, marked + " === 'added'", "Next file is not shown");
      clickToolItem(tabs, "Next Difference");
      assertEquals("added", script(page, marked));
      clickToolItem(tabs, "Previous Difference");
      waitFor(page, marked + ".startsWith('int a')", "Previous file is not shown");
      close(editor);
    }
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
      Browser overview = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      Browser page = getInUI(( ) -> find(tabs.getItem(1).getControl(), Browser.class, browser -> true));
      waitFor(overview, "document.querySelector('[data-thread]')", "Details are not shown");
      String shown = "document.querySelector('.thread.shown details[open]')";
      // First while another file is shown, then again for the same file
      select(tabs, 1);
      waitFor(page, "document.querySelector('td.code')?.textContent === 'added'", "File is not shown");
      for (int i = 0; i < 2; i++) {
        script(overview, "document.querySelector('[data-thread]').click()");
        waitFor(page, shown, "Comment is not shown");
        assertEquals(1, getInUI(tabs::getSelectionIndex));
        script(page, "document.querySelector('.thread.shown').classList.remove('shown')");
        ui(( ) -> tabs.setSelection(0));
      }
    }
  }

  @Test
  void mentionPeople( ) throws Exception {
    AtomicReference<String> answer = new AtomicReference<>("{\"data\":{\"repository\":{\"mentionableUsers\":{\"nodes\":["
        + "{\"login\":\"berta\",\"name\":\"<b>Berta</b>\"},{\"login\":\"ben\",\"name\":\"Ben Smith\"}]}}}}");
    try (FakeServer server = new FakeServer(
        request -> Response.ok(request.body().contains("mentionableUsers") ? answer.get() : details()))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> tabs.setSelection(1));
      Browser page = getInUI(( ) -> find(tabs.getItem(1).getControl(), Browser.class, browser -> true));
      waitFor(page, "document.querySelectorAll('tr.comments .comment').length === 2", "Comments are not shown");
      // Conversation is resolved
      script(page, "document.querySelector('details').open = true");
      script(page, "document.querySelector('[data-act=reply]').click()");
      // Below all comments
      assertEquals("true", script(page, "document.querySelector('.comment.reply').nextElementSibling.matches('.editor')"));
      String people = "[...document.querySelectorAll('#people div')].map(entry => entry.textContent.trim()).join('|')";

      // Only the people of the pull request
      write(page, "Hello @");
      waitFor(page, people + " === 'jane|anna|ben|carl'", "People are not shown");
      write(page, "mail@");
      assertEquals("", script(page, people));
      assertEquals(0, server.requests.stream().filter(request -> request.body().contains("mentionableUsers")).count());

      write(page, "Hello @be");
      waitFor(page, people + " === 'ben Ben Smith|berta <b>Berta</b>'", "Users of the server are not shown");
      press(page, "ArrowDown");
      press(page, "Enter");
      assertEquals("Hello @berta ", script(page, "document.querySelector('.editor textarea').value"));
      assertEquals("", script(page, people));

      write(page, "@be");
      waitFor(page, people + ".startsWith('ben')", "People are not shown");
      press(page, "Escape");
      assertEquals("", script(page, people));

      answer.set("{\"data\":{\"repository\":null},\"errors\":[{\"path\":[\"repository\"],\"message\":\"Not allowed\"}]}");
      write(page, "@x");
      waitFor(page, people + " === 'Unable to search: Not allowed'", "Error is not shown");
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
        dialog[0] = new ReviewDialog(PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell(), PULL_REQUEST,
            details, new PeopleSearch(session), null, "");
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
        .flatMap(table -> Stream.of(table.getItems())).map(TableItem::getText).toList();
  }

  private static void press( Browser page, String key ) throws Exception {
    script(page, "document.querySelector('.editor textarea').dispatchEvent("
        + "new KeyboardEvent('keydown', { key: '" + key + "', bubbles: true, cancelable: true }))");
  }

  @Test
  void pagesOfOthersCantCallEclipse( ) throws Exception {
    String link = "<a id=\\\"evil\\\" data-act=\\\"delete\\\" href=\\\"jda:guess:%7B%22action%22:%22delete%22%7D\\\">x</a>"
        + "<img src=x onerror=\\\"document.title='evil'\\\">";
    try (FakeServer server = new FakeServer(
        request -> Response.ok(details().replace("<p>Why?</p>", link)))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> tabs.setSelection(1));
      Browser page = getInUI(( ) -> find(tabs.getItem(1).getControl(), Browser.class, browser -> true));
      waitFor(page, "document.getElementById('evil')", "Comment is not shown");
      int requests = server.requests.size();
      script(page, "document.getElementById('evil').click()");
      Thread.sleep(500);
      assertEquals("", script(page, "document.title"));
      assertEquals(requests, server.requests.size());
      close(editor);
    }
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

  private static void write( Browser page, String text ) throws Exception {
    script(page, "(text => { text.value = " + new Gson().toJson(text)
        + "; text.dispatchEvent(new Event('input')); })(document.querySelector('.editor textarea'))");
  }

  private static String script( Browser page, String expression ) throws Exception {
    return (String) getInUI(( ) -> page.evaluate("const result = " + expression
        + "; return result === undefined || result === null ? null : String(result);"));
  }

  private static void waitFor( Browser page, String condition, String message ) throws Exception {
    waitFor(( ) -> "true".equals(page.evaluate("return String(Boolean(" + condition + "));")), message);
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
          PULL_REQUEST, details, new PeopleSearch(new PullRequestSession(PULL_REQUEST, null, null)), null, "");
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
