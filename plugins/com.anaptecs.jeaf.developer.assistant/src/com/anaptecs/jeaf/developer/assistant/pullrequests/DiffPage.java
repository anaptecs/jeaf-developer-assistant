package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.Colors;
import com.anaptecs.jeaf.developer.assistant.pullrequests.UnifiedDiff.Row;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * HTML page with the changes of a file. Comments are added by the script of the page, see {@link #createState}.
 */
final class DiffPage {
  /**
   * Start of the addresses that are used by the script to call Eclipse.
   */
  static final String SCRIPT_SCHEME = "jda:";

  /**
   * Shorter gaps between changes are not hidden.
   */
  private static final int MIN_HIDDEN_LINES = 4;

  private DiffPage( ) {
  }

  /**
   * @param token Secret of the page. Links in comments don't know it, so they can't call Eclipse.
   * @param everyLine <code>true</code> if the server accepts comments on all lines and not only close to changes.
   */
  static String create( ChangedFile file, UnifiedDiff diff, String token, boolean everyLine, Colors colors ) {
    StringBuilder html = new StringBuilder();
    html.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta http-equiv=\"Content-Security-Policy\" content=\"")
        .append(PullRequestPage.CONTENT_SECURITY_POLICY).append("; script-src 'nonce-").append(token)
        .append("'\"><style>").append(PullRequestPage.style(colors)).append(resource("diff.css"))
        .append("</style></head><body><header><a href=\"#\" data-act=\"open\" title=\"Open the file in an editor\">")
        .append(PullRequestPage.escape(file.path())).append("</a>");
    if (!file.kind().isEmpty()) {
      html.append(" <span class=\"badge\">").append(file.kind()).append("</span>");
    }
    if (!file.previousPath().equals(file.path())) {
      html.append(" <span class=\"muted\">from ").append(PullRequestPage.escape(file.previousPath())).append("</span>");
    }
    html.append("</header><div id=\"notice\" class=\"problem\"></div><div id=\"top\"></div>");
    if (diff.message() != null) {
      html.append("<div class=\"notice muted\">").append(diff.message()).append("</div>");
    }
    html.append("<table id=\"lines\">");
    addRows(html, diff.rows(), everyLine);
    return html.append("</table><script nonce=\"").append(token).append("\">const SCHEME = '").append(SCRIPT_SCHEME)
        .append("', TOKEN = '").append(token).append("';\n").append(resource("diff.js"))
        .append("</script></body></html>").toString();
  }

  private static void addRows( StringBuilder html, List<Row> rows, boolean everyLine ) {
    int start = 0;
    while (start < rows.size()) {
      boolean visible = rows.get(start).nearChange();
      int end = start;
      while (end < rows.size() && rows.get(end).nearChange() == visible) {
        end++;
      }
      boolean hidden = !visible && end - start >= MIN_HIDDEN_LINES;
      if (hidden) {
        html.append("<tbody><tr class=\"expand\"><td colspan=\"4\">⋯ ").append(end - start)
            .append(" unchanged lines</td></tr></tbody>");
      }
      html.append(hidden ? "<tbody hidden>" : "<tbody>");
      rows.subList(start, end).forEach(row -> addRow(html, row, everyLine || row.nearChange()));
      html.append("</tbody>");
      start = end;
    }
  }

  private static void addRow( StringBuilder html, Row row, boolean commentable ) {
    html.append("<tr class=\"line ").append(switch (row.type()) {
      case ADDED -> "added";
      case REMOVED -> "removed";
      case UNCHANGED -> "unchanged";
    }).append('"');
    if (row.oldLine() > 0) {
      html.append(" data-old=\"").append(row.oldLine()).append('"');
    }
    if (row.newLine() > 0) {
      html.append(" data-new=\"").append(row.newLine()).append('"');
    }
    html.append("><td class=\"number\">").append(row.oldLine() > 0 ? row.oldLine() : "").append("</td>")
        .append(row.newLine() > 0 ? "<td class=\"number\" data-act=\"open\" title=\"Open the line in an editor\">"
            + row.newLine() : "<td class=\"number\">")
        .append("</td><td class=\"sign\">").append(switch (row.type()) {
          case ADDED -> "+";
          case REMOVED -> "−";
          case UNCHANGED -> "";
        });
    if (commentable) {
      html.append("<button class=\"add\" title=\"Comment on this line, drag to select several lines\">+</button>");
    }
    html.append("</td><td class=\"code\">").append(PullRequestPage.escape(row.text()));
    if (row.newlineMissing()) {
      html.append("<span class=\"eof\"> (no line break at the end)</span>");
    }
    html.append("</td></tr>");
  }

  /**
   * Creates the input for the function update of the script.
   *
   * @param commentNow <code>false</code> if new comments have to be part of the unfinished review.
   */
  static JsonObject createState( ChangedFile file, UnifiedDiff diff, List<CommentThread> threads, boolean canComment,
      boolean commentNow, String notice ) {
    JsonArray lineThreads = new JsonArray();
    StringBuilder top = new StringBuilder();
    JsonObject sources = new JsonObject();
    for (CommentThread thread : threads) {
      if (!belongsTo(thread, file)) {
        continue;
      }
      thread.comments().stream().filter(Comment::own)
          .forEach(comment -> sources.addProperty(comment.id(), comment.source()));
      Anchor anchor = thread.anchor();
      if (!anchor.outdated() && hasLine(diff, anchor)) {
        JsonObject lineThread = new JsonObject();
        lineThread.addProperty("side", anchor.side().name());
        lineThread.addProperty("line", anchor.line());
        lineThread.addProperty("html", createThread(thread));
        lineThreads.add(lineThread);
      }
      else {
        top.append(createThread(thread));
      }
    }
    JsonObject state = new JsonObject();
    state.addProperty("canComment", canComment);
    state.addProperty("commentNow", commentNow);
    state.addProperty("notice", notice);
    state.addProperty("top", top.toString());
    state.add("threads", lineThreads);
    state.add("sources", sources);
    return state;
  }

  static boolean belongsTo( CommentThread thread, ChangedFile file ) {
    return thread.anchor() != null
        && (thread.anchor().path().equals(file.path()) || thread.anchor().path().equals(file.previousPath()));
  }

  private static boolean hasLine( UnifiedDiff diff, Anchor anchor ) {
    return anchor.line() > 0 && diff.rows().stream()
        .anyMatch(row -> (anchor.side() == Side.OLD ? row.oldLine() : row.newLine()) == anchor.line());
  }

  private static String createThread( CommentThread thread ) {
    Anchor anchor = thread.anchor();
    int count = thread.comments().size();
    StringBuilder html = new StringBuilder("<div class=\"thread\" data-thread=\"")
        .append(PullRequestPage.escape(thread.id())).append("\">");
    String position = anchor.line() == 0 ? "" : anchor.outdated() ? "Line " + anchor.lines() + " (outdated)"
        : anchor.isRange() ? "Lines " + anchor.lines() : "";
    if (thread.resolved()) {
      html.append("<details><summary><span class=\"badge\">Resolved</span> ").append(position).append(" <span class=\"muted\">")
          .append(PullRequestPage.escape(thread.comments().get(0).author())).append(", ").append(count)
          .append(count == 1 ? " comment" : " comments").append("</span></summary>");
    }
    else if (!position.isEmpty()) {
      html.append("<div class=\"muted\">").append(position).append("</div>");
    }
    for (int i = 0; i < count; i++) {
      addComment(html, thread.comments().get(i), i > 0);
    }
    html.append("<div class=\"actions\"><a data-act=\"reply\">Reply</a>");
    // Collected comments are not visible to others, so there is nothing to resolve
    if (!thread.comments().get(0).draft()) {
      html.append(thread.resolved() ? "<a data-act=\"reopen\">Reopen</a>" : "<a data-act=\"resolve\">Resolve</a>");
    }
    return html.append("</div>").append(thread.resolved() ? "</details>" : "").append("</div>").toString();
  }

  private static void addComment( StringBuilder html, Comment comment, boolean reply ) {
    html.append("<div class=\"comment").append(reply ? " reply" : "").append("\" data-comment=\"")
        .append(PullRequestPage.escape(comment.id())).append("\"><b>").append(PullRequestPage.escape(comment.author()))
        .append("</b> <span class=\"muted\">").append(PullRequestPage.date(comment.created())).append("</span>");
    if (comment.draft()) {
      html.append(" <span class=\"badge draft\" title=\"Not visible to others until you finish your review\">Not sent yet</span>");
    }
    if (comment.own()) {
      html.append(" <span class=\"actions\"><a data-act=\"edit\">Edit</a><a data-act=\"delete\">Delete</a></span>");
    }
    html.append("<div class=\"text\">").append(PullRequestPage.withoutTargets(comment.text())).append("</div></div>");
  }

  private static String resource( String name ) {
    try (InputStream resource = DiffPage.class.getResourceAsStream(name)) {
      return new String(resource.readAllBytes(), StandardCharsets.UTF_8);
    }
    catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
