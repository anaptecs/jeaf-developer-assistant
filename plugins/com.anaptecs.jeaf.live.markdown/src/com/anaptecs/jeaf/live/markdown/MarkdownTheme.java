package com.anaptecs.jeaf.live.markdown;

import java.util.HashMap;
import java.util.Map;

import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Device;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.FontMetrics;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.TextLayout;
import org.eclipse.swt.graphics.TextStyle;
import org.eclipse.swt.widgets.Display;

/**
 * Fonts and colors of a text. They are derived from the settings of the user in Eclipse and the colors of the control. If
 * one of them changes, a new theme is needed.
 */
final class MarkdownTheme {
  /**
   * Font size of normal text and the headings in relation to the size in the settings.
   */
  private static final double[] SIZES = { 1, 1.8, 1.45, 1.2, 1.05, 1, 1 };

  private static final int FONT_ATTRIBUTES = TextAttributes.BOLD | TextAttributes.ITALIC | TextAttributes.CODE
      | TextAttributes.CODE_BLOCK | TextAttributes.TABLE | TextAttributes.HEADING;

  private final Device device;

  private final FontData textFont = JFaceResources.getDialogFont().getFontData()[0];

  private final FontData codeFont = JFaceResources.getTextFont().getFontData()[0];

  private final Map<Integer, Font> fonts = new HashMap<>();

  private final Map<String, Integer> widths = new HashMap<>();

  private final Color foreground;

  private final Color background;

  private final Color linkColor;

  private final Color muted;

  private final Color lineColor;

  private final Color codeBackground;

  private final Color errorColor;

  private final int em;

  private final int ascent;

  private final int descent;

  private final Highlighter highlighter;

  MarkdownTheme( StyledText control ) {
    device = control.getDisplay();
    foreground = control.getForeground();
    background = control.getBackground();
    linkColor = findLinkColor(device);
    muted = mix(0.5);
    lineColor = mix(0.2);
    codeBackground = mix(0.06);
    errorColor = JFaceColors.getErrorText(control.getDisplay());
    GC gc = new GC(control);
    gc.setFont(getFont(0));
    FontMetrics metrics = gc.getFontMetrics();
    em = gc.textExtent("M").x;
    ascent = metrics.getAscent() + metrics.getLeading();
    descent = metrics.getDescent();
    gc.dispose();
    highlighter = Highlighter.create(brightness(background) < brightness(foreground));
  }

  private static Color findLinkColor( Device device ) {
    Color color = JFaceColors.getHyperlinkText(Display.getCurrent());
    return color == null ? device.getSystemColor(SWT.COLOR_LINK_FOREGROUND) : color;
  }

  private static int brightness( Color color ) {
    return color.getRed() * 3 + color.getGreen() * 6 + color.getBlue();
  }

  /**
   * @param part Part of the text color.
   */
  private Color mix( double part ) {
    RGB text = foreground.getRGB();
    RGB back = background.getRGB();
    return new Color((int) (text.red * part + back.red * (1 - part)), (int) (text.green * part + back.green * (1 - part)),
        (int) (text.blue * part + back.blue * (1 - part)));
  }

  /**
   * @return <code>false</code> if colors or fonts were changed since the theme was created.
   */
  boolean isCurrent( StyledText control ) {
    return foreground.equals(control.getForeground()) && background.equals(control.getBackground())
        && linkColor.equals(findLinkColor(device)) && textFont.equals(JFaceResources.getDialogFont().getFontData()[0])
        && codeFont.equals(JFaceResources.getTextFont().getFontData()[0]);
  }

  void dispose( ) {
    fonts.values().forEach(Font::dispose);
  }

  Color getForeground( ) {
    return foreground;
  }

  Color getBackground( ) {
    return background;
  }

  Color getLinkColor( ) {
    return linkColor;
  }

  /**
   * @return Color of texts that are less important.
   */
  Color getMuted( ) {
    return muted;
  }

  Color getLineColor( ) {
    return lineColor;
  }

  Color getCodeBackground( ) {
    return codeBackground;
  }

  /**
   * @return Width of the letter M, all distances are based on it.
   */
  int getEm( ) {
    return em;
  }

  /**
   * @return Height of normal text above the baseline.
   */
  int getAscent( ) {
    return ascent;
  }

  /**
   * @return Height of normal text below the baseline.
   */
  int getDescent( ) {
    return descent;
  }

  /**
   * @return <code>null</code> if code is shown in one color.
   */
  Highlighter getHighlighter( ) {
    return highlighter;
  }

  Font getFont( int attributes ) {
    return fonts.computeIfAbsent(attributes & FONT_ATTRIBUTES, key -> {
      boolean code = (key & (TextAttributes.CODE | TextAttributes.CODE_BLOCK | TextAttributes.TABLE)) != 0;
      FontData data = code ? codeFont : textFont;
      int style = ((key & TextAttributes.BOLD) != 0 ? SWT.BOLD : 0) | ((key & TextAttributes.ITALIC) != 0 ? SWT.ITALIC : 0);
      return new Font(device, data.getName(),
          (int) Math.round(data.getHeight() * SIZES[Math.min(6, TextAttributes.headingLevel(key))]), style);
    });
  }

  TextStyle createStyle( int attributes ) {
    TextStyle style = new TextStyle();
    applyTo(style, attributes);
    return style;
  }

  void applyTo( TextStyle style, int attributes ) {
    style.font = getFont(attributes);
    boolean marker = (attributes & TextAttributes.MARKER) != 0;
    if (marker) {
      style.foreground = muted;
    }
    else if ((attributes & TextAttributes.LINK) != 0) {
      style.foreground = linkColor;
      style.underline = true;
      style.underlineStyle = SWT.UNDERLINE_SINGLE;
    }
    int syntax = TextAttributes.syntaxStyle(attributes);
    if (syntax > 0 && highlighter.getStyle(syntax).color() != null) {
      style.foreground = highlighter.getStyle(syntax).color();
    }
    style.strikeout = !marker && (attributes & TextAttributes.STRIKETHROUGH) != 0;
    if ((attributes & TextAttributes.CODE) != 0 && !marker) {
      style.background = codeBackground;
    }
    if ((attributes & TextAttributes.MISSPELLED) != 0) {
      style.underline = true;
      style.underlineStyle = SWT.UNDERLINE_SQUIGGLE;
      style.underlineColor = errorColor;
    }
  }

  /**
   * @return Layout that has to be disposed by the caller.
   */
  TextLayout createLayout( String text, int attributes ) {
    TextLayout layout = new TextLayout(device);
    layout.setFont(getFont(attributes));
    layout.setText(text);
    if (attributes != 0 && !text.isEmpty()) {
      layout.setStyle(createStyle(attributes), 0, text.length() - 1);
    }
    return layout;
  }

  int getWidth( String text, int attributes ) {
    return widths.computeIfAbsent((attributes & FONT_ATTRIBUTES) + ":" + text, key -> {
      TextLayout layout = createLayout(text, attributes & FONT_ATTRIBUTES);
      int width = layout.getBounds().width;
      layout.dispose();
      return width;
    });
  }
}
