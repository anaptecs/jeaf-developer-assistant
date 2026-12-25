package com.anaptecs.jeaf.developer.assistant.markdown;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.jface.dialogs.ErrorDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.ide.ResourceUtil;

import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Opens links of a Markdown file: headings, other files and web pages.
 */
final class MarkdownLinks {
  private static final String TITLE = "Open Link";

  private final MarkdownEditor editor;

  private final MarkdownText text;

  MarkdownLinks( MarkdownEditor editor, MarkdownText text ) {
    this.editor = editor;
    this.text = text;
  }

  void open( String link ) {
    int hash = link.indexOf('#');
    String heading = hash < 0 ? "" : decode(link.substring(hash + 1));
    Path file = text.getLinkedFile(link);
    if (hash == 0) {
      showHeading(editor, heading);
    }
    else if (file == null) {
      text.openWebPage(link);
    }
    else if (!Files.isRegularFile(file)) {
      MessageDialog.openInformation(text.getShell(), TITLE,
          (Files.exists(file) ? "Folders can't be opened: " : "This file doesn't exist: ") + file);
    }
    else {
      openFile(file, heading);
    }
  }

  private void openFile( Path file, String heading ) {
    IWorkbenchPage page = editor.getSite().getPage();
    try {
      IFile workspaceFile = findInWorkspace(file);
      IEditorPart opened = workspaceFile == null
          ? IDE.openEditorOnFileStore(page, EFS.getLocalFileSystem().getStore(file.toUri()))
          : IDE.openEditor(page, workspaceFile);
      if (!heading.isEmpty() && opened instanceof MarkdownEditor markdownEditor) {
        showHeading(markdownEditor, heading);
      }
    }
    catch (PartInitException e) {
      ErrorDialog.openError(text.getShell(), TITLE, "Unable to open " + file, e.getStatus());
    }
  }

  /**
   * @return File of the same project if there are several ones, <code>null</code> if it is not part of an open project.
   */
  private IFile findInWorkspace( Path file ) {
    IFile current = ResourceUtil.getFile(editor.getEditorInput());
    List<IFile> files = Stream.of(ResourcesPlugin.getWorkspace().getRoot().findFilesForLocationURI(file.toUri()))
        .filter(IFile::exists).toList();
    return files.stream().filter(found -> current != null && found.getProject().equals(current.getProject())).findFirst()
        .orElse(files.isEmpty() ? null : files.get(0));
  }

  private static void showHeading( MarkdownEditor target, String heading ) {
    if (!target.getText().showHeading(heading)) {
      MessageDialog.openInformation(target.getSite().getShell(), TITLE, "There is no heading with this name: " + heading);
    }
  }

  private static String decode( String anchor ) {
    try {
      return URLDecoder.decode(anchor.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
    catch (IllegalArgumentException e) {
      return anchor;
    }
  }
}
