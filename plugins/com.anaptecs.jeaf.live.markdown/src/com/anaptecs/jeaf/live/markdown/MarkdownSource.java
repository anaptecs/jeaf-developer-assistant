package com.anaptecs.jeaf.live.markdown;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Complete Markdown text and the part of it that is hidden. Offsets in the Markdown are called source offsets, offsets in
 * the visible text view offsets.
 */
final class MarkdownSource {
  /**
   * Change of the visible text.
   */
  record ViewChange( int offset, int removed, String inserted ) {
  }

  private final StringBuilder text = new StringBuilder();

  private BitSet hidden = new BitSet();

  void setText( String newText ) {
    text.setLength(0);
    text.append(newText);
    hidden = new BitSet();
  }

  int length( ) {
    return text.length();
  }

  char charAt( int offset ) {
    return text.charAt(offset);
  }

  String substring( int start, int end ) {
    return text.substring(start, end);
  }

  boolean isHidden( int offset ) {
    return hidden.get(offset);
  }

  int nextVisible( int offset ) {
    return hidden.nextClearBit(offset);
  }

  BitSet getHidden( ) {
    return (BitSet) hidden.clone();
  }

  int toView( int offset ) {
    return offset - hidden.get(0, offset).cardinality();
  }

  /**
   * @param after <code>true</code> for the position behind the hidden characters if there are any.
   */
  int toSource( int viewOffset, boolean after ) {
    int offset = 0;
    int remaining = viewOffset;
    while (true) {
      int start = hidden.nextSetBit(offset);
      if (start < 0 || start - offset > remaining || !after && start - offset == remaining) {
        return offset + remaining;
      }
      remaining -= start - offset;
      offset = hidden.nextClearBit(start);
    }
  }

  int caretToSource( int viewOffset ) {
    int start = toSource(viewOffset, false);
    // Stay in the line if the hidden characters belong to the end of it
    return hidden.get(start) && text.charAt(start) == '\n' ? start : toSource(viewOffset, true);
  }

  /**
   * Hidden characters around the changed ones keep their state.
   */
  void replace( int start, int end, String newText ) {
    text.replace(start, end, newText);
    BitSet newHidden = hidden.get(0, start);
    int delta = newText.length() - (end - start);
    for (int from = hidden.nextSetBit(end); from >= 0;) {
      int to = hidden.nextClearBit(from);
      newHidden.set(from + delta, to + delta);
      from = hidden.nextSetBit(to);
    }
    hidden = newHidden;
  }

  int countChanges( BitSet newHidden ) {
    BitSet difference = (BitSet) newHidden.clone();
    difference.xor(hidden);
    return difference.cardinality();
  }

  /**
   * @return Changes of the visible text that have to be done in this order.
   */
  List<ViewChange> hide( BitSet newHidden ) {
    BitSet difference = (BitSet) newHidden.clone();
    difference.xor(hidden);
    List<ViewChange> changes = new ArrayList<>();
    for (int end = difference.length(); end > 0;) {
      boolean hide = newHidden.get(end - 1);
      int start = end - 1;
      while (start > 0 && difference.get(start - 1) && newHidden.get(start - 1) == hide) {
        start--;
      }
      int offset = toView(start);
      changes.add(hide ? new ViewChange(offset, end - start, "") : new ViewChange(offset, 0, text.substring(start, end)));
      end = difference.previousSetBit(start - 1) + 1;
    }
    hidden = (BitSet) newHidden.clone();
    return changes;
  }

  String visibleText( ) {
    StringBuilder visible = new StringBuilder(text.length());
    for (int start = hidden.nextClearBit(0); start < text.length();) {
      int end = hidden.nextSetBit(start);
      visible.append(text, start, end < 0 ? text.length() : end);
      start = end < 0 ? text.length() : hidden.nextClearBit(end);
    }
    return visible.toString();
  }

  @Override
  public String toString( ) {
    return text.toString();
  }
}
