package com.anaptecs.jeaf.live.markdown;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Changes of the Markdown text that can be undone.
 */
final class EditHistory {
  /**
   * @param caret Position of the cursor before the change.
   */
  record Edit( int offset, String removed, String inserted, int caret ) {
    int removedEnd( ) {
      return offset + removed.length();
    }

    int insertedEnd( ) {
      return offset + inserted.length();
    }
  }

  private final Deque<Edit> undo = new ArrayDeque<>();

  private final Deque<Edit> redo = new ArrayDeque<>();

  void clear( ) {
    undo.clear();
    redo.clear();
  }

  /**
   * The letters of a word are undone together.
   */
  void add( Edit edit ) {
    redo.clear();
    Edit last = undo.peek();
    if (last != null && edit.removed.isEmpty() && last.removed.isEmpty() && !edit.inserted.isBlank()
        && edit.offset == last.insertedEnd()) {
      undo.pop();
      undo.push(new Edit(last.offset, "", last.inserted + edit.inserted, last.caret));
    }
    else {
      undo.push(edit);
    }
  }

  boolean canUndo( ) {
    return !undo.isEmpty();
  }

  boolean canRedo( ) {
    return !redo.isEmpty();
  }

  /**
   * @return Change that has to be reverted or <code>null</code>.
   */
  Edit undo( ) {
    return move(undo, redo);
  }

  /**
   * @return Change that has to be done again or <code>null</code>.
   */
  Edit redo( ) {
    return move(redo, undo);
  }

  private static Edit move( Deque<Edit> from, Deque<Edit> to ) {
    Edit edit = from.poll();
    if (edit != null) {
      to.push(edit);
    }
    return edit;
  }
}
