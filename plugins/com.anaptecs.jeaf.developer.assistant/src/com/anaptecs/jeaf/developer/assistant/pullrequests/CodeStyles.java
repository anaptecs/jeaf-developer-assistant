package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;

import org.eclipse.swt.custom.StyleRange;

import com.anaptecs.jeaf.developer.assistant.pullrequests.UnifiedDiff.Row;
import com.anaptecs.jeaf.developer.assistant.pullrequests.UnifiedDiff.Type;
import com.anaptecs.jeaf.live.markdown.CodeColors;

/**
 * Colors the code of changed files.
 */
final class CodeStyles {
  private CodeStyles( ) {
  }

  /**
   * Both versions are colored separately, because removed lines may e.g. start a comment.
   *
   * @return Styles of each row, empty if the language is unknown.
   */
  static List<List<StyleRange>> create( ChangedFile file, UnifiedDiff diff, boolean dark ) {
    List<Row> rows = diff.rows();
    List<List<StyleRange>> oldStyles = rows.stream().noneMatch(row -> row.type() == Type.REMOVED) ? List.of()
        : CodeColors.getStyles(name(file.previousPath()),
            rows.stream().filter(row -> row.oldLine() > 0).map(Row::text).toList(), dark);
    List<List<StyleRange>> newStyles = CodeColors.getStyles(file.name(),
        rows.stream().filter(row -> row.newLine() > 0).map(Row::text).toList(), dark);
    return oldStyles.isEmpty() && newStyles.isEmpty() ? List.of()
        : rows.stream().map(row -> row.type() == Type.REMOVED ? get(oldStyles, row.oldLine()) : get(newStyles, row.newLine()))
            .toList();
  }

  private static String name( String path ) {
    return path.substring(path.lastIndexOf('/') + 1);
  }

  private static List<StyleRange> get( List<List<StyleRange>> styles, int line ) {
    return line <= styles.size() ? styles.get(line - 1) : List.of();
  }
}
