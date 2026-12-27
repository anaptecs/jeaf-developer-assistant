package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.DelegatingStyledCellLabelProvider;
import org.eclipse.jface.viewers.DelegatingStyledCellLabelProvider.IStyledLabelProvider;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.viewers.StyledString;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.VerifyEvent;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.ImageDataProvider;
import org.eclipse.swt.graphics.PaletteData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;

import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Proposes users after an @ in a text field.
 */
final class MentionPopup {
  private static final Pattern MENTION =
      Pattern.compile("(?:^|[^\\p{L}\\p{N}_@./-])@([\\p{L}\\p{N}_.-]*)$");

  private static final int MAX_LINES = 12;

  private final MarkdownText text;

  private final PeopleSearch search;

  /**
   * <code>null</code> if nothing is proposed.
   */
  private Shell popup;

  private TableViewer viewer;

  private List<Person> people = List.of();

  /**
   * Position behind the @ in the Markdown or -1 if no mention is typed.
   */
  private int start = -1;

  private String query = "";

  /**
   * <code>true</code> while a changed text is not checked yet.
   */
  private boolean updating;

  private MentionPopup( MarkdownText text, PeopleSearch search ) {
    this.text = text;
    this.search = search;
  }

  static void install( MarkdownText text, PeopleSearch search ) {
    MentionPopup mention = new MentionPopup(text, search);
    // The caret is moved after the text was changed
    text.addMarkdownListener(( offset, length, inserted ) -> mention.updateLater());
    text.addVerifyKeyListener(mention::handleKey);
    // Keys like Escape would close the dialog, instead they are sent to the listener for keys
    text.addListener(SWT.Traverse, event -> event.doit &= mention.popup == null);
    text.addListener(SWT.MouseDown, event -> mention.close());
    text.addListener(SWT.FocusOut, event -> mention.closeWithoutFocus());
    Shell shell = text.getShell();
    Listener shellListener = event -> mention.close();
    shell.addListener(SWT.Move, shellListener);
    shell.addListener(SWT.Resize, shellListener);
    text.addListener(SWT.Dispose, event -> mention.close());
  }

  private void updateLater( ) {
    if (!updating) {
      updating = true;
      text.getDisplay().asyncExec(( ) -> {
        updating = false;
        if (!text.isDisposed()) {
          update();
        }
      });
    }
  }

  private void update( ) {
    int caret = text.getMarkdownSelection().x;
    Matcher matcher = MENTION.matcher(text.getMarkdown().substring(0, caret));
    if (!matcher.find()) {
      close();
      return;
    }
    query = matcher.group(1);
    start = caret - query.length();
    search.find(query, this::show);
  }

  private void show( List<Person> newPeople, String message ) {
    Person selected = selectedPerson();
    people = newPeople;
    if (people.isEmpty() && message.isEmpty()) {
      closePopup();
      return;
    }
    if (popup == null) {
      createPopup();
    }
    List<Object> entries = new ArrayList<>(people);
    if (!message.isEmpty()) {
      entries.add(message);
    }
    viewer.setInput(entries);
    select(selected == null ? 0 : Math.max(0, people.indexOf(selected)));
    resize(entries.size());
    popup.setVisible(true);
  }

  private void createPopup( ) {
    popup = new Shell(text.getShell(), SWT.NO_TRIM | SWT.ON_TOP | SWT.NO_FOCUS | SWT.BORDER);
    popup.setLayout(new FillLayout());
    // Below the @ also if more letters are typed
    Point caret = getCaretLocation();
    popup.setLocation(caret.x, caret.y + getLineHeight());
    viewer = new TableViewer(popup, SWT.SINGLE | SWT.V_SCROLL | SWT.NO_FOCUS);
    viewer.setContentProvider(ArrayContentProvider.getInstance());
    Table table = viewer.getTable();
    table.setFont(JFaceResources.getDialogFont());
    // Pictures are drawn above it
    Image space = createSpace(table);
    table.addListener(SWT.Dispose, event -> space.dispose());
    viewer.setLabelProvider(new PersonLabelProvider(space));
    UserPictures.get().followAll(table);
    table.addListener(SWT.MouseDown, event -> {
      TableItem item = table.getItem(new Point(event.x, event.y));
      if (item != null && item.getData() instanceof Person person) {
        insert(person);
      }
    });
  }

  /**
   * @return Transparent image as high as a line of text.
   */
  private static Image createSpace( Table table ) {
    GC gc = new GC(table);
    int size = gc.getFontMetrics().getHeight();
    gc.dispose();
    return new Image(table.getDisplay(), (ImageDataProvider) zoom -> {
      ImageData data = new ImageData(size * zoom / 100, size * zoom / 100, 24, new PaletteData(0xFF0000, 0xFF00, 0xFF));
      data.alphaData = new byte[data.width * data.height];
      return data;
    });
  }

  /**
   * Login with picture, followed by the full name.
   */
  private static final class PersonLabelProvider extends DelegatingStyledCellLabelProvider {
    PersonLabelProvider( Image space ) {
      super(new Texts(space));
    }

    @Override
    protected void paint( Event event, Object element ) {
      super.paint(event, element);
      if (element instanceof Person person) {
        Rectangle bounds = ((TableItem) event.item).getImageBounds(0);
        int size = Math.min(bounds.width, bounds.height);
        UserPictures.get().paint(event.gc, new User(person.login(), person.picture()), bounds.x + (bounds.width - size) / 2,
            bounds.y + (bounds.height - size) / 2, size);
      }
    }
  }

  private static final class Texts extends LabelProvider implements IStyledLabelProvider {
    private final Image space;

    Texts( Image space ) {
      this.space = space;
    }

    @Override
    public StyledString getStyledText( Object element ) {
      if (element instanceof Person person) {
        StyledString label = new StyledString(person.login());
        return person.name().isEmpty() ? label : label.append(" " + person.name(), StyledString.QUALIFIER_STYLER);
      }
      return new StyledString(element.toString(), StyledString.QUALIFIER_STYLER);
    }

    @Override
    public Image getImage( Object element ) {
      return element instanceof Person ? space : null;
    }
  }

  private void resize( int lines ) {
    Table table = viewer.getTable();
    Point size = popup.computeSize(SWT.DEFAULT, table.getItemHeight() * Math.min(lines, MAX_LINES));
    Rectangle screen = text.getMonitor().getClientArea();
    Point location = popup.getLocation();
    int top = getCaretLocation().y;
    int bottom = top + getLineHeight();
    popup.setBounds(Math.max(screen.x, Math.min(location.x, screen.x + screen.width - size.x)),
        // Above the line if there is not enough space
        bottom + size.y > screen.y + screen.height ? top - size.y : bottom, size.x, size.y);
  }

  /**
   * @return Position on the screen.
   */
  private Point getCaretLocation( ) {
    return text.toDisplay(text.getLocationAtOffset(text.getCaretOffset()));
  }

  private int getLineHeight( ) {
    return text.getLineHeight(text.getCaretOffset());
  }

  private Person selectedPerson( ) {
    int index = popup == null ? -1 : viewer.getTable().getSelectionIndex();
    return index >= 0 && index < people.size() ? people.get(index) : null;
  }

  private void select( int index ) {
    // Not for the message
    if (!people.isEmpty()) {
      viewer.getTable().setSelection(Math.floorMod(index, people.size()));
    }
    else {
      viewer.getTable().deselectAll();
    }
  }

  private void handleKey( VerifyEvent event ) {
    if (popup == null) {
      return;
    }
    if (event.keyCode == SWT.ESC) {
      close();
      event.doit = false;
      return;
    }
    Person selected = selectedPerson();
    if (selected == null || (event.stateMask & SWT.MODIFIER_MASK) != 0) {
      return;
    }
    switch (event.keyCode) {
      case SWT.ARROW_DOWN, SWT.ARROW_UP -> {
        select(people.indexOf(selected) + (event.keyCode == SWT.ARROW_DOWN ? 1 : -1));
        event.doit = false;
      }
      case SWT.CR, SWT.KEYPAD_CR, SWT.TAB -> {
        insert(selected);
        event.doit = false;
      }
      case SWT.ARROW_LEFT, SWT.ARROW_RIGHT, SWT.HOME, SWT.END -> close();
      default -> {
      }
    }
  }

  private void insert( Person person ) {
    int from = start;
    int length = query.length();
    close();
    String login = person.login() + " ";
    text.replaceMarkdown(from, length, login);
    text.setMarkdownSelection(from + login.length(), 0);
    text.setFocus();
  }

  private void closeWithoutFocus( ) {
    // A click into the list may take the focus
    text.getDisplay().asyncExec(( ) -> {
      if (!text.isDisposed() && !text.isFocusControl() && (popup == null || !viewer.getTable().isFocusControl())) {
        close();
      }
    });
  }

  private void close( ) {
    search.cancel();
    start = -1;
    closePopup();
  }

  private void closePopup( ) {
    if (popup != null) {
      popup.dispose();
      popup = null;
      viewer = null;
    }
    people = List.of();
  }
}
