package com.anaptecs.jeaf.live.markdown;

import java.net.MalformedURLException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.dialogs.ErrorDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.util.IPropertyChangeListener;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.AccessibleControlAdapter;
import org.eclipse.swt.accessibility.AccessibleControlEvent;
import org.eclipse.swt.accessibility.AccessibleTextEvent;
import org.eclipse.swt.accessibility.AccessibleTextExtendedAdapter;
import org.eclipse.swt.custom.ST;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.custom.TextChangeListener;
import org.eclipse.swt.custom.TextChangedEvent;
import org.eclipse.swt.custom.TextChangingEvent;
import org.eclipse.swt.custom.VerifyKeyListener;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.events.VerifyEvent;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Caret;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;

import com.anaptecs.jeaf.live.markdown.EditHistory.Edit;
import com.anaptecs.jeaf.live.markdown.MarkdownSource.ViewChange;
import com.anaptecs.jeaf.live.markdown.ParsedMarkdown.CodeBlock;
import com.anaptecs.jeaf.live.markdown.SpellCheck.Misspelling;

/**
 * Text control that shows Markdown formatted. It uses the fonts from the settings of Eclipse.
 * <p>
 * Methods of {@link StyledText} work with the visible text only. The complete Markdown is available with
 * {@link #getMarkdown()}.
 */
public final class MarkdownText extends StyledText {
  /**
   * Above this number of characters it is faster to replace the complete text.
   */
  private static final int MANY_CHANGES = 5_000;

  /**
   * Width in letters if a layout asks for the preferred size.
   */
  private static final int PREFERRED_WIDTH = 60;

  private static final Pattern LIST_ENTRY =
      Pattern.compile("(?<indent>\\s*)(?:(?<bullet>[-*+])|(?<number>\\d{1,8})(?<sign>[.)]))(?<space> +)"
          + "(?<task>\\[[ xX]](?: +|$))?(?<text>.*)");

  private final MarkdownSource source = new MarkdownSource();

  private final EditHistory history = new EditHistory();

  private final Pictures pictures;

  private final LineFormatter formatter;

  /**
   * <code>true</code> for texts that are part of something else and don't scroll.
   */
  private final boolean compact;

  /**
   * Indent of the text in em.
   */
  private final int indent;

  private final Caret defaultCaret;

  private final Display display = getDisplay();

  private final List<Runnable> modeListeners = new ArrayList<>();

  private final List<MarkdownChangeListener> changeListeners = new ArrayList<>();

  private final SourceCommand sourceCommand;

  private final SpellCheck spelling = new SpellCheck(this);

  private MarkdownTheme theme;

  private MarkdownMode mode;

  private ParsedMarkdown markdown = new ParsedMarkdown("", true, null, TextLinks.NONE);

  private Set<Integer> openSections = new HashSet<>();

  private LanguageField languageField;

  private Consumer<String> linkHandler = this::openWebPage;

  /**
   * <code>null</code> if pictures can't be pasted.
   */
  private Function<byte[], CompletionStage<String>> pictureStore;

  private int storedPictures;

  private boolean htmlSupported = true;

  private boolean undoSupported = true;

  private boolean pictureZoom = true;

  private TextLinks textLinks = TextLinks.NONE;

  private final VerifyKeyListener keyListener = this::handleKey;

  private int availableWidth;

  /**
   * Text control is changed by this class and not by the user.
   */
  private boolean updating;

  /**
   * Number of actions of the text control that are not finished yet.
   */
  private int busy;

  /**
   * An accent or another composed character is being typed.
   */
  private boolean composing;

  /**
   * Current change is not part of the history, as it comes from there.
   */
  private boolean undoing;

  /**
   * Text control still shows the previous text.
   */
  private boolean newText;

  /**
   * Markdown was changed and has to be parsed again.
   */
  private boolean changed;

  /**
   * Marks of misspelled words were changed and have to be shown.
   */
  private boolean spellingChanged;

  private boolean mouseDown;

  private boolean dragged;

  /**
   * Selection before the mouse button was pressed.
   */
  private int[] previousCursors;

  /**
   * Column that is kept when the cursor is moved up and down, -1 for none.
   */
  private int goalX = -1;

  /**
   * @param style Styles of {@link StyledText}. Without {@link SWT#V_SCROLL}, the text has no margin, so that it can be used
   * as part of other controls. With {@link SWT#BORDER}, the margin is as small as in an input field.
   */
  public MarkdownText( Composite parent, int style, MarkdownMode mode ) {
    super(parent, style | SWT.WRAP);
    this.mode = mode;
    compact = (style & SWT.V_SCROLL) == 0;
    indent = compact || (style & SWT.BORDER) != 0 ? 0 : 2;
    defaultCaret = getCaret();
    pictures = new Pictures(getDisplay(), this::pictureLoaded);
    formatter = new LineFormatter(this, pictures, indent);
    createTheme();
    availableWidth = PREFERRED_WIDTH * theme.getEm();
    applyMode();
    addTextListeners();
    addKeyListeners();
    addMouseListeners();
    addAccessibility();
    sourceCommand = new SourceCommand(this);
    addPaintObjectListener(event -> {
      if (event.style.data instanceof Drawing drawing) {
        event.gc.setAntialias(SWT.ON);
        event.gc.setLineWidth(1);
        drawing.draw(event.gc, theme, pictures, event.x, event.y + event.ascent, event.style.metrics);
      }
    });
    addListener(SWT.Paint, event -> {
      if (theme.isCurrent(this)) {
        formatter.paintLeftSide(event.gc, theme);
      }
      else {
        getDisplay().asyncExec(this::updateTheme);
      }
    });
    addListener(SWT.Resize, event -> {
      useWidth(getClientArea().width - getLeftMargin() - getRightMargin());
      placeLanguageField();
    });
    if (getVerticalBar() != null) {
      getVerticalBar().addListener(SWT.Selection, event -> placeLanguageField());
    }
    IPropertyChangeListener fontListener = event -> updateTheme();
    JFaceResources.getFontRegistry().addListener(fontListener);
    addDisposeListener(event -> {
      JFaceResources.getFontRegistry().removeListener(fontListener);
      defaultCaret.dispose();
      pictures.dispose();
      theme.dispose();
    });
  }

  /**
   * Replaces the complete text. This can't be undone.
   */
  public void setMarkdown( String text ) {
    checkWidget();
    endComposition();
    source.setText(withUnixLineBreaks(text));
    history.clear();
    spelling.clear();
    newText = true;
    parse();
    openSections = new HashSet<>(markdown.initiallyOpenSections());
    goalX = -1;
    update(0, 0, false);
  }

  private static String withUnixLineBreaks( String text ) {
    return text.replace("\r\n", "\n").replace('\r', '\n');
  }

  /**
   * @return Complete Markdown with \n as line break.
   */
  public String getMarkdown( ) {
    checkWidget();
    return source.toString();
  }

  /**
   * Replaces a part of the Markdown. The cursor and the selection stay at the same text.
   *
   * @param offset Position in the Markdown.
   */
  public void replaceMarkdown( int offset, int length, String text ) {
    checkWidget();
    endComposition();
    String inserted = withUnixLineBreaks(text);
    remember(offset, offset + length, inserted);
    replaceSource(offset, length, inserted);
  }

  /**
   * The cursor and the selection stay at the same text.
   */
  private void replaceSource( int offset, int length, String inserted ) {
    int[] cursors = getSourceCursors();
    for (int i = 0; i < cursors.length; i++) {
      if (cursors[i] >= offset + length && cursors[i] > offset) {
        cursors[i] += inserted.length() - length;
      }
      else if (cursors[i] > offset) {
        cursors[i] = offset + Math.min(cursors[i] - offset, inserted.length());
      }
    }
    replaceSource(offset, offset + length, inserted, cursors[0], cursors[1]);
  }

  public void addMarkdownListener( MarkdownChangeListener listener ) {
    checkWidget();
    changeListeners.add(listener);
  }

  /**
   * Same as {@link #setMarkdown(String)}.
   */
  @Override
  public void setText( String text ) {
    setMarkdown(text);
  }

  public MarkdownMode getMode( ) {
    checkWidget();
    return mode;
  }

  public void setMode( MarkdownMode newMode ) {
    checkWidget();
    endComposition();
    mode = newMode;
    openSections = new HashSet<>(markdown.initiallyOpenSections());
    applyMode();
    spelling.clear();
    refresh(true);
    checkSpelling();
    sourceCommand.update();
    fireModeChanged();
  }

  /**
   * Switches between live editing and source. Texts that are only displayed don't change.
   */
  public void toggleSource( ) {
    checkWidget();
    if (mode != MarkdownMode.DISPLAY) {
      setMode(mode == MarkdownMode.SOURCE ? MarkdownMode.LIVE : MarkdownMode.SOURCE);
      showSelection();
    }
  }

  /**
   * @param listener Is called after the mode or the shortcut to change it was changed.
   */
  public void addModeListener( Runnable listener ) {
    modeListeners.add(listener);
  }

  void fireModeChanged( ) {
    List.copyOf(modeListeners).forEach(Runnable::run);
  }

  /**
   * @return Shortcut to switch to the source or <code>null</code>.
   */
  String getSourceShortcut( ) {
    return sourceCommand.getShortcut();
  }

  /**
   * @param folder Folder for pictures with a relative path, <code>null</code> to ignore them.
   */
  public void setBaseFolder( Path folder ) {
    setBaseFolder(folder, folder);
  }

  /**
   * @param folder Folder for pictures and links with a relative path, <code>null</code> to ignore them.
   * @param root Only files below this folder are used. Paths starting with a slash refer to it.
   */
  public void setBaseFolder( Path folder, Path root ) {
    checkWidget();
    pictures.setFolder(folder, root);
    refresh(true);
  }

  /**
   * @param link Address of a link.
   * @return File below the root folder that doesn't have to exist, <code>null</code> for all other links.
   * @see #setBaseFolder(Path, Path)
   */
  public Path getLinkedFile( String link ) {
    checkWidget();
    return pictures.getFile(link);
  }

  /**
   * @param handler Is called with the address of a link that was clicked. By default, web pages are opened in the browser.
   */
  public void setLinkHandler( Consumer<String> handler ) {
    checkWidget();
    linkHandler = handler;
  }

  /**
   * @param supported <code>false</code> to show HTML tags as normal text.
   */
  public void setHtmlSupported( boolean supported ) {
    checkWidget();
    htmlSupported = supported;
    parse();
    openSections = new HashSet<>(markdown.initiallyOpenSections());
    refresh(true);
  }

  /**
   * @param links Words that are shown as links with their addresses, for example names of users. They have no effect in code.
   */
  public void setTextLinks( Map<String, String> links ) {
    checkWidget();
    textLinks = new TextLinks(links);
    parse();
    refresh(true);
  }

  /**
   * @param resolver Returns the address from which a picture is loaded, for example if it is only available with a temporary
   *        address. Pictures that are already loaded don't change.
   */
  public void setPictureResolver( UnaryOperator<String> resolver ) {
    checkWidget();
    pictures.setResolver(resolver);
  }

  /**
   * Allows to paste pictures.
   *
   * @param store Receives a picture as PNG and returns its address. The result has to be completed in the UI thread. If it
   *        fails, the picture is removed from the text without a message.
   */
  public void setPictureStore( Function<byte[], CompletionStage<String>> store ) {
    checkWidget();
    pictureStore = store;
  }

  /**
   * @param supported <code>false</code> if the changes are undone by somebody else, for example an editor.
   */
  public void setUndoSupported( boolean supported ) {
    checkWidget();
    undoSupported = supported;
    history.clear();
  }

  /**
   * @param enabled <code>false</code> if a click on a picture only places the cursor. By default, it enlarges the
   *        picture.
   */
  public void setPictureZoom( boolean enabled ) {
    checkWidget();
    pictureZoom = enabled;
  }

  private void applyMode( ) {
    boolean editable = mode != MarkdownMode.DISPLAY;
    setEditable(editable);
    setCaret(editable ? defaultCaret : null);
  }

  // Changes by the user

  private void addTextListeners( ) {
    getContent().addTextChangeListener(new TextChangeListener() {
      @Override
      public void textChanging( TextChangingEvent event ) {
        MarkdownText.this.textChanging(event);
      }

      @Override
      public void textChanged( TextChangedEvent event ) {
        // Everything is done before the change
      }

      @Override
      public void textSet( TextChangedEvent event ) {
        // The text is only set by this class
      }
    });
    addVerifyListener(event -> {
      busy++;
      // Is typed by accident on macOS if the option key is still pressed after a bracket
      if (event.text.equals("\u00A0")) {
        event.text = " ";
      }
      // On Windows, the enter key and the clipboard use other line breaks
      event.text = withUnixLineBreaks(event.text);
    });
    addExtendedModifyListener(event -> {
      busy--;
      goalX = -1;
      refresh(false);
    });
    addCaretListener(event -> refresh(false));
    // The settings or the dictionary may have been changed
    addListener(SWT.FocusIn, event -> checkSpelling());
    addListener(SWT.FocusOut, event -> {
      endComposition();
      refresh(false);
    });
  }

  private void textChanging( TextChangingEvent event ) {
    formatter.linesChange(getContent().getLineAtOffset(event.start), event.replaceLineCount, event.newLineCount);
    if (updating) {
      return;
    }
    if (busy == 0) {
      // Accents and other composed characters are not reported as normal input
      composing = !event.newText.isEmpty();
      if (!composing) {
        getDisplay().asyncExec(( ) -> {
          if (!isDisposed()) {
            refresh(false);
          }
        });
      }
    }
    int start = source.caretToSource(event.start);
    int end = event.replaceCharCount == 0 ? start : endToSource(event.start + event.replaceCharCount);
    if (!undoing) {
      remember(start, end, event.newText);
    }
    source.replace(start, end, event.newText);
    spelling.textChanges(start, end, event.newText.length());
    changed = true;
    changeListeners.forEach(listener -> listener.markdownChanged(start, end - start, event.newText));
  }

  /**
   * Has to be called before the Markdown is changed.
   */
  private void remember( int start, int end, String text ) {
    if (undoSupported) {
      history.add(new Edit(start, source.substring(start, end), text, getSourceCaret()));
    }
  }

  /**
   * Accents wait for the next key. They stay in the text as they are if the user does something else.
   */
  private void endComposition( ) {
    if (composing && MacInput.SUPPORTED) {
      composing = false;
      MacInput.finish(this);
    }
  }

  /**
   * End of a selection. Drawings are always selected with all of their characters.
   */
  private int endToSource( int viewOffset ) {
    int end = source.toSource(viewOffset, false);
    // The text control has already removed its formats if this is called during a change
    boolean drawn = end > 0 && source.isHidden(end) && markdown.drawingAt(end - 1, mode, openSections) != null;
    return drawn ? source.toSource(viewOffset, true) : end;
  }

  /**
   * Takes back the last change of the Markdown.
   */
  public void undo( ) {
    checkWidget();
    endComposition();
    Edit edit = mode == MarkdownMode.DISPLAY ? null : history.undo();
    if (edit != null) {
      replaceSource(edit.offset(), edit.insertedEnd(), edit.removed(), edit.caret(), edit.caret());
    }
  }

  public void redo( ) {
    checkWidget();
    endComposition();
    Edit edit = mode == MarkdownMode.DISPLAY ? null : history.redo();
    if (edit != null) {
      replaceSource(edit.offset(), edit.removedEnd(), edit.inserted(), edit.insertedEnd(), edit.insertedEnd());
    }
  }

  /**
   * @return <code>false</code> if there is no change that can be taken back with {@link #undo()}.
   */
  public boolean canUndo( ) {
    checkWidget();
    return mode != MarkdownMode.DISPLAY && history.canUndo();
  }

  public boolean canRedo( ) {
    checkWidget();
    return mode != MarkdownMode.DISPLAY && history.canRedo();
  }

  private void replaceSourceAsEdit( int start, int end, String text, int caret ) {
    remember(start, end, text);
    replaceSource(start, end, text, caret, caret);
  }

  private void replaceSource( int start, int end, String text, int anchor, int caret ) {
    undoing = true;
    busy++;
    // Nothing may be hidden in the changed range, so that both texts can be changed in the same way
    BitSet visible = source.getHidden();
    visible.clear(Math.max(0, start - 1), Math.min(source.length(), end + 1) + 1);
    updating = true;
    hide(visible);
    updating = false;
    int viewStart = source.toView(start);
    getContent().replaceTextRange(viewStart, source.toView(end) - viewStart, text);
    busy--;
    undoing = false;
    goalX = -1;
    parse();
    update(anchor, caret, false);
  }

  /**
   * Starts the next entry of a list, or ends the list if the current entry is empty.
   */
  private boolean continueList( ) {
    int caret = getSourceCaret();
    int line = markdown.lineAt(caret);
    if (!getEditable() || getSelectionCount() > 0 || markdown.listDepth(line, mode) == 0 || markdown.isCode(line, mode)) {
      return false;
    }
    int start = markdown.lineStart(line);
    int end = markdown.lineEnd(line);
    Matcher entry = LIST_ENTRY.matcher(source.substring(start, end));
    if (!entry.matches() || caret < start + entry.start("text")) {
      return false;
    }
    if (entry.group("text").isBlank()) {
      // Without an empty line, the next text would still belong to the list
      boolean separate = line > 0 && markdown.lineEnd(line - 1) > markdown.lineStart(line - 1);
      replaceSourceAsEdit(start, end, separate ? "\n" : "", separate ? start + 1 : start);
    }
    else {
      String number = entry.group("number");
      String marker = number == null ? entry.group("bullet") : Integer.parseInt(number) + 1 + entry.group("sign");
      String next = "\n" + entry.group("indent") + marker + entry.group("space") + (entry.group("task") == null ? "" : "[ ] ");
      replaceSourceAsEdit(caret, caret, next, caret + next.length());
    }
    showSelection();
    return true;
  }

  // Cursor and selection

  /**
   * @return Selected range of the Markdown: offset and length.
   */
  public Point getMarkdownSelection( ) {
    checkWidget();
    Point selection = getSelection();
    int start = source.caretToSource(selection.x);
    return new Point(start, selection.x == selection.y ? 0 : endToSource(selection.y) - start);
  }

  /**
   * Selects a range of the Markdown and scrolls to it.
   */
  public void setMarkdownSelection( int offset, int length ) {
    checkWidget();
    setSourceSelection(offset, offset + length);
    showSelection();
  }

  /**
   * Places the cursor at a heading and scrolls to it.
   *
   * @param anchor Name of the heading in links without #.
   * @return <code>false</code> if there is no such heading.
   */
  public boolean showHeading( String anchor ) {
    checkWidget();
    int offset = markdown.headingAt(anchor);
    if (offset >= 0) {
      setSourceCaret(offset);
      setTopIndex(getLineAtOffset(source.toView(offset)));
    }
    return offset >= 0;
  }

  /**
   * @return Start of the selection and position of the cursor.
   */
  private int[] getSourceCursors( ) {
    Point selection = getSelection();
    int caret = getCaretOffset();
    int anchor = caret == selection.x ? selection.y : selection.x;
    return new int[] { source.caretToSource(anchor), source.caretToSource(caret) };
  }

  int getSourceCaret( ) {
    return source.caretToSource(getCaretOffset());
  }

  void setSourceCaret( int offset ) {
    setSourceSelection(offset, offset);
  }

  /**
   * @param caret End of the selection with the cursor.
   */
  void setSourceSelection( int anchor, int caret ) {
    endComposition();
    if (changed) {
      parse();
    }
    goalX = -1;
    update(anchor, caret, false);
  }

  String getSelectedMarkdown( ) {
    Point selection = getSelection();
    return selection.x == selection.y ? "" : source.substring(source.caretToSource(selection.x), endToSource(selection.y));
  }

  int toView( int offset ) {
    return source.toView(offset);
  }

  private void select( int anchor, int caret ) {
    int viewAnchor = source.toView(anchor);
    int viewCaret = source.toView(caret);
    Point selection = getSelection();
    if (getCaretOffset() != viewCaret || selection.x != Math.min(viewAnchor, viewCaret)
        || selection.y != Math.max(viewAnchor, viewCaret)) {
      setSelectionRange(viewAnchor, viewCaret - viewAnchor);
    }
  }

  // Display

  private void parse( ) {
    markdown = new ParsedMarkdown(source.toString(), htmlSupported, theme.getHighlighter(), textLinks);
    changed = false;
    checkSpelling();
  }

  void checkSpelling( ) {
    if (getEditable()) {
      spelling.start(markdown);
    }
  }

  /**
   * Can be called by any thread.
   */
  void spellingChecked( ParsedMarkdown checked, List<Misspelling> misspellings ) {
    if (!display.isDisposed()) {
      display.asyncExec(( ) -> {
        // After a change, the text is checked again
        if (!isDisposed() && checked == markdown && !changed && getEditable() && spelling.setMisspellings(misspellings)) {
          spellingChanged = true;
          refresh(false);
        }
      });
    }
  }

  /**
   * @return Actions to correct the misspelled word at a position in this control or to add it to the dictionary, empty if there
   *         is no such word.
   */
  public List<IAction> getSpellingActions( int x, int y ) {
    int offset = characterAt(x, y);
    return offset < 0 ? List.of() : spelling.createActions(source.toSource(offset, true));
  }

  private void refresh( boolean force ) {
    if (updating || busy > 0 || composing || mouseDown) {
      return;
    }
    if (changed) {
      parse();
    }
    int[] cursors = getSourceCursors();
    update(cursors[0], cursors[1], force);
  }

  private void update( int anchor, int caret, boolean force ) {
    int[] cursors = mode == MarkdownMode.DISPLAY ? new int[0] : new int[] { anchor, caret };
    BitSet hidden = markdown.createHidden(mode, openSections, cursors);
    updating = true;
    if (force || newText || spellingChanged || source.countChanges(hidden) > 0 || !formatter.isComplete()) {
      spellingChanged = false;
      setRedraw(false);
      int position = getLocationAtOffset(Math.min(source.toView(caret), getCharCount())).y;
      hide(hidden);
      formatter.format(new LineFormatter.State(markdown, source, mode, openSections, spelling.getRanges(), cursors), theme,
          availableWidth, force);
      select(anchor, caret);
      // Keep the line with the cursor at the same place, even if lines above appear or disappear
      int difference = getLocationAtOffset(source.toView(caret)).y - position;
      if (difference != 0 && mode != MarkdownMode.DISPLAY) {
        setTopPixel(getTopPixel() + difference);
      }
      setRedraw(true);
    }
    else {
      select(anchor, caret);
    }
    updating = false;
    placeLanguageField();
  }

  private void hide( BitSet hidden ) {
    if (newText || source.countChanges(hidden) > MANY_CHANGES) {
      newText = false;
      source.hide(hidden);
      getContent().setText(source.visibleText());
      formatter.reset();
      return;
    }
    List<ViewChange> changes = source.hide(hidden);
    for (ViewChange change : changes) {
      getContent().replaceTextRange(change.offset(), change.removed(), change.inserted());
    }
  }

  private void createTheme( ) {
    theme = new MarkdownTheme(this);
    setFont(theme.getFont(0));
    if (!compact) {
      int margin = indent == 0 ? theme.getEm() / 3 : theme.getEm();
      setMargins(margin, margin, margin, margin);
    }
    // Lines are only changed if they differ from this value
    setIndent(indent * theme.getEm());
    setWrapIndent(indent * theme.getEm());
  }

  private void updateTheme( ) {
    if (isDisposed() || theme.isCurrent(this)) {
      return;
    }
    MarkdownTheme oldTheme = theme;
    createTheme();
    parse();
    if (languageField != null) {
      languageField.dispose();
      languageField = null;
    }
    refresh(true);
    oldTheme.dispose();
    sizeChanged();
  }

  private void pictureLoaded( ) {
    refresh(true);
    sizeChanged();
  }

  private void sizeChanged( ) {
    if (compact) {
      requestLayout();
    }
  }

  private void useWidth( int width ) {
    if (width == availableWidth || width <= 0) {
      return;
    }
    availableWidth = width;
    if (formatter.dependsOnWidth()) {
      refresh(true);
    }
  }

  @Override
  public Point computeSize( int widthHint, int heightHint, boolean flushCache ) {
    checkWidget();
    // Tables and pictures depend on the width
    int currentWidth = availableWidth;
    useWidth(widthHint == SWT.DEFAULT ? PREFERRED_WIDTH * theme.getEm() : widthHint - getLeftMargin() - getRightMargin());
    Point size = super.computeSize(widthHint, heightHint, flushCache);
    useWidth(currentWidth);
    return size;
  }

  /**
   * @return <code>null</code> if there is normal text at this position.
   */
  private Drawing drawingAt( int viewOffset ) {
    StyleRange range = viewOffset < 0 || viewOffset >= getCharCount() ? null : getStyleRangeAtOffset(viewOffset);
    return range != null && range.data instanceof Drawing drawing ? drawing : null;
  }

  // Language of a code block

  private void placeLanguageField( ) {
    CodeBlock block = mode == MarkdownMode.LIVE && theme.getHighlighter() != null ? markdown.codeBlockAt(getSourceCaret()) : null;
    if (block != null) {
      if (languageField == null) {
        languageField = new LanguageField(this, this::selectLanguage);
      }
      languageField.show(source.substring(block.languageStart(), block.languageEnd()), theme.getHighlighter(),
          getLineAtOffset(source.toView(block.start())));
    }
    else if (languageField != null) {
      languageField.hide();
    }
  }

  LanguageField getLanguageField( ) {
    return languageField;
  }

  private void selectLanguage( String name ) {
    int caret = getSourceCaret();
    CodeBlock block = markdown.codeBlockAt(caret);
    if (block != null) {
      int start = block.languageStart();
      int end = block.languageEnd();
      replaceSourceAsEdit(start, end, name, caret >= end ? caret + name.length() - (end - start) : Math.min(caret, start));
    }
  }

  // Keys

  private void addKeyListeners( ) {
    super.addVerifyKeyListener(keyListener);
    addListener(SWT.Traverse, event -> {
      // Shift + Enter is a line break and must not press the default button of a dialog
      if (event.detail == SWT.TRAVERSE_RETURN && getEditable()) {
        event.doit = false;
      }
    });
  }

  /**
   * @param listener Is called before the keys are handled by this class, so that it can use them for something else.
   */
  @Override
  public void addVerifyKeyListener( VerifyKeyListener listener ) {
    super.removeVerifyKeyListener(keyListener);
    super.addVerifyKeyListener(listener);
    super.addVerifyKeyListener(keyListener);
  }

  private void handleKey( VerifyEvent event ) {
    if (!event.doit) {
      return;
    }
    if ((event.stateMask & SWT.MOD1) != 0 && Character.toLowerCase(event.keyCode) == 'z') {
      event.doit = false;
      if ((event.stateMask & SWT.SHIFT) != 0) {
        redo();
      }
      else {
        undo();
      }
    }
    else if (event.character == SWT.CR && event.stateMask == 0 && continueList()) {
      event.doit = false;
    }
  }

  @Override
  public void invokeAction( int action ) {
    boolean select = action == ST.SELECT_LINE_UP || action == ST.SELECT_LINE_DOWN;
    boolean vertical = select || action == ST.LINE_UP || action == ST.LINE_DOWN;
    int x = !vertical ? -1 : goalX < 0 ? getLocationAtOffset(getCaretOffset()).x : goalX;
    Point selection = getSelection();
    int anchor = getCaretOffset() == selection.x ? selection.y : selection.x;
    busy++;
    super.invokeAction(action);
    if (vertical) {
      // The text control forgets the column if lines change in the meantime
      int offset = offsetNear(x);
      setSelectionRange(select ? anchor : offset, select ? offset - anchor : 0);
    }
    busy--;
    goalX = x;
    refresh(false);
    showSelection();
  }

  /**
   * @return Position in the visual line of the cursor that is closest to the coordinate.
   */
  private int offsetNear( int x ) {
    int caret = getCaretOffset();
    int y = getLocationAtOffset(caret).y;
    int line = getLineAtOffset(caret);
    int lineEnd = getOffsetAtLine(line) + getLine(line).length();
    int offset = getOffsetAtPoint(new Point(x, y + 1));
    if (offset < 0 || getLineAtOffset(offset) != line) {
      offset = caret;
      int step = getLocationAtOffset(caret).x < x ? 1 : -1;
      while (offset + step >= getOffsetAtLine(line) && offset + step <= lineEnd) {
        Point next = getLocationAtOffset(offset + step);
        if (next.y != y || step < 0 && next.x < x) {
          break;
        }
        offset += step;
      }
      return offset;
    }
    if (offset < lineEnd) {
      Point next = getLocationAtOffset(offset + 1);
      if (next.y == y && next.x - x < x - getLocationAtOffset(offset).x) {
        return offset + 1;
      }
    }
    return offset;
  }

  /**
   * Copies the Markdown of the selected text.
   */
  @Override
  public void copy( ) {
    String text = getSelectedMarkdown();
    if (!text.isEmpty()) {
      Clipboard clipboard = new Clipboard(getDisplay());
      clipboard.setContents(new Object[] { text }, new Transfer[] { TextTransfer.getInstance() });
      clipboard.dispose();
    }
  }

  /**
   * If there is no text in the clipboard, a picture is pasted.
   *
   * @see #setPictureStore(Function)
   */
  @Override
  public void paste( ) {
    checkWidget();
    byte[] picture = pictureStore == null || !getEditable() ? null : ClipboardPicture.get(getDisplay());
    if (picture == null) {
      super.paste();
    }
    else {
      insertPicture(picture);
    }
  }

  /**
   * Replaces the selection by a picture. A placeholder is shown until it is stored.
   *
   * @see #setPictureStore(Function)
   */
  public void insertPicture( byte[] png ) {
    checkWidget();
    endComposition();
    storedPictures++;
    String placeholder = "[Uploading picture " + storedPictures + "...]";
    Point selection = getMarkdownSelection();
    replaceSourceAsEdit(selection.x, selection.x + selection.y, placeholder, selection.x + placeholder.length());
    showSelection();
    pictureStore.apply(png).whenComplete(( address, error ) -> {
      if (!isDisposed()) {
        pictureStored(placeholder, png, error == null ? address : null);
      }
    });
  }

  /**
   * @param address <code>null</code> if the picture could not be stored.
   */
  private void pictureStored( String placeholder, byte[] png, String address ) {
    endComposition();
    String text = "";
    if (address != null) {
      pictures.put(address, png);
      text = "![Screenshot](" + address + ")";
    }
    // It may have been moved or deleted in the meantime
    int offset = source.toString().indexOf(placeholder);
    history.substitute(offset, placeholder, text);
    if (offset >= 0) {
      replaceSource(offset, placeholder.length(), text);
      showSelection();
    }
  }

  @Override
  public void cut( ) {
    copy();
    if (getSelectionCount() > 0 && getEditable()) {
      invokeAction(ST.DELETE_NEXT);
    }
  }

  // Mouse

  private void addMouseListeners( ) {
    // Has to be called before the listeners of the text control, as these already move the cursor
    Listener mouse = this::handleMouse;
    int[] types = { SWT.MouseDown, SWT.MouseMove, SWT.MouseUp };
    for (int type : types) {
      getDisplay().addFilter(type, mouse);
    }
    addDisposeListener(event -> {
      for (int type : types) {
        getDisplay().removeFilter(type, mouse);
      }
    });
  }

  private void handleMouse( Event event ) {
    if (event.widget == this && event.type == SWT.MouseDown) {
      endComposition();
    }
    if (event.widget != this || event.button > 1) {
      return;
    }
    if (event.type == SWT.MouseDown) {
      mouseDown = true;
      dragged = false;
      goalX = -1;
      previousCursors = getSourceCursors();
    }
    else if (event.type == SWT.MouseMove) {
      dragged |= mouseDown;
      if (!mouseDown) {
        hover(event.x, event.y, event.stateMask);
      }
    }
    else {
      mouseDown = false;
      if (dragged || !click(event.x, event.y, event.stateMask)) {
        refresh(false);
      }
    }
  }

  private void hover( int x, int y, int stateMask ) {
    String link = linkAt(x, y);
    boolean active = link != null && canOpenLinks(stateMask) || mode == MarkdownMode.DISPLAY && disclosureAt(x, y) >= 0
        || pictureAt(x, y, stateMask) != null;
    setCursor(active ? getDisplay().getSystemCursor(SWT.CURSOR_HAND) : null);
    String toolTip = link;
    if (link == null && drawingAt(characterAt(x, y)) instanceof Picture picture) {
      toolTip = pictures.getProblem(picture.path());
    }
    if (toolTip == null ? getToolTipText() != null : !toolTip.equals(getToolTipText())) {
      setToolTipText(toolTip);
    }
  }

  /**
   * While editing, a normal click only places the cursor.
   */
  private boolean canOpenLinks( int stateMask ) {
    return mode == MarkdownMode.DISPLAY || (stateMask & SWT.MOD1) != 0;
  }

  /**
   * @return Offset of the visible character at this position, -1 if there is none.
   */
  private int characterAt( int x, int y ) {
    int offset = getOffsetAtPoint(new Point(x, y));
    // On the right half of a character, the text control returns the position behind it
    if (offset > 0 && getTextBounds(offset - 1, offset - 1).contains(x, y)) {
      return offset - 1;
    }
    return offset < getCharCount() ? offset : -1;
  }

  /**
   * @return Address of the link at a position in this control, <code>null</code> if there is none.
   */
  public String linkAt( int x, int y ) {
    int offset = characterAt(x, y);
    if (offset < 0) {
      return null;
    }
    int position = source.toSource(offset, true);
    if (drawingAt(offset) instanceof MarkdownTable table) {
      Rectangle bounds = getTextBounds(offset, offset);
      int inTable = table.offsetAt(theme, x - bounds.x, y - bounds.y, true);
      return inTable < 0 ? null : markdown.linkAt(position + inTable);
    }
    return markdown.linkAt(position);
  }

  /**
   * @return Picture that is enlarged by a click, <code>null</code> if there is none.
   */
  private Picture pictureAt( int x, int y, int stateMask ) {
    return pictureZoom && (stateMask & SWT.MODIFIER_MASK) == 0 && drawingAt(characterAt(x, y)) instanceof Picture picture
        && pictures.get(picture.path()) != null ? picture : null;
  }

  private void enlarge( Picture picture ) {
    // The cursor would show the Markdown of the picture
    if (previousCursors != null) {
      setSourceSelection(previousCursors[0], previousCursors[1]);
    }
    // The text control has to handle the click first
    getDisplay().asyncExec(( ) -> {
      Image image = isDisposed() ? null : pictures.get(picture.path());
      if (image != null) {
        PictureWindow.open(this, image, picture.getDescription());
      }
    });
  }

  /**
   * @return Start of the section with the title at this position, -1 for none.
   */
  private int disclosureAt( int x, int y ) {
    int offset = characterAt(x, y);
    if (offset < 0) {
      return -1;
    }
    for (int i = getOffsetAtLine(getLineAtOffset(offset)); i <= offset; i++) {
      if (drawingAt(i) instanceof Disclosure) {
        return source.toSource(i, true);
      }
    }
    return -1;
  }

  /**
   * @return <code>true</code> if something was clicked that reacts on it.
   */
  boolean click( int x, int y, int stateMask ) {
    String link = canOpenLinks(stateMask) ? linkAt(x, y) : null;
    if (link != null) {
      linkHandler.accept(link);
      return true;
    }
    Picture picture = pictureAt(x, y, stateMask);
    if (picture != null) {
      enlarge(picture);
      return true;
    }
    if (mode == MarkdownMode.DISPLAY) {
      int section = disclosureAt(x, y);
      if (section >= 0) {
        toggle(section);
      }
      return section >= 0;
    }
    int offset = characterAt(x, y);
    Drawing drawing = drawingAt(offset);
    int start = drawing == null ? 0 : source.toSource(offset, true);
    if (drawing instanceof CheckBox box) {
      replaceSourceAsEdit(start + 1, start + 2, box.checked() ? " " : "x", getSourceCaret());
      return true;
    }
    if (drawing instanceof MarkdownTable table) {
      Rectangle bounds = getTextBounds(offset, offset);
      setSourceCaret(start + table.offsetAt(theme, x - bounds.x, y - bounds.y, false));
      return true;
    }
    return false;
  }

  private void toggle( int section ) {
    if (!openSections.remove(section)) {
      openSections.add(section);
    }
    refresh(true);
    sizeChanged();
  }

  /**
   * Opens a web page in the browser. Texts may be written by others, so an error is shown for all other links, for example
   * to local files or applications.
   */
  public void openWebPage( String link ) {
    try {
      if (!link.regionMatches(true, 0, "https://", 0, 8) && !link.regionMatches(true, 0, "http://", 0, 7)) {
        throw new MalformedURLException("This link is not supported: " + link);
      }
      PlatformUI.getWorkbench().getBrowserSupport().getExternalBrowser().openURL(URI.create(link).toURL());
    }
    catch (PartInitException | MalformedURLException | IllegalArgumentException e) {
      IStatus status = new Status(IStatus.ERROR, MarkdownText.class, e.getMessage(), e);
      ILog.of(MarkdownText.class).log(status);
      ErrorDialog.openError(getShell(), "Open Link", "Unable to open the link.", status);
    }
  }

  // Screen readers

  private void addAccessibility( ) {
    getAccessible().addAccessibleTextListener(new AccessibleTextExtendedAdapter() {
      @Override
      public void getText( AccessibleTextEvent event ) {
        // Longer texts have to keep their length, as they are used together with offsets
        if (event.end == event.start + 1 && drawingAt(event.start) != null) {
          event.result = describe(event.start, event.end);
        }
      }
    });
    getAccessible().addAccessibleControlListener(new AccessibleControlAdapter() {
      @Override
      public void getValue( AccessibleControlEvent event ) {
        if (mode == MarkdownMode.DISPLAY) {
          event.result = describe(0, getCharCount());
        }
      }
    });
  }

  /**
   * @return Visible text with descriptions of the drawings.
   */
  String describe( int start, int end ) {
    StringBuilder result = new StringBuilder();
    int position = start;
    for (StyleRange range : end > start ? getStyleRanges(start, end - start) : new StyleRange[0]) {
      if (range.data instanceof Drawing drawing) {
        result.append(getContent().getTextRange(position, range.start - position)).append(drawing.getDescription());
        position = range.start + range.length;
      }
    }
    return result.append(getContent().getTextRange(position, end - position)).toString();
  }

  /**
   * @return <code>true</code> if the text control, the Markdown and the formats fit together.
   */
  boolean isConsistent( ) {
    return source.visibleText().equals(getText()) && formatter.isComplete();
  }
}
