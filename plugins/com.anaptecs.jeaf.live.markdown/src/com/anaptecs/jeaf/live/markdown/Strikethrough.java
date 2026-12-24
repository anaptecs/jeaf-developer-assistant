package com.anaptecs.jeaf.live.markdown;

import org.commonmark.node.CustomNode;
import org.commonmark.node.Delimited;
import org.commonmark.node.Node;
import org.commonmark.node.Nodes;
import org.commonmark.node.SourceSpans;
import org.commonmark.node.Text;
import org.commonmark.parser.delimiter.DelimiterProcessor;
import org.commonmark.parser.delimiter.DelimiterRun;

/**
 * Text between ~ or ~~. The extension of commonmark is not part of the Eclipse releases.
 */
final class Strikethrough extends CustomNode implements Delimited {
  private final String delimiter;

  private Strikethrough( String delimiter ) {
    this.delimiter = delimiter;
  }

  @Override
  public String getOpeningDelimiter( ) {
    return delimiter;
  }

  @Override
  public String getClosingDelimiter( ) {
    return delimiter;
  }

  static final class Processor implements DelimiterProcessor {
    @Override
    public char getOpeningCharacter( ) {
      return '~';
    }

    @Override
    public char getClosingCharacter( ) {
      return '~';
    }

    @Override
    public int getMinLength( ) {
      return 1;
    }

    @Override
    public int process( DelimiterRun openingRun, DelimiterRun closingRun ) {
      int length = openingRun.length();
      if (length != closingRun.length() || length > 2) {
        return 0;
      }
      Text opener = openingRun.getOpener();
      Node node = new Strikethrough("~".repeat(length));
      SourceSpans spans = new SourceSpans();
      spans.addAllFrom(openingRun.getOpeners(length));
      for (Node child : Nodes.between(opener, closingRun.getCloser())) {
        node.appendChild(child);
        spans.addAll(child.getSourceSpans());
      }
      spans.addAllFrom(closingRun.getClosers(length));
      node.setSourceSpans(spans.getSourceSpans());
      opener.insertAfter(node);
      return length;
    }
  }
}
