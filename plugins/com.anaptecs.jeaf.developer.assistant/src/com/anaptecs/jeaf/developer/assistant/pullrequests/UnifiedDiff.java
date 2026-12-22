package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jgit.diff.DiffAlgorithm;
import org.eclipse.jgit.diff.DiffAlgorithm.SupportedAlgorithm;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.EditList;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;

/**
 * Old and new version of a file in one column.
 *
 * @param message Shown instead of the lines or <code>null</code>.
 */
record UnifiedDiff(List<Row> rows, String message) {
  /**
   * Number of unchanged lines around a change, same as on the servers.
   */
  static final int CONTEXT_LINES = 3;

  /**
   * The browser gets slow with more lines.
   */
  private static final int MAX_LINES = 50000;

  static final UnifiedDiff BINARY = new UnifiedDiff(List.of(), "Binary file");

  enum Type {
    UNCHANGED, REMOVED, ADDED
  }

  /**
   * @param oldLine Line number starting with 1 or 0 if the line doesn't exist in the old version.
   * @param newLine Line number starting with 1 or 0 if the line doesn't exist in the new version.
   * @param nearChange <code>true</code> if the line is changed or close to a change.
   * @param newlineMissing <code>true</code> for a last line without line break.
   */
  record Row(Type type, int oldLine, int newLine, String text, boolean nearChange, boolean newlineMissing) {
  }

  static UnifiedDiff create( String oldContent, String newContent ) {
    RawText oldText = new RawText(oldContent.getBytes(StandardCharsets.UTF_8));
    RawText newText = new RawText(newContent.getBytes(StandardCharsets.UTF_8));
    if (oldText.size() + newText.size() > MAX_LINES) {
      return new UnifiedDiff(List.of(), "The file is too large to be shown here.");
    }
    // Same algorithm as Git
    EditList edits =
        DiffAlgorithm.getAlgorithm(SupportedAlgorithm.MYERS).diff(RawTextComparator.DEFAULT, oldText, newText);
    if (edits.isEmpty()) {
      return new UnifiedDiff(List.of(), "The content is unchanged.");
    }
    List<Row> rows = new ArrayList<>();
    int oldLine = 0;
    int previousEnd = -CONTEXT_LINES;
    for (Edit edit : edits) {
      addUnchanged(rows, oldText, newText, oldLine, edit.getBeginA(), previousEnd, edit.getBeginA(), edit.getBeginB());
      for (int i = edit.getBeginA(); i < edit.getEndA(); i++) {
        rows.add(new Row(Type.REMOVED, i + 1, 0, text(oldText, i), true, isNewlineMissing(oldText, i)));
      }
      for (int i = edit.getBeginB(); i < edit.getEndB(); i++) {
        rows.add(new Row(Type.ADDED, 0, i + 1, text(newText, i), true, isNewlineMissing(newText, i)));
      }
      oldLine = edit.getEndA();
      previousEnd = oldLine;
    }
    addUnchanged(rows, oldText, newText, oldLine, oldText.size(), previousEnd, oldText.size() + CONTEXT_LINES,
        newText.size());
    return new UnifiedDiff(rows, null);
  }

  /**
   * @param previousChange End of the change before the lines.
   * @param nextChange Start of the change after the lines.
   * @param newEnd Line of the new version that belongs to the end.
   */
  private static void addUnchanged( List<Row> rows, RawText oldText, RawText newText, int start, int end,
      int previousChange, int nextChange, int newEnd ) {
    for (int i = start; i < end; i++) {
      boolean nearChange = i < previousChange + CONTEXT_LINES || i >= nextChange - CONTEXT_LINES;
      rows.add(new Row(Type.UNCHANGED, i + 1, newEnd - end + i + 1, text(oldText, i), nearChange,
          isNewlineMissing(oldText, i)));
    }
  }

  private static String text( RawText text, int line ) {
    String value = text.getString(line);
    return value.endsWith("\r") ? value.substring(0, value.length() - 1) : value;
  }

  private static boolean isNewlineMissing( RawText text, int line ) {
    return line == text.size() - 1 && text.isMissingNewlineAtEnd();
  }
}
