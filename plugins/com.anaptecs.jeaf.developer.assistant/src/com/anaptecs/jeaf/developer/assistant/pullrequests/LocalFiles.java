package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.File;
import java.util.Map;
import java.util.stream.Stream;

import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;

/**
 * Opens changed files in their normal editors.
 */
final class LocalFiles {
  private LocalFiles( ) {
  }

  /**
   * Opens the version of the work tree.
   *
   * @param line Line that is selected or 0.
   */
  static void open( ChangedFile file, int line ) {
    IWorkbenchPage page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
    File localFile = new File(file.local().workTree(), file.path());
    if (!localFile.isFile()) {
      MessageDialog.openInformation(page.getWorkbenchWindow().getShell(), "Open File",
          "The file is not part of the branch that is checked out. Check out the branch of the pull request to open it.");
      return;
    }
    try {
      IFile[] files = ResourcesPlugin.getWorkspace().getRoot().findFilesForLocationURI(localFile.toURI());
      IFile workspaceFile = Stream.of(files).filter(IFile::exists).findFirst().orElse(null);
      if (workspaceFile == null) {
        // Not part of an open project
        IDE.openEditorOnFileStore(page, EFS.getLocalFileSystem().getStore(localFile.toURI()));
      }
      else if (line == 0) {
        IDE.openEditor(page, workspaceFile);
      }
      else {
        IMarker marker = workspaceFile.createMarker(IMarker.TEXT, Map.of(IMarker.LINE_NUMBER, line));
        try {
          IDE.openEditor(page, marker);
        }
        finally {
          marker.delete();
        }
      }
    }
    catch (CoreException e) {
      ILog.of(LocalFiles.class).error("Unable to open " + localFile, e);
      MessageDialog.openError(page.getWorkbenchWindow().getShell(), "Open File", e.getMessage());
    }
  }
}
