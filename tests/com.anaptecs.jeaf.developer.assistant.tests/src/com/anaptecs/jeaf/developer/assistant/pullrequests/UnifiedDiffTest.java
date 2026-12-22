package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.UnifiedDiff.Row;

class UnifiedDiffTest {
  @Test
  void changedLines( ) {
    assertEquals(List.of("1 1  a", "2 0 -b", "0 2 +B", "0 3 +new", "3 4  c"), rows("a\nb\nc\n", "a\nB\nnew\nc\n"));
    assertEquals(List.of("0 1 +a"), rows("", "a\n"));
    assertEquals(List.of("1 0 -a"), rows("a\n", ""));
  }

  @Test
  void linesFarFromChanges( ) {
    List<Row> rows = UnifiedDiff.create(lines(20), lines(20).replace("line 10\n", "").replace("line 20\n", "last\n")).rows();
    // Three lines around both changes
    assertEquals(List.of(7, 8, 9, 10, 11, 12, 13, 17, 18, 19, 20),
        rows.stream().filter(Row::nearChange).map(Row::oldLine).filter(line -> line > 0).toList());
    // Numbers differ after the deleted line
    assertEquals(List.of(15), rows.stream().filter(row -> row.oldLine() == 16).map(Row::newLine).toList());
    assertEquals(21, rows.size());
  }

  @Test
  void lineBreaks( ) {
    List<Row> rows = UnifiedDiff.create("a\r\nb", "a\r\nb\r\n").rows();
    assertEquals(List.of("a", "b", "b"), rows.stream().map(Row::text).toList());
    assertEquals(List.of(false, true, false), rows.stream().map(Row::newlineMissing).toList());
  }

  @Test
  void noLines( ) {
    assertEquals("The content is unchanged.", UnifiedDiff.create("a\n", "a\n").message());
    UnifiedDiff large = UnifiedDiff.create(lines(30000), lines(30001));
    assertEquals("The file is too large to be shown here.", large.message());
    assertTrue(large.rows().isEmpty());
  }

  private static List<String> rows( String oldContent, String newContent ) {
    return UnifiedDiff.create(oldContent, newContent).rows().stream()
        .map(row -> row.oldLine() + " " + row.newLine() + " " + switch (row.type()) {
          case ADDED -> "+";
          case REMOVED -> "-";
          case UNCHANGED -> " ";
        } + row.text()).toList();
  }

  static String lines( int count ) {
    return IntStream.rangeClosed(1, count).mapToObj(i -> "line " + i + "\n").collect(Collectors.joining());
  }
}
