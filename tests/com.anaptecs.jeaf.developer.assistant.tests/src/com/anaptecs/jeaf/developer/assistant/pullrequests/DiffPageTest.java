package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.eclipse.jgit.diff.DiffEntry;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentKind;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.Theme;
import com.google.gson.JsonObject;

class DiffPageTest {
  /**
   * Must never be part of the page.
   */
  private static final String TAG = "<x \"'&>";

  private static final Theme THEME = new Theme("#ffffff", "#000000", "#0000ff", "13px", "12px", "monospace");

  @Test
  void valuesAreEscaped( ) {
    ChangedFile file = file("src/" + TAG + "Old.java", "src/" + TAG + ".java");
    UnifiedDiff diff = UnifiedDiff.create("a\n", TAG + "\n");
    String html = DiffPage.create(diff, "secret", true, THEME);
    assertFalse(html.contains("<x"), html);
    // Only the own script is executed
    assertTrue(html.contains("default-src 'none'"));
    assertTrue(html.contains("; script-src 'nonce-secret'"));
    assertTrue(html.contains("<script nonce=\"secret\">"));

    CommentThread thread = new CommentThread(TAG, new Anchor(file.path(), Side.NEW, 1, Side.NEW, 1, false), false,
        List.of(new Comment(TAG, CommentKind.LINE, TAG, true, false, Instant.EPOCH, new RichText(TAG, "<p>Comment</p>"))));
    JsonObject state = DiffPage.createState(file, diff, List.of(thread), true, true, "");
    String comment = state.getAsJsonArray("threads").get(0).getAsJsonObject().get("html").getAsString();
    assertFalse(comment.contains("<x"), comment);
    assertTrue(comment.contains("<p>Comment</p>"));
    // Text for the editor
    assertEquals(TAG, state.getAsJsonObject("sources").get(TAG).getAsString());
  }

  @Test
  void linksAreNotOpenedInNewWindows( ) {
    assertEquals("<a rel=\"x\" href=\"https://a.org\">A</a> <code>target=\"_blank\"</code>", PullRequestPage.withoutTargets(
        "<a target=\"_blank\" rel=\"x\" href=\"https://a.org\">A</a> <code>target=\"_blank\"</code>"));
  }

  @Test
  void unchangedLines( ) {
    String oldContent = UnifiedDiffTest.lines(20);
    UnifiedDiff diff = UnifiedDiff.create(oldContent, oldContent.replace("line 10\n", ""));
    String html = DiffPage.create(diff, "secret", false, THEME);
    assertEquals(3, html.split("<tbody>", -1).length - 1, html);
    assertEquals(2, html.split("<tbody hidden>", -1).length - 1);
    assertTrue(html.contains("⋯ 6 unchanged lines"));
    assertTrue(html.contains("⋯ 7 unchanged lines"));
    // GitHub only accepts comments close to changes
    assertEquals(7, html.split("<button class=\"add\"", -1).length - 1);
    assertEquals(20, DiffPage.create(diff, "secret", true, THEME)
        .split("<button class=\"add\"", -1).length - 1);

    // Too short to be hidden
    diff = UnifiedDiff.create(oldContent, oldContent.replace("line 7\n", ""));
    assertFalse(DiffPage.create(diff, "secret", false, THEME).contains("⋯ 3"));
  }

  @Test
  void positionOfThreads( ) {
    ChangedFile file = file("Old.java", "New.java");
    UnifiedDiff diff = UnifiedDiff.create("a\nb\n", "a\nB\n");
    JsonObject state = DiffPage.createState(file, diff, List.of(
        thread("old", "Old.java", Side.OLD, 2, 2, false, false),
        thread("range", "New.java", Side.NEW, 1, 2, false, false),
        thread("outdated", "New.java", Side.NEW, 2, 2, true, false),
        thread("missing", "New.java", Side.NEW, 9, 9, false, false),
        thread("file", "New.java", Side.NEW, 0, 0, false, false),
        thread("resolved", "New.java", Side.NEW, 1, 1, false, true),
        thread("other", "Other.java", Side.NEW, 1, 1, false, false),
        new CommentThread("general", null, false, List.of())), true, false, "Notice");
    assertEquals(List.of("OLD:2", "NEW:2", "NEW:1"), state.getAsJsonArray("threads").asList().stream()
        .map(thread -> thread.getAsJsonObject().get("side").getAsString() + ":"
            + thread.getAsJsonObject().get("line").getAsInt()).toList());
    String top = state.get("top").getAsString();
    assertTrue(top.contains("Line 2 (outdated)"), top);
    for (String id : List.of("outdated", "missing", "file")) {
      assertTrue(top.contains("data-thread=\"" + id + "\""), top);
    }
    assertFalse(top.contains("other") || top.contains("general"), top);
    assertTrue(html(state, 1).contains("Lines 1-2"));
    assertTrue(html(state, 1).contains("data-act=\"resolve\""));
    assertTrue(html(state, 2).contains("<details>"));
    assertTrue(html(state, 2).contains("data-act=\"reopen\""));
    // Comments of others can't be changed
    assertFalse(html(state, 1).contains("data-act=\"edit\""));
    assertFalse(state.get("commentNow").getAsBoolean());
  }

  private static String html( JsonObject state, int thread ) {
    return state.getAsJsonArray("threads").get(thread).getAsJsonObject().get("html").getAsString();
  }

  private static CommentThread thread( String id, String path, Side side, int startLine, int line, boolean outdated,
      boolean resolved ) {
    return new CommentThread(id, new Anchor(path, side, startLine, side, line, outdated), resolved,
        List.of(new Comment("c", CommentKind.LINE, "jane", false, false, Instant.EPOCH, new RichText("Text", "<p>Text</p>"))));
  }

  private static ChangedFile file( String previousPath, String path ) {
    return new ChangedFile(null, new DiffEntry() {
      {
        oldPath = previousPath;
        newPath = path;
        changeType = previousPath.equals(path) ? ChangeType.MODIFY : ChangeType.RENAME;
      }
    });
  }
}
