package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.text.Collator;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;

/**
 * HTML page with the details of a pull request.
 */
final class PullRequestPage {
  /**
   * @param background CSS color like #ffffff
   */
  record Colors(String background, String foreground, String link) {
  }

  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault());

  /**
   * Descriptions and comments are written by others: no scripts, frames and forms.
   */
  static final String CONTENT_SECURITY_POLICY =
      "default-src 'none'; img-src https: data:; style-src 'unsafe-inline'; form-action 'none'";

  // Borders and backgrounds are transparent, so that they fit to light and dark themes
  private static final String STYLE = """
      body { background: %s; color: %s; font: 13px/1.5 system-ui, -apple-system, "Segoe UI", sans-serif;
        margin: 16px 20px; overflow-wrap: break-word; }
      a { color: %s; text-decoration: none; }
      a:hover { text-decoration: underline; }
      h2 { font-size: 15px; margin: 24px 0 8px; padding-bottom: 4px; border-bottom: 1px solid rgba(128,128,128,.35); }
      code, pre { font: 12px/1.45 ui-monospace, Menlo, Consolas, monospace; background: rgba(128,128,128,.15);
        border-radius: 4px; }
      code { padding: 1px 4px; }
      pre { padding: 8px 10px; overflow-x: auto; }
      pre code { padding: 0; background: none; }
      blockquote { margin: 0 0 8px; padding-left: 12px; border-left: 3px solid rgba(128,128,128,.4); }
      img { max-width: 100%%; }
      table { border-collapse: collapse; }
      td, th { text-align: left; vertical-align: top; }
      .text td, .text th { border: 1px solid rgba(128,128,128,.35); padding: 4px 8px; }
      .list td { padding: 2px 16px 2px 0; }
      .muted { opacity: .7; }
      .badge { border: 1px solid rgba(128,128,128,.6); border-radius: 10px; padding: 0 8px; font-size: 12px;
        font-weight: normal; }
      .good, .bad, .open { display: inline-block; width: 16px; font-weight: bold; }
      .good { color: #2da44e; }
      .bad { color: #e5534b; }
      .open { color: #bf8700; }
      .problem { color: #e5534b; }
      .thread { border: 1px solid rgba(128,128,128,.35); border-radius: 6px; padding: 8px 12px; margin: 0 0 10px; }
      .reply { margin-left: 20px; padding-top: 6px; border-top: 1px solid rgba(128,128,128,.2); }
      .text h1, .text h2 { border: none; font-size: 15px; margin: 16px 0 8px; }
      .status ul { margin: 4px 0; padding-left: 32px; }
      .text > :first-child { margin-top: 4px; }
      .text > :last-child { margin-bottom: 4px; }
      """;

  private static final Pattern LINK_TARGET = Pattern.compile("(<a\\b[^>]*?)\\starget=\"[^\"]*\"");

  private final StringBuilder html = new StringBuilder();

  private PullRequestPage( ) {
  }

  /**
   * @param newCommits <code>true</code> if there are new commits since the pull request was opened.
   * @param statusWidth Width of the column with the status in pixels or 0 for the default.
   * @param token See {@link PageScript}.
   */
  static String create( PullRequest pullRequest, PullRequestDetails details, boolean newCommits, int statusWidth,
      String token, Colors colors ) {
    PullRequestPage page = new PullRequestPage();
    page.html.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
        .append("<meta http-equiv=\"Content-Security-Policy\" content=\"").append(PageScript.securityPolicy(token))
        .append("\"><base href=\"").append(escape(pullRequest.webURL())).append("\"><style>")
        .append(style(colors)).append(PageScript.resource("overview.css")).append("</style></head><body>");
    page.addHeader(pullRequest, details);
    if (newCommits) {
      page.html.append("<div class=\"problem\">").append(PullRequestServer.NEW_COMMITS).append("</div>");
    }
    page.html.append("<div class=\"columns\"")
        .append(statusWidth > 0 ? " style=\"--status-width: " + statusWidth + "px\"" : "").append("><div class=\"main\" tabindex=\"-1\">");
    page.addDescription(details.description());
    page.addThreads(details.threads());
    page.addCommits(details.commits());
    page.html.append("</div><div id=\"divider\"></div><div class=\"status\" tabindex=\"-1\">");
    page.addStatus(details);
    return page.html.append("</div></div>").append(PageScript.create(token, "overview.js")).append("</body></html>")
        .toString();
  }

  private void addHeader( PullRequest pullRequest, PullRequestDetails details ) {
    html.append("<div><a href=\"").append(escape(pullRequest.webURL())).append("\">#").append(pullRequest.number())
        .append("</a> ").append(pullRequest.draft() ? "<span class=\"badge\">Draft</span> " : "")
        .append(escape(pullRequest.repository().fullName())).append(": <code>")
        .append(escape(pullRequest.sourceBranch())).append("</code> → <code>")
        .append(escape(pullRequest.targetBranch())).append("</code></div><div class=\"muted\">Created by ")
        .append(escape(pullRequest.author())).append(" on ").append(date(details.created())).append(", updated on ")
        .append(date(pullRequest.updated())).append("</div>");
    details.problems()
        .forEach(problem -> html.append("<div class=\"problem\">").append(escape(problem)).append("</div>"));
  }

  private void addStatus( PullRequestDetails details ) {
    addTitle("Builds", details.checks().size());
    html.append("<div class=\"wrapped\"><table class=\"list\">");
    for (Check check : details.checks()) {
      addRow(symbol(check.state() == CheckState.SUCCESSFUL, check.state() == CheckState.FAILED)
          + link(check.url(), check.name()), check.state().label);
    }
    html.append("</table></div>");

    addTitle("Merge", -1);
    MergeState state = details.mergeability().state();
    html.append("<div class=\"merge\">").append(symbol(state == MergeState.MERGEABLE || state == MergeState.MERGED,
        state != MergeState.UNKNOWN))
        .append(state.label).append("</div>");
    if (!details.mergeability().reasons().isEmpty()) {
      html.append("<ul class=\"wrapped\">");
      details.mergeability().reasons().forEach(reason -> html.append("<li>").append(escape(reason)).append("</li>"));
      html.append("</ul>");
    }

    addTitle("Reviewers", details.reviewers().size());
    html.append("<table class=\"list\">");
    List<Reviewer> reviewers = details.reviewers().stream()
        .sorted(Comparator.comparing(Reviewer::status).thenComparing(Reviewer::name, Collator.getInstance())).toList();
    for (Reviewer reviewer : reviewers) {
      ReviewStatus status = reviewer.status();
      addRow(symbol(status == ReviewStatus.APPROVED, status == ReviewStatus.CHANGES_REQUESTED)
          + escape(reviewer.name()), status.label);
    }
    html.append("</table>");
  }

  private void addDescription( String description ) {
    addTitle("Description", -1);
    if (description.isBlank()) {
      html.append("<div class=\"muted\">No description</div>");
    }
    else {
      addText(description);
    }
  }

  private void addThreads( List<CommentThread> threads ) {
    addTitle("Comments", threads.stream().mapToInt(thread -> thread.comments().size()).sum());
    for (CommentThread thread : threads) {
      html.append("<div class=\"thread\">");
      if (thread.anchor() != null || thread.resolved()) {
        html.append("<div>").append(thread.anchor() != null ? location(thread) : "")
            .append(thread.resolved() ? "<span class=\"badge\">Resolved</span>" : "").append("</div>");
      }
      for (int i = 0; i < thread.comments().size(); i++) {
        Comment comment = thread.comments().get(i);
        html.append(i == 0 ? "<div>" : "<div class=\"reply\">").append("<b>").append(escape(comment.author()))
            .append("</b> <span class=\"muted\">").append(date(comment.created())).append("</span>");
        addText(comment.text());
        html.append("</div>");
      }
      html.append("</div>");
    }
  }

  /**
   * @return Link to the comment on tab Changes.
   */
  private static String location( CommentThread thread ) {
    Anchor anchor = thread.anchor();
    return "<a href=\"#\" data-thread=\"" + escape(thread.id()) + "\" title=\"" + escape(anchor.path()) + "\">"
        + escape(anchor.fileName()) + (anchor.line() > 0 ? ":" + anchor.lines() : "") + "</a> <span class=\"muted\">"
        + escape(anchor.folder()) + (anchor.outdated() ? " (outdated)" : "") + "</span> ";
  }

  private void addCommits( List<Commit> commits ) {
    addTitle("Commits", commits.size());
    html.append("<table class=\"list\">");
    for (Commit commit : commits) {
      addRow("<code>" + link(commit.url(), commit.id()) + "</code>", escape(commit.message()), escape(commit.author()),
          "<span class=\"muted\">" + date(commit.created()) + "</span>");
    }
    html.append("</table>");
  }

  /**
   * @param count Number of entries or -1 if the section is not a list.
   */
  private void addTitle( String title, int count ) {
    html.append("<h2>").append(title).append(count >= 0 ? " <span class=\"muted\">" + count + "</span>" : "")
        .append("</h2>");
  }

  private void addText( String text ) {
    html.append("<div class=\"text\">").append(withoutTargets(text)).append("</div>");
  }

  private void addRow( String... cells ) {
    html.append("<tr>");
    for (String cell : cells) {
      html.append("<td>").append(cell).append("</td>");
    }
    html.append("</tr>");
  }

  private static String symbol( boolean good, boolean bad ) {
    return good ? "<span class=\"good\">✓</span>"
        : bad ? "<span class=\"bad\">✗</span>" : "<span class=\"open\">●</span>";
  }

  private static String link( String url, String text ) {
    return WebLinks.isSupported(url) ? "<a href=\"" + escape(url) + "\">" + escape(text) + "</a>" : escape(text);
  }

  static String style( Colors colors ) {
    return STYLE.formatted(colors.background(), colors.foreground(), colors.link());
  }

  /**
   * All links are opened in the browser of the user and not in a new window.
   */
  static String withoutTargets( String text ) {
    return LINK_TARGET.matcher(text).replaceAll("$1");
  }

  static String date( Instant date ) {
    return escape(DATE.format(date));
  }

  static String escape( String text ) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .replace("'", "&#39;");
  }
}
