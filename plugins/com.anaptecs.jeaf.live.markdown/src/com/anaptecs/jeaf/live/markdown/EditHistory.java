package com.anaptecs.jeaf.live.markdown;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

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

  /**
   * Replaces a placeholder in all changes, as if the new text had been there from the beginning.
   *
   * @param offset Position of the placeholder in the Markdown, -1 if it doesn't contain it at the moment.
   */
  void substitute( int offset, String placeholder, String text ) {
    substitute(undo, false, offset, placeholder, text);
    substitute(redo, true, offset, placeholder, text);
  }

  /**
   * Follows the placeholder from the current Markdown to the oldest or newest one.
   */
  private static void substitute( Deque<Edit> edits, boolean redo, int offset, String placeholder, String text ) {
    List<Edit> result = new ArrayList<>();
    int difference = text.length() - placeholder.length();
    int position = offset;
    for (Edit edit : edits) {
      String current = redo ? edit.removed : edit.inserted;
      String next = redo ? edit.inserted : edit.removed;
      int start = edit.offset;
      int nextPosition = position;
      if (position >= 0 && position + placeholder.length() <= start) {
        start += difference;
      }
      else if (position >= start + current.length()) {
        nextPosition += next.length() - current.length();
      }
      else if (position >= start && position + placeholder.length() <= start + current.length()) {
        current = current.replace(placeholder, text);
        nextPosition = -1;
      }
      else if (position >= 0) {
        // The placeholder itself was changed
        break;
      }
      if (nextPosition < 0 && next.contains(placeholder)) {
        nextPosition = start + next.indexOf(placeholder);
        next = next.replace(placeholder, text);
      }
      int caret = edit.caret;
      int before = redo ? position : nextPosition;
      if (before >= 0 && caret > before) {
        caret = Math.max(before, caret + difference);
      }
      if (!current.equals(next)) {
        result.add(redo ? new Edit(start, current, next, caret) : new Edit(start, next, current, caret));
      }
      position = nextPosition;
    }
    edits.clear();
    edits.addAll(result);
  }

  private static Edit move( Deque<Edit> from, Deque<Edit> to ) {
    Edit edit = from.poll();
    if (edit != null) {
      to.push(edit);
    }
    return edit;
  }
}
