package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.compare.CompareConfiguration;
import org.eclipse.compare.CompareUI;
import org.eclipse.compare.structuremergeviewer.Differencer;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.layout.PixelConverter;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.jface.viewers.DelegatingStyledCellLabelProvider;
import org.eclipse.jface.viewers.DelegatingStyledCellLabelProvider.IStyledLabelProvider;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.jface.viewers.StyledString;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.jgit.diff.DiffEntry.ChangeType;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CLabel;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.custom.ViewForm;
import org.eclipse.swt.events.ControlAdapter;
import org.eclipse.swt.events.ControlEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.Tree;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.PlatformUI;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;

/**
 * Changed files of a pull request. The selected file is shown in one column together with its comments.
 */
final class PullRequestChanges extends Composite implements ControlColors.Source {
  /**
   * Folder with changed files.
   */
  private record Folder(String name, List<ChangedFile> files) {
  }

  private final PullRequestSession session;

  private final SashForm sash;

  private final TreeViewer tree;

  private final StackLayout stack = new StackLayout();

  private final Composite content;

  /**
   * Shown if there are no changes.
   */
  private final Text message;

  /**
   * Provides the icons for added and deleted files.
   */
  private final CompareConfiguration icons = new CompareConfiguration();

  /**
   * Files in the order of the tree.
   */
  private List<ChangedFile> files = List.of();

  /**
   * Shown files or error, still loading at the beginning and while outdated files are replaced.
   */
  private Loaded<List<ChangedFile>> shownFiles;

  /**
   * ID of the conversation that is shown after the files are loaded or <code>null</code>.
   */
  private String requestedThread;

  private Link nameLink;

  private CLabel description;

  private ChangedFile file;

  /**
   * <code>true</code> until the selected file or a message is shown.
   */
  private boolean loading;

  /**
   * Shows the first (1) or last (-1) difference after the file is loaded, 0 to start at the top.
   */
  private int startDifference;

  /**
   * ID of the conversation that is shown after the file is loaded or <code>null</code>.
   */
  private String startThread;

  /**
   * Shown file, which is the previous one while another file is loaded, or <code>null</code>.
   */
  private FileChanges current;

  /**
   * Shown file and all files with texts that were not sent before another file was selected.
   */
  private final List<FileChanges> openFiles = new ArrayList<>();

  /**
   * Comments from the last successful request.
   */
  private List<CommentThread> threads = List.of();

  PullRequestChanges( Composite parent, PullRequestSession session ) {
    super(parent, SWT.NONE);
    this.session = session;
    GridLayoutFactory.fillDefaults().applyTo(this);
    addDisposeListener(event -> icons.dispose());
    sash = new SashForm(this, SWT.VERTICAL);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(sash);
    EclipseFonts.follow(sash, JFaceResources.DIALOG_FONT, font -> {
      // Both parts are framed and separated like in the view Git Staging
      int gap = new PixelConverter(font).convertHeightInCharsToPixels(1) / 2;
      GridLayoutFactory.fillDefaults().margins(gap, gap).applyTo(this);
      sash.setSashWidth(gap);
      requestLayout();
    });
    ViewForm filesFrame = new ViewForm(sash, SWT.BORDER | SWT.FLAT);
    tree = createTree(filesFrame);
    filesFrame.setContent(tree.getTree());
    ViewForm frame = new ViewForm(sash, SWT.BORDER | SWT.FLAT);
    frame.setTopLeft(createTitle(frame));
    frame.setTopRight(createToolBar(frame));
    content = new Composite(frame, SWT.NONE);
    content.setLayout(stack);
    message = new Text(content, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP);
    EclipseFonts.follow(message, JFaceResources.DIALOG_FONT, message::setFont);
    frame.setContent(content);
    sash.setWeights(1, 3);
    tree.addSelectionChangedListener(event -> {
      if (event.getStructuredSelection().getFirstElement() instanceof ChangedFile selected) {
        select(selected);
      }
    });
    session.addListener(this::updateContent);
    updateContent();
  }

  @Override
  public Control getColorReference( ) {
    return message;
  }

  private void updateContent( ) {
    if (shownFiles != session.files()) {
      shownFiles = session.files();
      showFiles(shownFiles);
    }
    updateThreads();
    if (requestedThread != null && !shownFiles.isLoading()) {
      String thread = requestedThread;
      requestedThread = null;
      showThread(thread);
    }
  }

  private void showFiles( Loaded<List<ChangedFile>> loadedFiles ) {
    if (loadedFiles.value() == null || loadedFiles.value().isEmpty()) {
      files = List.of();
      file = null;
      loading = false;
      tree.setInput(files);
      nameLink.setText("");
      description.setText("");
      showMessage(loadedFiles.isLoading() ? "Loading changes..."
          : loadedFiles.error() != null ? "Unable to load the changes: " + loadedFiles.error()
              : "The pull request contains no changes.");
      sash.setMaximizedControl(loadedFiles.isLoading() ? null : content.getParent());
      return;
    }
    sash.setMaximizedControl(null);
    List<Folder> folders = createFolders(loadedFiles.value());
    files = folders.stream().flatMap(folder -> folder.files().stream()).toList();
    openFiles.stream().filter(openFile -> files.stream().noneMatch(openFile.getFile()::isSameChange)).toList()
        .forEach(this::close);
    tree.setInput(folders);
    tree.expandAll();
    tree.setSelection(new StructuredSelection(files.get(0)));
    scrollToStartWhenShown(tree.getTree());
  }

  /**
   * The tree has no height until the tab is shown for the first time, so the selection is scrolled to its top.
   */
  private static void scrollToStartWhenShown( Tree files ) {
    if (files.getClientArea().height > 0) {
      files.setTopItem(files.getItem(0));
      return;
    }
    files.addControlListener(new ControlAdapter() {
      @Override
      public void controlResized( ControlEvent event ) {
        if (files.getClientArea().height > 0) {
          files.removeControlListener(this);
          files.setTopItem(files.getItem(0));
          files.showSelection();
        }
      }
    });
  }

  private static List<Folder> createFolders( List<ChangedFile> files ) {
    Map<String, List<ChangedFile>> folders = new TreeMap<>();
    files.forEach(changedFile -> folders.computeIfAbsent(changedFile.folder(), name -> new ArrayList<>())
        .add(changedFile));
    return folders.entrySet().stream().map(entry -> new Folder(entry.getKey(), entry.getValue())).toList();
  }

  private Control createTitle( Composite parent ) {
    Composite title = new Composite(parent, SWT.NONE);
    GridLayoutFactory.fillDefaults().numColumns(2).margins(8, 3).applyTo(title);
    nameLink = new Link(title, SWT.NONE);
    nameLink.setToolTipText("Open the file in an editor");
    nameLink.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> LocalFiles.open(file, 0)));
    GridDataFactory.fillDefaults().align(SWT.BEGINNING, SWT.CENTER).applyTo(nameLink);
    description = new CLabel(title, SWT.NONE);
    GridDataFactory.fillDefaults().align(SWT.FILL, SWT.CENTER).grab(true, false).applyTo(description);
    EclipseFonts.follow(title, JFaceResources.DIALOG_FONT, font -> {
      nameLink.setFont(font);
      description.setFont(font);
      title.requestLayout();
    });
    return title;
  }

  private Control createToolBar( Composite parent ) {
    ToolBarManager toolBar = new ToolBarManager(SWT.FLAT);
    toolBar.add(createNavigation("Next Difference", "next_diff_nav", 1));
    toolBar.add(createNavigation("Previous Difference", "prev_diff_nav", -1));
    addDisposeListener(event -> toolBar.dispose());
    return toolBar.createControl(parent);
  }

  /**
   * @param icon Icon of the compare editor.
   */
  private IAction createNavigation( String text, String icon, int step ) {
    ImageDescriptor image = ResourceLocator
        .imageDescriptorFromBundle(CompareUI.PLUGIN_ID, "icons/full/elcl16/" + icon + ".png").orElseThrow();
    return new Action(text, image) {
      @Override
      public void run( ) {
        showDifference(step);
      }
    };
  }

  /**
   * Continues with the next file after the last difference.
   *
   * @param step 1 for the next and -1 for the previous difference.
   */
  void showDifference( int step ) {
    if (loading || file == null || current != null && current.getView().showDifference(step, false)) {
      return;
    }
    int next = files.indexOf(file) + step;
    if (next < 0 || next >= files.size()) {
      getDisplay().beep();
      return;
    }
    tree.setSelection(new StructuredSelection(files.get(next)), true);
    startDifference = step;
  }

  /**
   * Shows a conversation, for outdated ones above the lines.
   */
  void showThread( String id ) {
    if (shownFiles.isLoading()) {
      requestedThread = id;
      return;
    }
    // The error is already shown if the files could not be loaded
    if (files.isEmpty()) {
      return;
    }
    CommentThread thread = threads.stream().filter(other -> other.id().equals(id)).findFirst().orElse(null);
    ChangedFile commentedFile = thread == null ? null
        : files.stream().filter(changedFile -> changedFile.isSubjectOf(thread)).findFirst().orElse(null);
    if (commentedFile == null) {
      MessageDialog.openInformation(getShell(), "Pull Request", "The file is no longer part of the changes.");
      return;
    }
    tree.setSelection(new StructuredSelection(commentedFile), true);
    if (loading) {
      startThread = id;
    }
    else if (current != null) {
      current.showThread(id);
    }
  }

  private TreeViewer createTree( Composite parent ) {
    TreeViewer viewer = new TreeViewer(parent, SWT.SINGLE | SWT.V_SCROLL | SWT.H_SCROLL);
    viewer.setContentProvider(new ITreeContentProvider() {
      @Override
      public Object[] getElements( Object input ) {
        // Files without folder are shown on the first level
        return ((List<?>) input).stream().map(Folder.class::cast)
            .flatMap(folder -> folder.name().isEmpty() ? folder.files().stream() : Stream.of(folder))
            .toArray();
      }

      @Override
      public Object[] getChildren( Object element ) {
        return element instanceof Folder folder ? folder.files().toArray() : new Object[0];
      }

      @Override
      public Object getParent( Object element ) {
        return element instanceof ChangedFile child
            ? ((List<?>) viewer.getInput()).stream().map(Folder.class::cast)
                .filter(folder -> !folder.name().isEmpty() && folder.files().contains(child)).findFirst().orElse(null)
            : null;
      }

      @Override
      public boolean hasChildren( Object element ) {
        return element instanceof Folder;
      }
    });
    viewer.setLabelProvider(new DelegatingStyledCellLabelProvider(new FileLabelProvider()));
    return viewer;
  }

  private final class FileLabelProvider extends LabelProvider implements IStyledLabelProvider {
    @Override
    public StyledString getStyledText( Object element ) {
      if (element instanceof Folder folder) {
        return new StyledString(folder.name());
      }
      ChangedFile changedFile = (ChangedFile) element;
      // Like in the view Git Staging
      StyledString text = new StyledString(
          changedFile.entry().getChangeType() == ChangeType.MODIFY ? "> " + changedFile.name() : changedFile.name());
      // Added and deleted files are shown by the icon
      if (!changedFile.path().equals(changedFile.previousPath())) {
        text.append(" " + changedFile.kind(), StyledString.QUALIFIER_STYLER);
      }
      long comments = threads.stream().filter(thread -> changedFile.isSubjectOf(thread))
          .mapToLong(thread -> thread.comments().size()).sum();
      if (comments > 0) {
        text.append(" (" + comments + ")", StyledString.COUNTER_STYLER);
      }
      return text;
    }

    @Override
    public Image getImage( Object element ) {
      if (element instanceof ChangedFile changedFile) {
        return switch (changedFile.entry().getChangeType()) {
          case ADD -> icons.getImage(FileIcons.get(changedFile.name()), Differencer.ADDITION);
          case DELETE -> icons.getImage(FileIcons.get(changedFile.name()), Differencer.DELETION);
          case MODIFY -> icons.getImage(FileIcons.getModified(changedFile.name()), Differencer.NO_CHANGE);
          default -> icons.getImage(FileIcons.get(changedFile.name()), Differencer.NO_CHANGE);
        };
      }
      // All icons of a tree need the same width
      return icons.getImage(PlatformUI.getWorkbench().getSharedImages().getImage(ISharedImages.IMG_OBJ_FOLDER),
          Differencer.NO_CHANGE);
    }
  }

  private void select( ChangedFile newFile ) {
    if (newFile.equals(file)) {
      return;
    }
    file = newFile;
    startDifference = 0;
    startThread = null;
    showTitle();
    FileChanges open = openFiles.stream().filter(openFile -> openFile.getFile().isSameChange(newFile)).findFirst().orElse(null);
    loading = open == null;
    if (open != null) {
      show(open);
      return;
    }
    Job job = Job.create("Loading changes of " + newFile.name(), monitor -> {
      Loaded<UnifiedDiff> loaded = Loaded.of(newFile::createDiff);
      PlatformUI.getWorkbench().getDisplay().asyncExec(( ) -> {
        // Another file may be selected in the meantime
        if (!isDisposed() && newFile.equals(file)) {
          show(loaded);
        }
      });
      return Status.OK_STATUS;
    });
    job.setSystem(true);
    job.schedule();
  }

  private void showTitle( ) {
    // & would be a mnemonic
    nameLink.setText("<a>" + file.name().replace("&", "&&") + "</a>");
    String kind = file.path().equals(file.previousPath()) ? file.kind() : file.kind() + " from " + file.previousPath();
    description.setText(Stream.of(file.folder(), kind).filter(text -> !text.isEmpty())
        .collect(Collectors.joining(" – ")).replace("&", "&&"));
    description.setToolTipText(file.path());
    nameLink.getParent().layout();
  }

  private void show( Loaded<UnifiedDiff> loaded ) {
    loading = false;
    if (loaded.error() != null) {
      showMessage("Unable to load the changes: " + loaded.error());
      return;
    }
    FileChanges changes = new FileChanges(content, file, loaded.value(), session, this::finished);
    openFiles.add(changes);
    show(changes);
    changes.update(threads);
    if (startDifference != 0) {
      int step = startDifference;
      changes.getView().runAfterLayout(( ) -> changes.getView().showDifference(step, true));
    }
    if (startThread != null) {
      changes.showThread(startThread);
    }
  }

  private void show( FileChanges changes ) {
    current = changes;
    setTopControl(changes.getView());
    closeUnused();
  }

  private void showMessage( String text ) {
    current = null;
    message.setText(text);
    setTopControl(message);
    closeUnused();
  }

  private void setTopControl( Control control ) {
    boolean focus = stack.topControl instanceof DiffView view && isFocused(view);
    // Otherwise another control would get the focus as soon as the other one is hidden
    control.setVisible(true);
    stack.topControl = control;
    content.layout();
    if (focus) {
      control.setFocus();
    }
  }

  private static boolean isFocused( Control control ) {
    Control focus = control.getDisplay().getFocusControl();
    while (focus != null && focus != control) {
      focus = focus.getParent();
    }
    return focus != null;
  }

  private void closeUnused( ) {
    openFiles.stream().filter(openFile -> openFile != current && !openFile.hasUnsentText()).toList().forEach(this::close);
  }

  private void close( FileChanges openFile ) {
    if (openFile == current) {
      current = null;
      message.setText("");
      setTopControl(message);
    }
    openFiles.remove(openFile);
    openFile.dispose();
  }

  private void updateThreads( ) {
    PullRequestDetails details = session.details().value();
    if (details != null && details.threads() != threads) {
      threads = details.threads();
      tree.refresh();
    }
    closeUnused();
    openFiles.forEach(openFile -> openFile.update(threads));
  }

  /**
   * Another file may be shown after a text was sent.
   */
  private void finished( FileChanges changes, String error ) {
    if (error != null && changes != current) {
      MessageDialog.openError(getShell(), "Pull Request",
          "The comment on " + changes.getFile().name() + " was not sent. Its text is still there.\n\n" + error);
    }
  }

  @Override
  public boolean setFocus( ) {
    return tree.getControl().setFocus();
  }
}
