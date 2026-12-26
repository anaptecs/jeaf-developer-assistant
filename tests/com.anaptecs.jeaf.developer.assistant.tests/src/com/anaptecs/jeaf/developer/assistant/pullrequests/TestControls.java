package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.forms.widgets.AbstractHyperlink;
import org.eclipse.ui.forms.widgets.ExpandableComposite;
import org.eclipse.ui.forms.widgets.Hyperlink;
import org.eclipse.ui.forms.widgets.ToggleHyperlink;

import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Finds and uses the controls of the overview.
 */
final class TestControls {
  private TestControls( ) {
  }

  /**
   * @return Controls that are not hidden, also if they are outside of the visible area.
   */
  static <T extends Control> List<T> all( Control root, Class<T> type ) {
    return shown(root).filter(type::isInstance).map(type::cast).toList();
  }

  private static Stream<Control> shown( Control control ) {
    return !control.getVisible() ? Stream.empty() : Stream.concat(Stream.of(control),
        control instanceof Composite composite ? Stream.of(composite.getChildren()).flatMap(TestControls::shown) : Stream.empty());
  }

  /**
   * @return Texts in the order of the controls, collapsed sections only consist of their title.
   */
  static List<String> texts( Control root ) {
    return shown(root).map(TestControls::text).filter(Objects::nonNull).toList();
  }

  private static String text( Control control ) {
    return control instanceof Label label && (label.getStyle() & SWT.SEPARATOR) == 0 ? label.getText().replace("&&", "&")
        : control instanceof Hyperlink link ? link.getText() : control instanceof MarkdownText text ? text.getMarkdown()
            : control instanceof Badge badge ? "[" + badge.getText() + "]" : null;
  }

  static List<Hyperlink> links( Control root, String text ) {
    return all(root, Hyperlink.class).stream().filter(link -> text.equals(link.getText())).toList();
  }

  static void click( AbstractHyperlink link ) {
    pressEnter(link);
  }

  private static void pressEnter( Control control ) {
    Event event = new Event();
    event.character = '\r';
    control.notifyListeners(SWT.KeyDown, event);
  }

  static void toggle( ExpandableComposite section ) {
    pressEnter(all(section, ToggleHyperlink.class).get(0));
  }

  static ExpandableComposite section( Control root, String title ) {
    return all(root, ExpandableComposite.class).stream().filter(section -> section.getText().endsWith(title)).findFirst()
        .orElse(null);
  }

  static Button button( Control root, String text ) {
    return all(root, Button.class).stream().filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
  }

  static void press( Control root, String button ) {
    button(root, button).notifyListeners(SWT.Selection, new Event());
  }

  /**
   * Selects lines of a diff with the mouse in order to comment on them.
   */
  static void gutter( DiffView view, int firstLine, int lastLine ) {
    Canvas gutter = Stream.of(view.getChildren()).filter(Canvas.class::isInstance).map(Canvas.class::cast).findFirst().orElseThrow();
    int x = view.getLeftMargin() - 5;
    gutter.notifyListeners(SWT.MouseDown, mouseEvent(view, x, firstLine));
    gutter.notifyListeners(SWT.MouseMove, mouseEvent(view, x, lastLine));
    gutter.notifyListeners(SWT.MouseUp, mouseEvent(view, x, lastLine));
  }

  static Event mouseEvent( DiffView view, int x, int line ) {
    Event event = new Event();
    event.button = 1;
    event.x = x;
    event.y = view.getLinePixel(line) + view.getLineVerticalIndent(line) + 1;
    return event;
  }
}
