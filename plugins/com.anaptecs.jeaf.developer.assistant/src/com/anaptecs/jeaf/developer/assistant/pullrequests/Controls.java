package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.function.Supplier;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.preference.JFacePreferences;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontMetrics;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Layout;
import org.eclipse.ui.forms.events.IHyperlinkListener;
import org.eclipse.ui.forms.widgets.Hyperlink;

import com.anaptecs.jeaf.developer.assistant.pullrequests.EclipseFonts.FontUser;

/**
 * Creates controls with the fonts and colors of Eclipse.
 */
final class Controls {
  private static final Color GOOD = new Color(45, 164, 78);

  private static final Color BAD = new Color(229, 83, 75);

  private static final Color OPEN = new Color(191, 135, 0);

  /**
   * The link of SWT is always underlined.
   */
  private static final class Link extends Hyperlink {
    private Link( Composite parent, int style ) {
      super(parent, style);
      // Same position as other texts
      marginWidth = LABEL_MARGIN;
      setMarginHeight(0);
    }

    private void setMarginHeight( int height ) {
      marginHeight = height;
    }
  }

  /**
   * Labels have a margin on macOS.
   */
  static final int LABEL_MARGIN = Platform.OS.isMac() ? 2 : 0;

  static final DateTimeFormatter DATE =
      DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault());

  private Controls( ) {
  }

  static Composite composite( Composite parent, Layout layout ) {
    Composite composite = new Composite(parent, SWT.NONE);
    composite.setLayout(layout);
    ControlColors.follow(composite);
    focusColumnOnClick(composite);
    return composite;
  }

  /**
   * Columns are as wide as their longest text. Only texts that can be wrapped are narrower if there is not enough space.
   */
  static Composite table( Composite parent, int columns ) {
    return composite(parent, new TextTableLayout(columns));
  }

  /**
   * @param style {@link SWT#WRAP} or {@link SWT#NONE}.
   */
  static Label label( Composite parent, String text, int style ) {
    Label label = createLabel(parent, text, style);
    ControlColors.follow(label);
    return label;
  }

  /**
   * @param style {@link SWT#WRAP} or {@link SWT#NONE}.
   */
  static Label label( Composite parent, String text, int style, Supplier<Color> color ) {
    Label label = createLabel(parent, text, style);
    ControlColors.follow(label, color);
    return label;
  }

  private static Label createLabel( Composite parent, String text, int style ) {
    Label label = new Label(parent, style);
    // & would be a mnemonic
    label.setText(text.replace("&", "&&"));
    EclipseFonts.follow(label, JFaceResources.DIALOG_FONT, label::setFont);
    focusColumnOnClick(label);
    return label;
  }

  static Label muted( Composite parent, String text, int style ) {
    return label(parent, text, style, Controls::getMutedColor);
  }

  static Color getMutedColor( ) {
    return JFaceResources.getColorRegistry().get(JFacePreferences.QUALIFIER_COLOR);
  }

  static Label bold( Composite parent, String text ) {
    return bold(label(parent, text, SWT.NONE));
  }

  private static Label bold( Label label ) {
    EclipseFonts.follow(label, JFaceResources.DIALOG_FONT,
        font -> label.setFont(JFaceResources.getFontRegistry().getBold(JFaceResources.DIALOG_FONT)));
    return label;
  }

  /**
   * @param style {@link SWT#WRAP} or {@link SWT#NONE}.
   */
  static Hyperlink link( Composite parent, String text, int style, Runnable action ) {
    Link link = new Link(parent, style);
    link.setText(text);
    ControlColors.follow(link, ( ) -> JFaceColors.getHyperlinkText(parent.getDisplay()));
    link.setCursor(parent.getDisplay().getSystemCursor(SWT.CURSOR_HAND));
    link.addHyperlinkListener(IHyperlinkListener.linkActivatedAdapter(event -> action.run()));
    EclipseFonts.follow(link, JFaceResources.DIALOG_FONT, link::setFont);
    return link;
  }

  /**
   * @return Link or normal text if the address is empty or not supported.
   */
  static Control webLink( Composite parent, String text, String url, int style ) {
    return WebLinks.isSupported(url) ? link(parent, text, style, ( ) -> WebLinks.open(url, parent.getShell()))
        : label(parent, text, style);
  }

  /**
   * Link with the font for code on the same line as other texts.
   */
  static void codeLink( Composite parent, String text, String url ) {
    Control link = webLink(parent, text, url, SWT.NONE);
    FontUser fontUser = font -> {
      link.setFont(JFaceResources.getTextFont());
      if (link instanceof Link codeLink) {
        codeLink.setMarginHeight(Math.max(0, getAscent(link, JFaceResources.getDialogFont()) - getAscent(link, link.getFont())));
      }
    };
    EclipseFonts.follow(link, JFaceResources.TEXT_FONT, fontUser);
    EclipseFonts.follow(link, JFaceResources.DIALOG_FONT, fontUser);
  }

  private static int getAscent( Control control, Font font ) {
    GC gc = new GC(control);
    try {
      gc.setFont(font);
      FontMetrics metrics = gc.getFontMetrics();
      return metrics.getAscent() + metrics.getLeading();
    }
    finally {
      gc.dispose();
    }
  }

  static void picture( Composite parent, User user ) {
    UserPicture picture = new UserPicture(parent, user);
    ControlColors.follow(picture);
    focusColumnOnClick(picture);
  }

  static void symbol( Composite parent, boolean good, boolean bad ) {
    bold(label(parent, good ? "✓" : bad ? "✗" : "●", SWT.NONE, ( ) -> good ? GOOD : bad ? BAD : OPEN));
  }

  /**
   * @param count Number of entries or -1 if the section is not a list.
   */
  static void title( Composite parent, String title, int count ) {
    Composite row = table(parent, 2);
    row.setLayoutData(new ColumnLayout.Item(parent.getChildren().length == 1 ? 0 : 1.85, 0));
    bold(row, title);
    if (count >= 0) {
      muted(row, String.valueOf(count), SWT.NONE);
    }
    Label line = new Label(parent, SWT.SEPARATOR | SWT.HORIZONTAL);
    line.setLayoutData(new ColumnLayout.Item(0.31, 0));
  }

  static void clear( Composite composite ) {
    for (Control control : composite.getChildren()) {
      control.dispose();
    }
  }

  private static void focusColumnOnClick( Control control ) {
    control.addListener(SWT.MouseDown, event -> ScrollArea.of(control).setFocus());
  }
}
