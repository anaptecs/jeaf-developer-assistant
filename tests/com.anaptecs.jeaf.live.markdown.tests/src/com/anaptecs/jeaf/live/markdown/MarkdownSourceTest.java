package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.BitSet;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.live.markdown.EditHistory.Edit;
import com.anaptecs.jeaf.live.markdown.MarkdownSource.ViewChange;

class MarkdownSourceTest {
  private static MarkdownSource create( String text, int... hiddenRanges ) {
    MarkdownSource source = new MarkdownSource();
    source.setText(text);
    BitSet hidden = new BitSet();
    for (int i = 0; i < hiddenRanges.length; i += 2) {
      hidden.set(hiddenRanges[i], hiddenRanges[i + 1]);
    }
    source.hide(hidden);
    return source;
  }

  @Test
  void convertsOffsets( ) {
    MarkdownSource source = create("a **b** c", 2, 4, 5, 7);
    assertEquals("a b c", source.visibleText());
    assertEquals(2, source.toView(2));
    assertEquals(2, source.toView(4));
    assertEquals(3, source.toView(7));
    assertEquals(2, source.toSource(2, false));
    assertEquals(4, source.toSource(2, true));
    assertEquals(9, source.toSource(5, true));
  }

  @Test
  void keepsCursorInLineWithHiddenEnd( ) {
    MarkdownSource source = create("Title\n===\nText", 5, 9);
    assertEquals(5, source.caretToSource(5));
    assertEquals(10, source.caretToSource(6));
  }

  @Test
  void keepsHiddenCharactersAroundChanges( ) {
    MarkdownSource source = create("**a** **b**", 0, 2, 3, 5, 6, 8, 9, 11);
    source.replace(2, 3, "xyz");
    assertEquals("**xyz** **b**", source.toString());
    assertEquals("xyz b", source.visibleText());
  }

  @Test
  void describesChangesOfTheView( ) {
    Random random = new Random(1);
    MarkdownSource source = create("0123456789abcdef");
    for (int i = 0; i < 200; i++) {
      StringBuilder view = new StringBuilder(source.visibleText());
      BitSet hidden = BitSet.valueOf(new long[] { random.nextInt(1 << 16) & random.nextInt(1 << 16) });
      for (ViewChange change : source.hide(hidden)) {
        view.replace(change.offset(), change.offset() + change.removed(), change.inserted());
      }
      assertEquals(source.visibleText(), view.toString());
    }
  }

  @Test
  void combinesLettersInHistory( ) {
    EditHistory history = new EditHistory();
    history.add(new Edit(0, "", "a", 0));
    history.add(new Edit(1, "", "b", 1));
    history.add(new Edit(2, "", " ", 2));
    history.add(new Edit(0, "ab ", "", 3));
    assertEquals(new Edit(0, "ab ", "", 3), history.undo());
    assertEquals(new Edit(2, "", " ", 2), history.undo());
    assertEquals(new Edit(0, "", "ab", 0), history.undo());
    assertNull(history.undo());
    assertEquals(new Edit(0, "", "ab", 0), history.redo());
    history.add(new Edit(2, "", "c", 2));
    assertNull(history.redo());
  }
}
