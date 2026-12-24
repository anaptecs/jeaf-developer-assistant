package com.anaptecs.jeaf.live.markdown;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Combo;

import com.anaptecs.jeaf.live.markdown.Highlighter.Language;

/**
 * Field next to the start of a code block to select its language.
 */
final class LanguageField {
  private static final String PLAIN_TEXT = "Plain Text";

  private final StyledText text;

  private final Combo combo;

  /**
   * Name for each item of the field.
   */
  private final List<String> names = new ArrayList<>();

  private String language;

  /**
   * @param selected Is called with the name of the selected language, which is empty for plain text.
   */
  LanguageField( StyledText text, Consumer<String> selected ) {
    this.text = text;
    combo = new Combo(text, SWT.READ_ONLY | SWT.DROP_DOWN);
    combo.setFont(JFaceResources.getDialogFont());
    combo.setToolTipText("Language of the code");
    combo.setCursor(text.getDisplay().getSystemCursor(SWT.CURSOR_ARROW));
    combo.addListener(SWT.Selection, event -> {
      selected.accept(names.get(combo.getSelectionIndex()));
      text.setFocus();
    });
  }

  /**
   * @param name Name from the Markdown text, may be empty or unknown.
   */
  void show( String name, Highlighter highlighter, int line ) {
    if (!name.equals(language)) {
      language = name;
      fill(name, highlighter);
    }
    Point size = combo.getSize();
    combo.setLocation(text.getClientArea().width - text.getRightMargin() - size.x,
        text.getLinePixel(line) + (text.getLineHeight(text.getOffsetAtLine(line)) - size.y) / 2);
    combo.setVisible(true);
  }

  private void fill( String name, Highlighter highlighter ) {
    combo.removeAll();
    names.clear();
    add(PLAIN_TEXT, "");
    Language known = highlighter.findLanguage(name);
    for (Language item : highlighter.getLanguages()) {
      add(item.label(), item.equals(known) ? name : item.names().get(0));
    }
    if (!names.contains(name)) {
      add(name, name);
    }
    combo.select(names.indexOf(name));
    combo.pack();
  }

  private void add( String label, String name ) {
    combo.add(label);
    names.add(name);
  }

  void hide( ) {
    combo.setVisible(false);
  }

  Combo getCombo( ) {
    return combo;
  }

  void dispose( ) {
    combo.dispose();
  }
}
