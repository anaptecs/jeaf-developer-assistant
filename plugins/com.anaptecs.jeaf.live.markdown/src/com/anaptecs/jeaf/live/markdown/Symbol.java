package com.anaptecs.jeaf.live.markdown;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.GlyphMetrics;
import org.eclipse.swt.graphics.TextLayout;

/**
 * Character that is written with its HTML name or number, for example &amp;copy;.
 */
record Symbol( String text, int attributes ) implements Drawing {
  static final Pattern ENTITY = Pattern.compile("&(?:#\\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z][A-Za-z0-9]{1,31});");

  private static final Parser PARSER = Parser.builder().build();

  private static final Map<String, String> DECODED = new ConcurrentHashMap<>();

  /**
   * @return <code>null</code> if the name is unknown.
   */
  static String decode( String entity ) {
    String text = DECODED.computeIfAbsent(entity, key -> {
      // The names are only available via the parser. The letters keep spaces from being removed.
      StringBuilder parsed = new StringBuilder();
      PARSER.parse("x" + key + "x").accept(new AbstractVisitor() {
        @Override
        public void visit( Text node ) {
          parsed.append(node.getLiteral());
        }
      });
      return parsed.substring(1, parsed.length() - 1);
    });
    return text.equals(entity) ? null : text;
  }

  static String decodeAll( String text ) {
    return ENTITY.matcher(text).replaceAll(match -> {
      String symbol = decode(match.group());
      return Matcher.quoteReplacement(symbol == null ? match.group() : symbol);
    });
  }

  @Override
  public GlyphMetrics measure( MarkdownTheme theme, Pictures pictures, int width ) {
    return new GlyphMetrics(theme.getAscent(), theme.getDescent(), theme.getWidth(text, attributes));
  }

  @Override
  public void draw( GC gc, MarkdownTheme theme, Pictures pictures, int x, int baseline, GlyphMetrics metrics ) {
    TextLayout layout = theme.createLayout(text, attributes);
    gc.setForeground(theme.getForeground());
    layout.draw(gc, x, baseline - layout.getLineMetrics(0).getAscent() - layout.getLineMetrics(0).getLeading());
    layout.dispose();
  }

  @Override
  public String getDescription( ) {
    return text;
  }
}
