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
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;

/**
 * Proposes users after an @ in a text field. Same behavior as in diff.js.
 */
final class MentionPopup {
  private static final Pattern MENTION =
      Pattern.compile("(?:^|[^\\p{L}\\p{N}_@./-])@([\\p{L}\\p{N}_.-]*)$");

  private static final int MAX_LINES = 12;

  private final Text text;

  private final PeopleSearch search;

  /**
   * <code>null</code> if nothing is proposed.
   */
  private Shell popup;

  private TableViewer viewer;

  private List<Person> people = List.of();

  /**
   * Position behind the @ or -1 if no mention is typed.
   */
  private int start = -1;

  private String query = "";

  /**
   * <code>true</code> while a changed text is not checked yet.
   */
  private boolean updating;

  private MentionPopup( Text text, PeopleSearch search ) {
    this.text = text;
    this.search = search;
  }

  static void install( Text text, PeopleSearch search ) {
    MentionPopup mention = new MentionPopup(text, search);
    // The caret is moved after the text was changed
    text.addListener(SWT.Modify, event -> mention.updateLater());
    text.addListener(SWT.KeyDown, mention::handleKey);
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
    int caret = text.getSelection().x;
    Matcher matcher = MENTION.matcher(text.getText().substring(0, caret));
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
    Point caret = text.toDisplay(text.getCaretLocation());
    popup.setLocation(caret.x, caret.y + text.getLineHeight());
    viewer = new TableViewer(popup, SWT.SINGLE | SWT.V_SCROLL | SWT.NO_FOCUS);
    viewer.setContentProvider(ArrayContentProvider.getInstance());
    viewer.setLabelProvider(new DelegatingStyledCellLabelProvider(new PersonLabelProvider()));
    Table table = viewer.getTable();
    table.setFont(JFaceResources.getDialogFont());
    table.addListener(SWT.MouseDown, event -> {
      TableItem item = table.getItem(new Point(event.x, event.y));
      if (item != null && item.getData() instanceof Person person) {
        insert(person);
      }
    });
  }

  private static final class PersonLabelProvider extends LabelProvider implements IStyledLabelProvider {
    @Override
    public StyledString getStyledText( Object element ) {
      if (element instanceof Person person) {
        StyledString label = new StyledString(person.login());
        return person.name().isEmpty() ? label : label.append(" " + person.name(), StyledString.QUALIFIER_STYLER);
      }
      return new StyledString(element.toString(), StyledString.QUALIFIER_STYLER);
    }
  }

  private void resize( int lines ) {
    Table table = viewer.getTable();
    Point size = popup.computeSize(SWT.DEFAULT, table.getItemHeight() * Math.min(lines, MAX_LINES));
    Rectangle screen = text.getMonitor().getClientArea();
    Point location = popup.getLocation();
    int top = text.toDisplay(text.getCaretLocation()).y;
    popup.setBounds(Math.max(screen.x, Math.min(location.x, screen.x + screen.width - size.x)),
        // Above the line if there is not enough space
        top + text.getLineHeight() + size.y > screen.y + screen.height ? top - size.y : top + text.getLineHeight(), size.x,
        size.y);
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

  private void handleKey( Event event ) {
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
    int to = start + query.length();
    close();
    text.setSelection(from, to);
    text.insert(person.login() + " ");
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
