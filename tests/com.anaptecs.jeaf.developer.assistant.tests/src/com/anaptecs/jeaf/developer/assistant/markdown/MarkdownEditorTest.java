package com.anaptecs.jeaf.developer.assistant.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IFindReplaceTarget;
import org.eclipse.jface.text.IFindReplaceTargetExtension;
import org.eclipse.jface.text.IFindReplaceTargetExtension3;
import org.eclipse.jface.text.Region;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.actions.ActionFactory;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.part.FileEditorInput;
import org.eclipse.ui.texteditor.ITextEditor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.UI;
import com.anaptecs.jeaf.live.markdown.MarkdownMode;
import com.anaptecs.jeaf.live.markdown.MarkdownText;

class MarkdownEditorTest {
  private static final long TIMEOUT_MILLIS = 20_000;

  private static final String TEXT_EDITOR = "org.eclipse.ui.DefaultTextEditor";

  private IProject project;

  @BeforeEach
  void createProject( ) throws CoreException {
    project = ResourcesPlugin.getWorkspace().getRoot().getProject("markdown");
    project.create(null);
    project.open(null);
    UI.run(( ) -> MarkdownEditor.getSettings().put(MarkdownMode.class.getSimpleName(), (String) null));
  }

  @AfterEach
  void deleteProject( ) throws CoreException {
    UI.run(( ) -> page().closeAllEditors(false));
    project.delete(true, true, null);
  }

  private static IWorkbenchPage page( ) {
    return PlatformUI.getWorkbench().getWorkbenchWindows()[0].getActivePage();
  }

  private IFile createFile( String name, String content ) throws CoreException {
    IFile file = project.getFile(name);
    if (file.getParent() instanceof IFolder folder && !folder.exists()) {
      folder.create(true, true, null);
    }
    file.create(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)), true, null);
    return file;
  }

  private static MarkdownEditor open( IFile file ) throws Exception {
    return (MarkdownEditor) IDE.openEditor(page(), file);
  }

  private static String read( IFile file ) throws IOException {
    return Files.readString(path(file));
  }

  private static Path path( IFile file ) {
    return file.getLocation().toPath();
  }

  /**
   * Changes the file outside of Eclipse.
   */
  private static void write( IFile file, String content ) throws IOException {
    Files.writeString(path(file), content);
    // Some file systems only store seconds
    Files.setLastModifiedTime(path(file), FileTime.fromMillis(System.currentTimeMillis() + 5_000));
  }

  /**
   * Same as typing it.
   */
  private static void insert( MarkdownText text, int offset, int length, String inserted ) {
    text.setMarkdownSelection(offset, length);
    text.insert(inserted);
  }

  private static void save( IEditorPart editor ) {
    editor.doSave(new NullProgressMonitor());
  }

  private static IAction action( MarkdownEditor editor, ActionFactory factory ) {
    return editor.getEditorSite().getActionBars().getGlobalActionHandler(factory.getId());
  }

  private static void waitFor( String description, BooleanSupplier condition ) {
    Display display = Display.getCurrent();
    long end = System.currentTimeMillis() + TIMEOUT_MILLIS;
    while (!condition.getAsBoolean()) {
      if (System.currentTimeMillis() > end) {
        throw new AssertionError("Timeout: " + description);
      }
      // Wakes up the display, so that the time is checked
      display.timerExec(50, ( ) -> {
      });
      display.sleep();
      while (display.readAndDispatch() && System.currentTimeMillis() < end) {
        // Next event
      }
    }
  }

  private static Button findButton( Composite parent, String text ) {
    for (Control child : parent.getChildren()) {
      Button found = child instanceof Button button && button.getText().replace("&", "").equals(text) ? button
          : child instanceof Composite composite ? findButton(composite, text) : null;
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  private static void press( String text ) {
    for (Shell shell : Display.getCurrent().getShells()) {
      Button button = findButton(shell, text);
      if (button != null) {
        button.notifyListeners(SWT.Selection, new Event());
        return;
      }
    }
    throw new AssertionError("No button " + text);
  }

  @Test
  void isDefaultEditorAndSaves( ) throws Exception {
    IFile file = createFile("test.md", "Some **bold** text\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      MarkdownText text = editor.getText();
      assertEquals("test.md", editor.getPartName());
      assertEquals(MarkdownMode.LIVE, text.getMode());
      assertEquals("Some bold text\n", text.getText());
      assertFalse(editor.isDirty());
      insert(text, 5, 0, "very ");
      assertTrue(editor.isDirty());
      save(editor);
      assertFalse(editor.isDirty());
      assertEquals("Some very **bold** text\n", read(file));
    });
  }

  @Test
  void keepsLineBreaksOfFile( ) throws Exception {
    IFile file = createFile("test.md", "First\r\nSecond\r\n\r\nThird\r\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      MarkdownText text = editor.getText();
      assertEquals("First\nSecond\n\nThird\n", text.getMarkdown());
      insert(text, 14, 5, "One\nTwo");
      insert(text, 5, 1, " and ");
      save(editor);
      assertEquals("First and Second\r\n\r\nOne\r\nTwo\r\n", read(file));
      action(editor, ActionFactory.UNDO).run();
      assertEquals("First\nSecond\n\nOne\nTwo\n", text.getMarkdown());
      assertEquals(new Point(6, 0), text.getMarkdownSelection());
    });
  }

  @Test
  void undoReturnsToSavedState( ) throws Exception {
    IFile file = createFile("test.md", "Some **bold** text\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      MarkdownText text = editor.getText();
      IAction undo = action(editor, ActionFactory.UNDO);
      IAction redo = action(editor, ActionFactory.REDO);
      assertFalse(undo.isEnabled());
      insert(text, 7, 4, "large");
      waitFor("Undo", undo::isEnabled);
      undo.run();
      assertEquals("Some **bold** text\n", text.getMarkdown());
      assertFalse(editor.isDirty());
      waitFor("No undo", ( ) -> !undo.isEnabled());
      redo.run();
      assertEquals("Some **large** text\n", text.getMarkdown());
      assertTrue(editor.isDirty());
      // Only the history of Eclipse is used
      text.undo();
      assertEquals("Some **large** text\n", text.getMarkdown());
    });
  }

  @Test
  void showsChangesOfOtherEditor( ) throws Exception {
    IFile file = createFile("test.md", "# Title\n\nSome **bold** text\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      MarkdownText text = editor.getText();
      text.setMarkdownSelection(16, 4);
      ITextEditor other = (ITextEditor) page().openEditor(new FileEditorInput(file), TEXT_EDITOR, true,
          IWorkbenchPage.MATCH_ID | IWorkbenchPage.MATCH_INPUT);
      IDocument document = other.getDocumentProvider().getDocument(other.getEditorInput());
      document.replace(2, 5, "Better title");
      assertEquals("# Better title\n\nSome **bold** text\n", text.getMarkdown());
      assertEquals(new Point(23, 4), text.getMarkdownSelection());
      insert(text, 0, 0, "#");
      assertEquals("## Better title\n\nSome **bold** text\n", document.get());
      assertTrue(editor.isDirty() && other.isDirty());
      save(editor);
      assertFalse(editor.isDirty() || other.isDirty());
    });
  }

  @Test
  void loadsFileAgain( ) throws Exception {
    IFile file = createFile("test.md", "First\n\nSecond\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      editor.getText().setMarkdownSelection(7, 6);
      write(file, "First of all\n\nSecond\n");
      editor.checkFile();
      assertEquals("First of all\n\nSecond\n", editor.getText().getMarkdown());
      assertEquals(new Point(14, 6), editor.getText().getMarkdownSelection());
      assertFalse(editor.isDirty());
    });
  }

  @Test
  void asksIfUnsavedFileWasChanged( ) throws Exception {
    IFile file = createFile("test.md", "Text\n");
    MarkdownEditor[] editor = new MarkdownEditor[1];
    UI.runWithDialog(( ) -> {
      editor[0] = open(file);
      insert(editor[0].getText(), 0, 0, "My ");
      write(file, "Other text\n");
      editor[0].checkFile();
      assertEquals("My Text\n", editor[0].getText().getMarkdown());
      // Is only asked once
      editor[0].checkFile();
    }, ( ) -> press("Keep My Changes"));
    UI.runWithDialog(( ) -> {
      save(editor[0]);
      assertEquals("Other text\n", read(file));
      assertTrue(editor[0].isDirty());
    }, ( ) -> press("Cancel"));
    UI.runWithDialog(( ) -> {
      save(editor[0]);
      assertEquals("My Text\n", read(file));
      assertFalse(editor[0].isDirty());
    }, ( ) -> press("Overwrite"));
    UI.runWithDialog(( ) -> {
      insert(editor[0].getText(), 0, 0, "Not ");
      write(file, "Other text again\n");
      editor[0].checkFile();
      assertEquals("Other text again\n", editor[0].getText().getMarkdown());
      assertFalse(editor[0].isDirty());
    }, ( ) -> press("Load Again"));
  }

  @Test
  void deletedFile( ) throws Exception {
    IFile file = createFile("test.md", "Text\n");
    IFile changed = createFile("changed.md", "Text\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      MarkdownEditor changedEditor = open(changed);
      insert(changedEditor.getText(), 0, 0, "Important ");
      file.delete(true, null);
      changed.delete(true, null);
      waitFor("Editor is closed", ( ) -> !page().isPartVisible(editor) && page().findEditor(new FileEditorInput(file)) == null);
      assertSame(changedEditor, page().findEditor(new FileEditorInput(changed)));
      assertTrue(changedEditor.isDirty());
      save(changedEditor);
      assertEquals("Important Text\n", read(changed));
      assertFalse(changedEditor.isDirty());
    });
  }

  @Test
  void movedFile( ) throws Exception {
    IFile file = createFile("test.md", "Text\n");
    IFile target = project.getFile("moved.md");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      insert(editor.getText(), 0, 0, "Important ");
      file.move(target.getFullPath(), true, null);
      waitFor("New name", ( ) -> editor.getPartName().equals("moved.md"));
      assertEquals("Important Text\n", editor.getText().getMarkdown());
      assertTrue(editor.isDirty());
      insert(editor.getText(), 0, 0, "Very ");
      action(editor, ActionFactory.UNDO).run();
      insert(editor.getText(), 0, 0, "Less ");
      save(editor);
      assertEquals("Less Important Text\n", read(target));
      assertFalse(file.exists());
    });
  }

  @Test
  void remembersMode( ) throws Exception {
    IFile file = createFile("test.md", "Some **bold** text\n");
    IFile other = createFile("other.md", "Other **bold** text\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      editor.getText().toggleSource();
      assertEquals(MarkdownMode.SOURCE, editor.getText().getMode());
      MarkdownEditor otherEditor = open(other);
      assertEquals("Other **bold** text\n", otherEditor.getText().getText());
      otherEditor.getText().toggleSource();
      // Editors that are already open don't change
      assertEquals(MarkdownMode.SOURCE, editor.getText().getMode());
      page().closeEditor(editor, false);
      assertEquals(MarkdownMode.LIVE, open(file).getText().getMode());
    });
  }

  @Test
  void readOnlyFileIsOnlyDisplayed( ) throws Exception {
    IFile file = createFile("test.md", "Some **bold** text\n");
    UI.run(( ) -> {
      assertTrue(path(file).toFile().setWritable(false));
      try {
        MarkdownEditor editor = open(file);
        assertEquals(MarkdownMode.DISPLAY, editor.getText().getMode());
        assertTrue(openMenu(editor.getText(), 0).containsAll(List.of("(Paste)", "(Show Markdown Source)")));
        assertTrue(path(file).toFile().setWritable(true));
        editor.checkFile();
        assertEquals(MarkdownMode.LIVE, editor.getText().getMode());
        assertTrue(openMenu(editor.getText(), 0).containsAll(List.of("Paste", "Show Markdown Source")));
      }
      finally {
        path(file).toFile().setWritable(true);
      }
    });
  }

  // Context menu

  /**
   * @return Entries of the context menu without shortcuts, disabled ones in brackets.
   */
  private static List<String> openMenu( MarkdownText text, int offset ) {
    Rectangle bounds = text.getTextBounds(offset, offset);
    Point point = text.toDisplay(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
    Event detect = new Event();
    detect.x = point.x;
    detect.y = point.y;
    text.notifyListeners(SWT.MenuDetect, detect);
    text.getMenu().notifyListeners(SWT.Show, new Event());
    return Stream.of(text.getMenu().getItems()).filter(item -> item.getStyle() != SWT.SEPARATOR).map(item -> {
      String name = item.getText().replace("&", "").replaceFirst("\t.*", "");
      return item.isEnabled() ? name : "(" + name + ")";
    }).toList();
  }

  private static MenuItem menuItem( MarkdownText text, String name ) {
    return Stream.of(text.getMenu().getItems()).filter(item -> item.getText().replace("&", "").startsWith(name)).findFirst()
        .orElseThrow();
  }

  @Test
  void correctsSpelling( ) throws Exception {
    IFile file = createFile("spelling.md", "Some **wrod**\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      MarkdownText text = editor.getText();
      text.setSize(600, 400);
      int offset = text.getText().indexOf("wrod");
      waitFor("spell check", ( ) -> openMenu(text, offset).get(0).equals("word"));
      assertTrue(openMenu(text, offset).containsAll(List.of("Add to Dictionary", "Paste")));
      assertFalse(openMenu(text, 0).contains("Add to Dictionary"));
      openMenu(text, offset);
      menuItem(text, "word").notifyListeners(SWT.Selection, new Event());
      assertEquals("Some **word**\n", text.getMarkdown());
      assertTrue(editor.isDirty());
      editor.getUndo().run();
      assertEquals("Some **wrod**\n", text.getMarkdown());
      assertFalse(editor.isDirty());
    });
  }

  @Test
  void contextMenu( ) throws Exception {
    IFile file = createFile("test.md", "Some text\n\n[Link](#title)\n\n# Title\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      MarkdownText text = editor.getText();
      // The window of the tests is too small
      text.setSize(600, 400);
      assertEquals(List.of("(Undo)", "(Redo)", "(Cut)", "(Copy)", "Paste", "Select All", "Find/Replace...",
          "Show Markdown Source"), openMenu(text, 0));
      text.setMarkdownSelection(0, 4);
      assertTrue(openMenu(text, 0).containsAll(List.of("Cut", "Copy")));
      assertEquals("Open Link", openMenu(text, text.getText().indexOf("Link")).get(0));
      menuItem(text, "Open Link").notifyListeners(SWT.Selection, new Event());
      assertEquals(text.getMarkdown().indexOf("# Title"), text.getMarkdownSelection().x);
      openMenu(text, 0);
      assertFalse(menuItem(text, "Show Markdown Source").getSelection());
      menuItem(text, "Show Markdown Source").notifyListeners(SWT.Selection, new Event());
      assertEquals(MarkdownMode.SOURCE, text.getMode());
      openMenu(text, 0);
      assertTrue(menuItem(text, "Show Markdown Source").getSelection());
    });
  }

  // Find and replace

  private static final String FIND = "One [link](http://one.test) and **One**\r\n\r\n| one |\r\n|---|\r\n| two |\r\n\r\nLast one\r\n";

  @Test
  void findsHiddenText( ) throws Exception {
    IFile file = createFile("test.md", FIND);
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      MarkdownText text = editor.getText();
      assertFalse(text.getText().contains("http://"));
      IFindReplaceTarget target = editor.getAdapter(IFindReplaceTarget.class);
      int start = 0;
      for (int expected = FIND.toLowerCase().indexOf("one"); expected >= 0; expected =
          FIND.toLowerCase().indexOf("one", expected + 1)) {
        assertEquals(expected, target.findAndSelect(start, "one", true, false, false));
        assertEquals(new Point(expected, 3), target.getSelection());
        assertTrue(target.getSelectionText().equalsIgnoreCase("one"));
        // The match is visible
        assertTrue(text.getSelectionText().equalsIgnoreCase("one"));
        start = expected + 3;
      }
      assertEquals(-1, target.findAndSelect(start, "one", true, false, false));
      assertEquals(-1, target.findAndSelect(FIND.length(), "one", true, false, false));
      assertEquals(FIND.lastIndexOf("one"), target.findAndSelect(-1, "one", false, true, false));
      assertEquals(FIND.lastIndexOf("one"), ((IFindReplaceTargetExtension3) target).findAndSelect(0, "one\\R", true, true, false,
          true));
    });
  }

  @Test
  void replacesOneMatch( ) throws Exception {
    IFile file = createFile("test.md", FIND);
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      IFindReplaceTarget target = editor.getAdapter(IFindReplaceTarget.class);
      target.findAndSelect(0, "one", true, true, false);
      target.replaceSelection("example");
      assertEquals("example", target.getSelectionText());
      assertTrue(editor.getText().getMarkdown().startsWith("One [link](http://example.test) and"));
      IFindReplaceTargetExtension3 regEx = (IFindReplaceTargetExtension3) target;
      regEx.findAndSelect(0, "\\*\\*(\\w+)\\*\\*", true, true, false, true);
      regEx.replaceSelection("_$1_", true);
      assertEquals("_One_", target.getSelectionText());
      action(editor, ActionFactory.UNDO).run();
      action(editor, ActionFactory.UNDO).run();
      save(editor);
      assertEquals(FIND, read(file));
    });
  }

  /**
   * Same calls as in the dialog of Eclipse.
   */
  private static int replaceAll( IFindReplaceTarget target, String find, String replacement ) {
    IFindReplaceTargetExtension extension = (IFindReplaceTargetExtension) target;
    extension.setReplaceAllMode(true);
    try {
      int count = 0;
      int index = target.findAndSelect(0, find, true, true, false);
      while (index >= 0) {
        target.replaceSelection(replacement);
        count++;
        Point selection = target.getSelection();
        index = target.findAndSelect(selection.x + selection.y, find, true, true, false);
      }
      return count;
    }
    finally {
      extension.setReplaceAllMode(false);
    }
  }

  @Test
  void replacesAllMatches( ) throws Exception {
    IFile file = createFile("test.md", FIND);
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      IFindReplaceTarget target = editor.getAdapter(IFindReplaceTarget.class);
      assertEquals(3, replaceAll(target, "one", "three"));
      assertEquals(FIND.replace("one", "three").replace("\r\n", "\n"), editor.getText().getMarkdown());
      assertEquals("three", target.getSelectionText());
      IAction undo = action(editor, ActionFactory.UNDO);
      undo.run();
      assertEquals(FIND.replace("\r\n", "\n"), editor.getText().getMarkdown());
      waitFor("No undo", ( ) -> !undo.isEnabled());
      assertFalse(editor.isDirty());
    });
  }

  @Test
  void replacesOnlyInSelectedLines( ) throws Exception {
    IFile file = createFile("test.md", "one\r\none\r\none\r\none\r\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      IFindReplaceTarget target = editor.getAdapter(IFindReplaceTarget.class);
      IFindReplaceTargetExtension extension = (IFindReplaceTargetExtension) target;
      extension.setSelection(6, 5);
      Point lines = extension.getLineSelection();
      assertEquals(new Point(5, 10), lines);
      extension.beginSession();
      extension.setScope(new Region(lines.x, lines.y));
      assertEquals(2, replaceAll(target, "one", "three"));
      assertEquals(new Region(5, 14), extension.getScope());
      extension.endSession();
      assertEquals("one\nthree\nthree\none\n", editor.getText().getMarkdown());
    });
  }

  @Test
  void replacesManyMatchesFast( ) throws Exception {
    IFile file = createFile("test.md", "Some **bold** text\n\n".repeat(2_000));
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      long start = System.nanoTime();
      assertEquals(2_000, replaceAll(editor.getAdapter(IFindReplaceTarget.class), "bold", "italic"));
      // Also on slow build servers
      assertTrue(System.nanoTime() - start < 15_000_000_000L);
      assertEquals("Some **italic** text\n\n".repeat(2_000), editor.getText().getMarkdown());
    });
  }

  @Test
  void eclipseCommandsUseEditor( ) throws Exception {
    IFile file = createFile("test.md", FIND);
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      page().activate(editor);
      assertTrue(action(editor, ActionFactory.FIND).isEnabled());
      editor.getText().setMarkdownSelection(0, 3);
      IHandlerService handlers = PlatformUI.getWorkbench().getService(IHandlerService.class);
      handlers.executeCommand("org.eclipse.ui.edit.findNext", null);
      assertEquals("one", editor.getAdapter(IFindReplaceTarget.class).getSelectionText().toLowerCase());
      assertEquals(18, editor.getText().getMarkdownSelection().x);
      handlers.executeCommand("org.eclipse.ui.edit.findPrevious", null);
      assertEquals(0, editor.getText().getMarkdownSelection().x);
    });
  }

  @Test
  void showsSearchResult( ) throws Exception {
    IFile file = createFile("test.md", FIND);
    UI.run(( ) -> {
      int offset = FIND.indexOf("two");
      IMarker match = file.createMarker(IMarker.TEXT, Map.of(IMarker.CHAR_START, offset, IMarker.CHAR_END, offset + 3));
      MarkdownEditor editor = (MarkdownEditor) IDE.openEditor(page(), match);
      assertEquals("two", editor.getText().getSelectionText());
      IDE.openEditor(page(), file.createMarker(IMarker.TEXT, Map.of(IMarker.LINE_NUMBER, 7)));
      assertEquals("Last one", editor.getText().getSelectionText());
    });
  }

  // Links

  @Test
  void opensLinks( ) throws Exception {
    createFile("README.md", "See [guide](docs/my%20guide.md#second-part)\n");
    IFile guide = createFile("docs/my guide.md", "# Guide\n\n# Second Part\n\n[back](../README.md) [code](/Code.txt)\n");
    createFile("Code.txt", "code\n");
    // Root folder of the links
    Files.createDirectory(project.getLocation().toPath().resolve(".git"));
    UI.run(( ) -> {
      MarkdownEditor readme = open(project.getFile("README.md"));
      MarkdownLinks links = new MarkdownLinks(readme, readme.getText());
      links.open("docs/my%20guide.md#second-part");
      MarkdownEditor opened = (MarkdownEditor) page().findEditor(new FileEditorInput(guide));
      assertNotNull(opened);
      assertEquals(9, opened.getText().getMarkdownSelection().x);
      MarkdownLinks guideLinks = new MarkdownLinks(opened, opened.getText());
      guideLinks.open("#guide");
      assertEquals(0, opened.getText().getMarkdownSelection().x);
      guideLinks.open("../README.md");
      assertSame(readme, page().getActiveEditor());
      guideLinks.open("/Code.txt");
      assertEquals("Code.txt", page().getActiveEditor().getTitle());
    });
    UI.runWithDialog(( ) -> {
      MarkdownEditor readme = open(project.getFile("README.md"));
      new MarkdownLinks(readme, readme.getText()).open("missing.md");
    }, ( ) -> press(IDialogConstants.OK_LABEL));
  }

  @Test
  void historyIsRemovedWithEditor( ) throws Exception {
    IFile file = createFile("test.md", "Text\n");
    UI.run(( ) -> {
      MarkdownEditor editor = open(file);
      insert(editor.getText(), 0, 0, "Some ");
      page().closeEditor(editor, false);
      MarkdownEditor again = open(file);
      assertEquals("Text\n", again.getText().getMarkdown());
      assertFalse(action(again, ActionFactory.UNDO).isEnabled());
    });
  }
}
