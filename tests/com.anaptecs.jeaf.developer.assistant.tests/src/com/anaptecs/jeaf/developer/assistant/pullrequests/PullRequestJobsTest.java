package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.eclipse.compare.CompareEditorInput;
import org.eclipse.compare.structuremergeviewer.DiffNode;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.swt.SWT;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.BranchDeletion;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeMethod;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MessageType;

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

  @BeforeEach
  void createProject( ) throws Exception {
    try (Git server = Git.init().setInitialBranch("main").setDirectory(folder.resolve("server").toFile()).call()) {
      PullRequestBranchTest.commit(server, "project/Hello.java", "class Hello {\n  int a = 1;\n}\n");
      clone = Git.cloneRepository().setURI(folder.resolve("server").toUri().toString())
          .setDirectory(folder.resolve("clone").toFile()).call();
      server.checkout().setCreateBranch(true).setName(PULL_REQUEST.sourceBranch()).call();
      PullRequestBranchTest.commit(server, "project/Hello.java", "class Hello {\n  int a = 2;\n  int b = 3;\n}\n");
      PullRequestBranchTest.commit(server, "project/docs/Added.txt", "added\n");
    }
    local = new LocalRepository(clone.getRepository().getDirectory(), clone.getRepository().getWorkTree(), "origin");
    project = ResourcesPlugin.getWorkspace().getRoot().getProject("project");
    IProjectDescription description = ResourcesPlugin.getWorkspace().newProjectDescription("project");
    description.setLocationURI(folder.resolve("clone/project").toUri());
    project.create(description, null);
    project.open(null);
  }

  @AfterEach
  void deleteProject( ) throws Exception {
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
    assertTrue(new String(changed.getContents().readAllBytes()).contains("int b"));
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
    try (FakeServer server = new FakeServer(request -> Response.ok(GitHubServerTest.DETAILS))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")));
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      ui(( ) -> {
        assertEquals("#7 Title", editor.getTitle());
        assertEquals(List.of("Overview", "Changes"), Stream.of(tabs.getItems()).map(CTabItem::getText).toList());
        assertEquals(0, tabs.getSelectionIndex());
        DiffNode changes = (DiffNode) ((CompareEditorInput) editor.getEditorInput()).getCompareResult();
        assertEquals(2, changes.getChildren().length);
      });
      Browser overview = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      waitFor(( ) -> overview.getText().contains("<b>Important</b> change"), "Details are not shown");
      ui(( ) -> {
        tabs.setSelection(1);
        editor.setFocus();
      });
      close(editor);
    }
  }

  @Test
  void reviewPullRequest( ) throws Exception {
    AtomicReference<String> headCommit = new AtomicReference<>("abcdef");
    AtomicInteger changes = new AtomicInteger();
    try (FakeServer server = new FakeServer(
        request -> Response.ok(GitHubServerTest.DETAILS.replace("abcdef", headCommit.get())))) {
      open(server, uri -> Optional.of(new ServerLogin("user", "token")), changes::incrementAndGet);
      IEditorPart editor = waitForEditor();
      CTabFolder tabs = tabs(editor);
      // Changes were already requested by the user, merge is blocked
      ui(( ) -> assertEquals(List.of("Approve", "Withdraw Review", "Refresh"), enabledActions(tabs)));

      ui(( ) -> {
        click(tabs, "Approve");
        // No further changes until the answer is there
        assertEquals(List.of(), enabledActions(tabs));
      });
      waitFor(( ) -> changes.get() == 1, "Listener was not called");
      assertEquals(1, server.requests.stream().filter(request -> request.body().contains("\"event\":\"APPROVE\"")).count());
      ui(( ) -> assertEquals(List.of("Approve", "Withdraw Review", "Refresh"), enabledActions(tabs)));

      // Tab Changes still shows the old commits
      headCommit.set("123456");
      ui(( ) -> click(tabs, "Refresh"));
      waitFor(( ) -> enabledActions(tabs).contains("Refresh"), "Details were not loaded");
      ui(( ) -> assertEquals(List.of("Withdraw Review", "Refresh"), enabledActions(tabs)));
      Browser overview = getInUI(( ) -> find(tabs, Browser.class, browser -> true));
      waitFor(( ) -> overview.getText().contains(PullRequestServer.NEW_COMMITS), "Hint is not shown");
      // Only for changes on the server
      assertEquals(1, changes.get());
      close(editor);
    }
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
      press(dialog, "Merge");
      assertEquals(new MergeRequest(squash, "Edited", true), dialog.getRequest());

      // Branch is deleted by the server
      MergeDialog automatic = openDialog(new MergeOptions(List.of(rebase), BranchDeletion.AUTOMATIC));
      Button checkbox = find(automatic.getShell(), Button.class, button -> button.getText().startsWith("Delete"));
      assertTrue(checkbox.getSelection());
      assertFalse(checkbox.getEnabled());
      press(automatic, "Merge");
      assertEquals(new MergeRequest(rebase, "", false), automatic.getRequest());

      MergeDialog cancelled = openDialog(options);
      press(cancelled, IDialogConstants.CANCEL_LABEL);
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

  private static void press( MergeDialog dialog, String text ) {
    find(dialog.getShell(), Button.class, button -> text.equals(button.getText())).notifyListeners(SWT.Selection,
        new Event());
  }

  private static void click( CTabFolder tabs, String action ) {
    Stream.of(find(tabs.getItem(0).getControl(), ToolBar.class, toolBar -> true).getItems())
        .filter(item -> action.equals(name(item))).findFirst().orElseThrow()
        .notifyListeners(SWT.Selection, new Event());
  }

  private static List<String> enabledActions( CTabFolder tabs ) {
    return Stream.of(find(tabs.getItem(0).getControl(), ToolBar.class, toolBar -> true).getItems())
        .filter(ToolItem::getEnabled).map(PullRequestJobsTest::name).toList();
  }

  private static String name( ToolItem item ) {
    return ((ActionContributionItem) item.getData()).getAction().getText();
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
            ((Text) tabs.getItem(1).getControl()).getText());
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
    IStatus status = new OpenPullRequestJob(PULL_REQUEST, local, logins, new PullRequestLoader(logins, server.uri()),
        changeListener).run(new NullProgressMonitor());
    assertTrue(status.isOK(), status.toString());
  }

  /**
   * Content of the editor is created later than the editor itself.
   */
  private static CTabFolder tabs( IEditorPart editor ) throws Exception {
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

  private static void ui( Runnable task ) {
    PlatformUI.getWorkbench().getDisplay().syncExec(task);
  }

  private static <T> T getInUI( Callable<T> task ) throws Exception {
    return PlatformUI.getWorkbench().getDisplay().syncCall(task::call);
  }
}
