package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.eclipse.compare.CompareEditorInput;
import org.eclipse.compare.structuremergeviewer.DiffNode;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IProjectDescription;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jgit.api.Git;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
  void showChanges( ) throws Exception {
    IStatus status = new ShowChangesJob(PULL_REQUEST, local, NO_LOGINS).run(new NullProgressMonitor());
    assertTrue(status.isOK(), status.toString());
    IEditorPart editor = waitForEditor();
    PlatformUI.getWorkbench().getDisplay().syncExec(( ) -> {
      assertEquals("#7 Title", editor.getTitle());
      DiffNode changes = (DiffNode) ((CompareEditorInput) editor.getEditorInput()).getCompareResult();
      assertEquals(2, changes.getChildren().length);
      editor.getSite().getPage().closeEditor(editor, false);
    });
  }

  private CheckOutJob checkOutJob( ) {
    return new CheckOutJob(new PullRequestBranch(PULL_REQUEST, local), List.of(project), NO_LOGINS);
  }

  private static IEditorPart waitForEditor( ) throws Exception {
    IEditorPart[] editor = new IEditorPart[1];
    long end = System.currentTimeMillis() + 10000;
    while (editor[0] == null && System.currentTimeMillis() < end) {
      Thread.sleep(50);
      PlatformUI.getWorkbench().getDisplay().syncExec(( ) -> {
        IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        editor[0] = page.getActiveEditor();
      });
    }
    assertTrue(editor[0] != null, "Compare editor was not opened");
    return editor[0];
  }
}
