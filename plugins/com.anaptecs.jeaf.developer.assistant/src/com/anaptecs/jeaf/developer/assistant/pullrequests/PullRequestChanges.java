package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.viewers.DelegatingStyledCellLabelProvider;
import org.eclipse.jface.viewers.DelegatingStyledCellLabelProvider.IStyledLabelProvider;
import org.eclipse.jface.viewers.ITreeContentProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.jface.viewers.StyledString;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTException;
import org.eclipse.swt.browser.ProgressListener;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.PlatformUI;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Changed files of a pull request. The selected file is shown in one column together with its comments.
 */
final class PullRequestChanges extends Composite {
  /**
   * Folder with changed files.
   */
  private record Folder(String name, List<ChangedFile> files) {
  }

  private static final Gson GSON = new Gson();

  private final PullRequestSession session;

  /**
   * <code>null</code> if there are no files.
   */
  private TreeViewer tree;

  private final PageBrowser page;

  private ChangedFile file;

  /**
   * <code>null</code> until the changes of the file are loaded.
   */
  private UnifiedDiff diff;

  /**
   * Token of the current page, see {@link DiffPage}.
   */
  private String token = "";

  private boolean pageLoaded;

  /**
   * Comments from the last successful request.
   */
  private List<CommentThread> threads = List.of();

  /**
   * Texts by file that were not sent before another file was selected.
   */
  private final Map<ChangedFile, JsonArray> editors = new HashMap<>();

  PullRequestChanges( Composite parent, PullRequestSession session, Loaded<List<ChangedFile>> files ) {
    super(parent, SWT.NONE);
    this.session = session;
    GridLayoutFactory.fillDefaults().applyTo(this);
    if (files.error() != null || files.value().isEmpty()) {
      page = new PageBrowser(this, null);
      page.showMessage(files.error() != null ? "Unable to load the changes: " + files.error()
          : "The pull request contains no changes.");
      GridDataFactory.fillDefaults().grab(true, true).applyTo(page);
      return;
    }

    SashForm sash = new SashForm(this, SWT.HORIZONTAL);
    GridDataFactory.fillDefaults().grab(true, true).applyTo(sash);
    tree = createTree(sash);
    page = new PageBrowser(sash, this::receive);
    sash.setWeights(1, 4);
    if (page.getBrowser() != null) {
      page.getBrowser().addProgressListener(ProgressListener.completedAdapter(event -> initialize()));
    }
    updateThreads();
    List<Folder> folders = createFolders(files.value());
    tree.setInput(folders);
    tree.expandAll();
    tree.addSelectionChangedListener(event -> {
      if (event.getStructuredSelection().getFirstElement() instanceof ChangedFile selected) {
        select(selected);
      }
    });
    tree.setSelection(new StructuredSelection(folders.get(0).files().get(0)));
    session.addListener(this::updateThreads);
  }

  private static List<Folder> createFolders( List<ChangedFile> files ) {
    Map<String, List<ChangedFile>> folders = new TreeMap<>();
    files.forEach(changedFile -> folders.computeIfAbsent(changedFile.folder(), name -> new ArrayList<>())
        .add(changedFile));
    return folders.entrySet().stream().map(entry -> new Folder(entry.getKey(), entry.getValue())).toList();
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
        return null;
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
      StyledString text = new StyledString(changedFile.name());
      if (!changedFile.kind().isEmpty()) {
        text.append(" " + changedFile.kind(), StyledString.QUALIFIER_STYLER);
      }
      long comments = threads.stream().filter(thread -> DiffPage.belongsTo(thread, changedFile))
          .mapToLong(thread -> thread.comments().size()).sum();
      if (comments > 0) {
        text.append(" (" + comments + ")", StyledString.COUNTER_STYLER);
      }
      return text;
    }

    @Override
    public Image getImage( Object element ) {
      return element instanceof ChangedFile changedFile ? FileIcons.get(changedFile.name())
          : PlatformUI.getWorkbench().getSharedImages().getImage(ISharedImages.IMG_OBJ_FOLDER);
    }
  }

  private void select( ChangedFile newFile ) {
    if (newFile.equals(file)) {
      return;
    }
    saveEditors();
    file = newFile;
    diff = null;
    pageLoaded = false;
    token = "";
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

  private void show( Loaded<UnifiedDiff> loaded ) {
    if (loaded.error() != null) {
      page.showMessage("Unable to load the changes: " + loaded.error());
      return;
    }
    diff = loaded.value();
    token = UUID.randomUUID().toString().replace("-", "");
    String newToken = token;
    ChangedFile newFile = file;
    UnifiedDiff newDiff = diff;
    page.showPage(colors -> DiffPage.create(newFile, newDiff, newToken, !session.isGitHub(), colors));
  }

  /**
   * Adds the comments after the page was loaded.
   */
  private void initialize( ) {
    // Also called for the empty page at the beginning
    if (pageLoaded || diff == null || !Boolean.TRUE.equals(evaluate("return typeof TOKEN !== 'undefined' && TOKEN === '"
        + token + "'"))) {
      return;
    }
    pageLoaded = true;
    updatePage();
    JsonArray saved = editors.remove(file);
    if (saved != null) {
      call("restoreEditors", saved);
    }
  }

  private void updateThreads( ) {
    PullRequestDetails details = session.details().value();
    if (details != null && details.threads() != threads) {
      threads = details.threads();
      tree.refresh();
    }
    updatePage();
  }

  private void updatePage( ) {
    if (pageLoaded) {
      PullRequestDetails details = session.details().value();
      boolean canComment = details != null && details.open() && !session.hasNewCommits();
      // GitHub only allows one unfinished review
      boolean commentNow = details != null && !(session.isGitHub() && details.reviewStarted());
      String notice = session.details().error() != null ? "Unable to load the comments: " + session.details().error()
          : session.hasNewCommits() ? PullRequestServer.NEW_COMMITS : "";
      call("update", DiffPage.createState(file, diff, threads, canComment, commentNow, notice));
    }
  }

  private void call( String function, JsonElement... arguments ) {
    StringBuilder script = new StringBuilder(function).append('(');
    for (int i = 0; i < arguments.length; i++) {
      script.append(i > 0 ? "," : "").append(GSON.toJson(arguments[i]));
    }
    page.getBrowser().execute(script.append(");").toString());
  }

  private Object evaluate( String script ) {
    try {
      return page.getBrowser().evaluate(script);
    }
    catch (SWTException e) {
      // Page has no script yet
      return null;
    }
  }

  private void saveEditors( ) {
    if (pageLoaded && evaluate("return JSON.stringify(saveEditors());") instanceof String json) {
      JsonArray saved = JsonParser.parseString(json).getAsJsonArray();
      if (!saved.isEmpty()) {
        editors.put(file, saved);
      }
    }
  }

  /**
   * Executes an action of the script.
   */
  private void receive( String address ) {
    String prefix = DiffPage.SCRIPT_SCHEME + token + ":";
    if (token.isEmpty() || !address.startsWith(prefix)) {
      return;
    }
    // Spaces are encoded as %20, a plus is part of the text
    JsonObject message = JsonParser.parseString(
        URLDecoder.decode(address.substring(prefix.length()).replace("+", "%2B"), StandardCharsets.UTF_8))
        .getAsJsonObject();
    // The browser is still busy with the address
    getDisplay().asyncExec(( ) -> {
      if (!isDisposed()) {
        execute(message);
      }
    });
  }

  private void execute( JsonObject message ) {
    PullRequest pullRequest = session.pullRequest();
    String text = JsonClient.text(message, "text");
    boolean draft = message.has("draft") && message.get("draft").getAsBoolean();
    String thread = JsonClient.text(message, "thread");
    String comment = JsonClient.text(message, "comment");
    switch (JsonClient.text(message, "action")) {
      case "comment" -> {
        Anchor anchor = new Anchor(file.path(), Side.valueOf(JsonClient.text(message, "startSide")),
            message.get("startLine").getAsInt(), Side.valueOf(JsonClient.text(message, "side")),
            message.get("line").getAsInt(), false);
        NewComment newComment = new NewComment(anchor, file.previousPath(), text, draft);
        String headCommit = session.details().value().headCommit();
        submit(message, "Commenting on", !draft,
            ( server, login ) -> server.addComment(pullRequest, headCommit, newComment, login));
      }
      case "reply" -> submit(message, "Commenting on", !draft,
          ( server, login ) -> server.reply(pullRequest, thread, text, draft, login));
      case "edit" -> submit(message, "Changing comment of", false,
          ( server, login ) -> server.editComment(pullRequest, comment, text, login));
      case "delete" -> {
        if (MessageDialog.openConfirm(getShell(), "Delete Comment", "Do you want to delete this comment?")) {
          change("Deleting comment of", ( server, login ) -> server.deleteComment(pullRequest, comment, login), true);
        }
      }
      case "resolve" -> {
        boolean resolved = message.get("resolved").getAsBoolean();
        change("Changing comment of", ( server, login ) -> server.resolve(pullRequest, thread, resolved, login), false);
      }
      case "open" -> LocalFiles.open(file, message.get("line").getAsInt());
      default -> throw new IllegalArgumentException(message.toString());
    }
  }

  private void change( String name, PullRequestLoader.Change change, boolean visible ) {
    session.changeComment(name, change, visible, error -> {
      if (error != null) {
        MessageDialog.openError(getShell(), "Pull Request", error);
      }
    });
  }

  /**
   * Sends the text of an editor. Afterwards the editor is closed or shows the error.
   */
  private void submit( JsonObject message, String name, boolean visible, PullRequestLoader.Change change ) {
    ChangedFile commentedFile = file;
    String editor = JsonClient.text(message, "editor");
    session.changeComment(name, change, visible, error -> {
      if (commentedFile.equals(file) && pageLoaded) {
        call("finished", GSON.toJsonTree(editor), GSON.toJsonTree(error));
        return;
      }
      // Another file is shown in the meantime
      for (JsonElement saved : List.copyOf(editors.getOrDefault(commentedFile, new JsonArray()).asList())) {
        JsonObject savedEditor = saved.getAsJsonObject();
        if (editor.equals(JsonClient.text(savedEditor, "id"))) {
          if (error == null) {
            editors.get(commentedFile).remove(saved);
          }
          else {
            savedEditor.addProperty("busy", false);
            savedEditor.addProperty("error", error);
          }
        }
      }
      if (error != null) {
        MessageDialog.openError(getShell(), "Pull Request",
            "The comment on " + commentedFile.name() + " was not sent. Its text is still there.\n\n" + error);
      }
    });
  }

  @Override
  public boolean setFocus( ) {
    return tree != null ? tree.getControl().setFocus() : page.setFocus();
  }
}
