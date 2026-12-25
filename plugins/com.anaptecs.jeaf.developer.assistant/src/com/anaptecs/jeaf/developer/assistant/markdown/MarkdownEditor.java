package com.anaptecs.jeaf.developer.assistant.markdown;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ListResourceBundle;
import java.util.ResourceBundle;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IMarker;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.commands.ActionHandler;
import org.eclipse.jface.dialogs.ErrorDialog;
import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IFindReplaceTarget;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.Region;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.KeyListener;
import org.eclipse.swt.events.MouseListener;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorSite;
import org.eclipse.ui.IURIEditorInput;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.ui.ide.IGotoMarker;
import org.eclipse.ui.ide.ResourceUtil;
import org.eclipse.ui.operations.RedoActionHandler;
import org.eclipse.ui.operations.UndoActionHandler;
import org.eclipse.ui.part.EditorPart;
import org.eclipse.ui.texteditor.DocumentProviderRegistry;
import org.eclipse.ui.texteditor.FindNextAction;
import org.eclipse.ui.texteditor.FindReplaceAction;
import org.eclipse.ui.texteditor.IDocumentProvider;
import org.eclipse.ui.texteditor.IDocumentProviderExtension;
import org.eclipse.ui.texteditor.IDocumentProviderExtension3;
import org.eclipse.ui.texteditor.IDocumentProviderExtension5;
import org.eclipse.ui.texteditor.IElementStateListener;
import org.osgi.framework.FrameworkUtil;

import com.anaptecs.jeaf.live.markdown.MarkdownMode;
import com.anaptecs.jeaf.live.markdown.MarkdownText;
import com.anaptecs.jeaf.live.markdown.ToggleSourceAction;

/**
 * Editor for Markdown files with live editing. Files are loaded and saved in the same way as in the text editors of Eclipse.
 */
public final class MarkdownEditor extends EditorPart implements IGotoMarker {
  static final String ID = "com.anaptecs.jeaf.developer.assistant.markdown.editor";

  private static final String TITLE = "Markdown Editor";

  /**
   * The search actions take their texts from here.
   */
  private static final ResourceBundle NO_TEXTS = new ListResourceBundle() {
    @Override
    protected Object[][] getContents( ) {
      return new Object[0][];
    }
  };

  private final IElementStateListener fileListener = new FileListener();

  private IDocumentProvider provider;

  private MarkdownText text;

  private MarkdownDocument connection;

  private MarkdownFindTarget findTarget;

  private UndoActionHandler undo;

  private RedoActionHandler redo;

  private IAction find;

  /**
   * The file is being saved or compared with the text. This may open a dialog.
   */
  private boolean busy;

  /**
   * Time of the changes that the user doesn't want to load.
   */
  private long ignoredChange;

  // Files

  @Override
  public void init( IEditorSite site, IEditorInput input ) throws PartInitException {
    setSite(site);
    connect(input);
  }

  private void connect( IEditorInput input ) throws PartInitException {
    IDocumentProvider newProvider = DocumentProviderRegistry.getDefault().getDocumentProvider(input);
    if (newProvider == null) {
      throw new PartInitException("Unable to edit " + input.getName() + ".");
    }
    try {
      newProvider.connect(input);
    }
    catch (CoreException e) {
      throw new PartInitException(e.getStatus());
    }
    IStatus status = ((IDocumentProviderExtension) newProvider).getStatus(input);
    if (newProvider.getDocument(input) == null || status != null && status.getSeverity() == IStatus.ERROR) {
      newProvider.disconnect(input);
      throw new PartInitException(status);
    }
    provider = newProvider;
    provider.addElementStateListener(fileListener);
    setInput(input);
    setPartName(input.getName());
  }

  private void disconnect( ) {
    if (connection != null) {
      findTarget.endSession();
      connection.dispose();
      connection = null;
    }
    if (provider != null) {
      provider.removeElementStateListener(fileListener);
      provider.disconnect(getEditorInput());
      provider = null;
    }
  }

  @Override
  public void dispose( ) {
    disconnect();
    super.dispose();
  }

  private void showDocument( ) {
    IEditorInput input = getEditorInput();
    Path file = getLocalFile(input);
    text.setBaseFolder(file == null ? null : file.getParent(), file == null ? null : findRoot(file));
    updateMode();
    connection = new MarkdownDocument(text, provider.getDocument(input));
    findTarget = new MarkdownFindTarget(text, connection);
  }

  /**
   * @return <code>null</code> if the text is not a local file, for example an old version from the history.
   */
  private static Path getLocalFile( IEditorInput input ) {
    URI uri = input instanceof IURIEditorInput uriInput ? uriInput.getURI() : null;
    return uri != null && "file".equals(uri.getScheme()) ? Path.of(uri) : null;
  }

  /**
   * @return Root folder of the Git repository, otherwise the project or the folder of the file.
   */
  private Path findRoot( Path file ) {
    for (Path folder = file.getParent(); folder != null; folder = folder.getParent()) {
      // Is a file in additional work trees
      if (Files.exists(folder.resolve(".git"))) {
        return folder;
      }
    }
    IFile workspaceFile = ResourceUtil.getFile(getEditorInput());
    return workspaceFile == null || workspaceFile.getProject().getLocation() == null ? file.getParent()
        : workspaceFile.getProject().getLocation().toPath();
  }

  @Override
  public boolean isDirty( ) {
    return provider != null && provider.canSaveDocument(getEditorInput());
  }

  @Override
  public void doSave( IProgressMonitor monitor ) {
    busy = true;
    try {
      save(monitor, false);
    }
    catch (CoreException e) {
      // Closing the editor is canceled as well
      monitor.setCanceled(true);
      if (e.getStatus().getSeverity() != IStatus.CANCEL) {
        ErrorDialog.openError(getShell(), TITLE, "Unable to save the file.", e.getStatus());
      }
    }
    finally {
      busy = false;
    }
  }

  private void save( IProgressMonitor monitor, boolean overwrite ) throws CoreException {
    IEditorInput input = getEditorInput();
    provider.aboutToChange(input);
    try {
      // Nothing gets lost if the file was deleted
      provider.saveDocument(monitor, input, provider.getDocument(input), overwrite || provider.isDeleted(input));
    }
    catch (CoreException e) {
      if (overwrite || !((IDocumentProviderExtension5) provider).isNotSynchronizedException(input, e)) {
        throw e;
      }
      if (MessageDialog.open(MessageDialog.QUESTION, getShell(), TITLE,
          input.getName() + " was changed by another application. Do you want to overwrite these changes?", SWT.NONE,
          "Overwrite", "Cancel") == 0) {
        save(monitor, true);
      }
      else {
        monitor.setCanceled(true);
      }
    }
    finally {
      provider.changed(input);
    }
  }

  @Override
  public void doSaveAs( ) {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean isSaveAsAllowed( ) {
    return false;
  }

  /**
   * Is called when the user returns to the editor.
   */
  void checkFile( ) {
    if (busy || provider == null || text.isDisposed()) {
      return;
    }
    busy = true;
    try {
      IEditorInput input = getEditorInput();
      updateMode();
      if (((IDocumentProviderExtension3) provider).isSynchronized(input)) {
        return;
      }
      Path file = getLocalFile(input);
      long changeTime = file == null ? 0 : file.toFile().lastModified();
      if (provider.isDeleted(input)) {
        // Changes that were not saved must not get lost
        if (!isDirty()) {
          close();
        }
      }
      else if (isDirty() && changeTime == ignoredChange) {
        return;
      }
      else if (!isDirty() || MessageDialog.open(MessageDialog.QUESTION, getShell(), TITLE,
          input.getName() + " was changed by another application. Do you want to load it again and lose your changes?",
          SWT.NONE, "Load Again", "Keep My Changes") == 0) {
        ((IDocumentProviderExtension) provider).synchronize(input);
      }
      else {
        ignoredChange = changeTime;
      }
    }
    catch (CoreException e) {
      ErrorDialog.openError(getShell(), TITLE, "Unable to load the file.", e.getStatus());
    }
    finally {
      busy = false;
    }
  }

  private void close( ) {
    getSite().getPage().closeEditor(this, false);
  }

  /**
   * The document was already moved to the new file.
   */
  private void move( IEditorInput newInput ) {
    String unsaved = isDirty() ? provider.getDocument(getEditorInput()).get() : null;
    disconnect();
    try {
      connect(newInput);
    }
    catch (PartInitException e) {
      ErrorDialog.openError(getShell(), TITLE, "Unable to open the file after it was moved.", e.getStatus());
      close();
      return;
    }
    showDocument();
    undo.setContext(connection.getUndoManager().getUndoContext());
    redo.setContext(connection.getUndoManager().getUndoContext());
    if (unsaved != null) {
      connection.getDocument().set(unsaved);
    }
    firePropertyChange(PROP_INPUT);
    firePropertyChange(PROP_DIRTY);
  }

  private final class FileListener implements IElementStateListener {
    @Override
    public void elementDirtyStateChanged( Object element, boolean isDirty ) {
      handle(element, ( ) -> firePropertyChange(PROP_DIRTY));
    }

    @Override
    public void elementContentAboutToBeReplaced( Object element ) {
      // The change of the document is enough
    }

    @Override
    public void elementContentReplaced( Object element ) {
      handle(element, ( ) -> firePropertyChange(PROP_DIRTY));
    }

    @Override
    public void elementDeleted( Object element ) {
      handle(element, ( ) -> {
        // Changes that were not saved must not get lost
        if (!isDirty()) {
          close();
        }
      });
    }

    @Override
    public void elementMoved( Object oldElement, Object newElement ) {
      handle(oldElement, ( ) -> {
        if (newElement instanceof IEditorInput input) {
          move(input);
        }
        else {
          close();
        }
      });
    }

    private void handle( Object element, Runnable task ) {
      if (Display.getCurrent() == null) {
        getSite().getShell().getDisplay().asyncExec(( ) -> handle(element, task));
      }
      else if (provider != null && getEditorInput().equals(element)) {
        task.run();
      }
    }
  }

  // Text

  @Override
  public void createPartControl( Composite parent ) {
    Composite content = new Composite(parent, SWT.NONE);
    GridLayoutFactory.fillDefaults().spacing(0, 0).applyTo(content);
    ToolBarManager toolBar = new ToolBarManager(SWT.FLAT);
    GridDataFactory.swtDefaults().align(SWT.END, SWT.CENTER).applyTo(toolBar.createControl(content));
    text = new MarkdownText(content, SWT.V_SCROLL, getLastMode());
    GridDataFactory.fillDefaults().grab(true, true).applyTo(text);
    toolBar.add(new ToggleSourceAction(text));
    toolBar.update(false);
    text.setUndoSupported(false);
    MarkdownLinks links = new MarkdownLinks(this, text);
    text.setLinkHandler(links::open);
    showDocument();
    text.addMarkdownListener(( offset, removedLength, inserted ) -> connection.send(offset, removedLength, inserted));
    text.addModeListener(( ) -> {
      if (text.getMode() != MarkdownMode.DISPLAY) {
        getSettings().put(MarkdownMode.class.getSimpleName(), text.getMode().name());
      }
    });
    // Everything that is typed without moving the cursor is undone together
    text.addMouseListener(MouseListener.mouseDownAdapter(event -> connection.getUndoManager().commit()));
    text.addKeyListener(KeyListener.keyPressedAdapter(event -> {
      if (event.keyCode == SWT.ARROW_UP || event.keyCode == SWT.ARROW_DOWN || event.keyCode == SWT.ARROW_LEFT
          || event.keyCode == SWT.ARROW_RIGHT) {
        connection.getUndoManager().commit();
      }
    }));
    // Also when the user returns from another application
    text.addListener(SWT.FocusIn, event -> text.getDisplay().asyncExec(this::checkFile));
    createActions();
    new MarkdownContextMenu(text, links::open, undo, redo, find);
  }

  private void createActions( ) {
    undo = new UndoActionHandler(getSite(), connection.getUndoManager().getUndoContext());
    redo = new RedoActionHandler(getSite(), connection.getUndoManager().getUndoContext());
    find = new FindReplaceAction(NO_TEXTS, "", this);
    find.setText("&Find/Replace...");
    find.setActionDefinitionId(IWorkbenchCommandConstants.EDIT_FIND_AND_REPLACE);
    IHandlerService handlers = getSite().getService(IHandlerService.class);
    handlers.activateHandler("org.eclipse.ui.edit.findNext", new ActionHandler(new FindNextAction(NO_TEXTS, "", this, true)));
    handlers.activateHandler("org.eclipse.ui.edit.findPrevious",
        new ActionHandler(new FindNextAction(NO_TEXTS, "", this, false)));
  }

  /**
   * Files that can't be written are only displayed.
   */
  private void updateMode( ) {
    IEditorInput input = getEditorInput();
    try {
      ((IDocumentProviderExtension) provider).updateStateCache(input);
    }
    catch (CoreException e) {
      ILog.of(MarkdownEditor.class).warn("Unable to check if " + input.getName() + " can be written.", e);
    }
    boolean readOnly = ((IDocumentProviderExtension) provider).isReadOnly(input);
    if (readOnly != (text.getMode() == MarkdownMode.DISPLAY)) {
      text.setMode(readOnly ? MarkdownMode.DISPLAY : getLastMode());
    }
  }

  private static MarkdownMode getLastMode( ) {
    boolean source = MarkdownMode.SOURCE.name().equals(getSettings().get(MarkdownMode.class.getSimpleName()));
    return source ? MarkdownMode.SOURCE : MarkdownMode.LIVE;
  }

  static IDialogSettings getSettings( ) {
    return PlatformUI.getDialogSettingsProvider(FrameworkUtil.getBundle(MarkdownEditor.class)).getDialogSettings();
  }

  @Override
  public void setFocus( ) {
    text.setFocus();
  }

  /**
   * Is used by the search of Eclipse and other views.
   */
  @Override
  public void gotoMarker( IMarker marker ) {
    IDocument document = connection.getDocument();
    int start = marker.getAttribute(IMarker.CHAR_START, -1);
    int end = marker.getAttribute(IMarker.CHAR_END, start);
    try {
      IRegion region = start >= 0 ? new Region(start, end - start)
          : document.getLineInformation(marker.getAttribute(IMarker.LINE_NUMBER, 1) - 1);
      if (region.getOffset() + region.getLength() <= document.getLength()) {
        connection.select(region);
      }
    }
    catch (BadLocationException e) {
      // The file has fewer lines in the meantime
      text.setMarkdownSelection(text.getMarkdown().length(), 0);
    }
  }

  @Override
  public <T> T getAdapter( Class<T> type ) {
    // May be asked for before the content is created
    return type == IFindReplaceTarget.class && findTarget != null ? type.cast(findTarget) : super.getAdapter(type);
  }

  private Shell getShell( ) {
    return getSite().getShell();
  }

  MarkdownText getText( ) {
    return text;
  }

  IAction getUndo( ) {
    return undo;
  }

  IAction getRedo( ) {
    return redo;
  }

  IAction getFind( ) {
    return find;
  }
}
