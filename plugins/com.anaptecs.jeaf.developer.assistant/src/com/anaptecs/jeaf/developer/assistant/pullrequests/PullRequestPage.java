package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.text.Collator;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
   * Colors and fonts of Eclipse.
   *
   * @param background CSS color like #ffffff
   * @param fontSize CSS size like 13px
   * @param codeFamily CSS font families for code
   */
  record Theme(String background, String foreground, String link, String fontSize, String codeSize,
      String codeFamily) {
  }

  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault());

  /**
   * Descriptions and comments are written by others: no scripts, frames and forms.
   */
  static final String CONTENT_SECURITY_POLICY =
      "default-src 'none'; img-src https: data:; style-src 'unsafe-inline'; form-action 'none'";

  // Borders and backgrounds are transparent, so that they fit to light and dark themes. Sizes depend on the font.
  private static final String STYLE = """
      :root { background: %1$s; font-size: %4$s; --code-size: %5$s; --code-family: %6$s; }
      body { background: %1$s; color: %2$s; font: 1rem/1.5 system-ui, -apple-system, "Segoe UI", sans-serif;
        margin: 1.23rem 1.54rem; overflow-wrap: break-word; }
      a { color: %3$s; text-decoration: none; }
      a:hover { text-decoration: underline; }
      h2 { font-size: 1.15rem; margin: 1.85rem 0 .62rem; padding-bottom: .31rem; border-bottom: 1px solid rgba(128,128,128,.35); }
      code, pre { font: .92rem/1.45 var(--code-family); background: rgba(128,128,128,.15);
        border-radius: 4px; }
      code { padding: .08rem .31rem; }
      pre { padding: .62rem .77rem; overflow-x: auto; }
      pre code { padding: 0; background: none; }
      blockquote { margin: 0 0 .62rem; padding-left: .92rem; border-left: 3px solid rgba(128,128,128,.4); }
      img { max-width: 100%%; }
      table { border-collapse: collapse; }
      td, th { text-align: left; vertical-align: top; }
      .text td, .text th { border: 1px solid rgba(128,128,128,.35); padding: .31rem .62rem; }
      .list td { padding: .15rem 1.23rem .15rem 0; }
      .muted { opacity: .7; }
      .badge { border: 1px solid rgba(128,128,128,.6); border-radius: 10px; padding: 0 .62rem; font-size: .92rem;
        font-weight: normal; }
      .good, .bad, .open { display: inline-block; width: 1.23rem; font-weight: bold; }
      .good { color: #2da44e; }
      .bad { color: #e5534b; }
      .open { color: #bf8700; }
      .problem { color: #e5534b; }
      .thread { border: 1px solid rgba(128,128,128,.35); border-radius: 6px; padding: .62rem .92rem; margin: 0 0 .77rem; }
      .reply { margin-left: 1.54rem; padding-top: .46rem; border-top: 1px solid rgba(128,128,128,.2); }
      .text h1, .text h2 { border: none; font-size: 1.15rem; margin: 1.23rem 0 .62rem; }
      .status ul { margin: .31rem 0; padding-left: 2.46rem; }
      .text > :first-child { margin-top: .31rem; }
      .text > :last-child { margin-bottom: .31rem; }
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
      String token, Theme theme ) {
    PullRequestPage page = new PullRequestPage();
    page.html.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
        .append("<meta http-equiv=\"Content-Security-Policy\" content=\"").append(PageScript.securityPolicy(token))
        .append("\"><base href=\"").append(escape(pullRequest.webURL())).append("\"><style>")
        .append(style(theme)).append(PageScript.resource("overview.css")).append("</style></head><body>");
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
    addTitle("Builds", -1);
    addChecks(details.checks());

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

  /**
   * Shows the newest build, the other ones are collapsed.
   */
  private void addChecks( List<Check> checks ) {
    if (checks.isEmpty()) {
      html.append("<div class=\"muted\">No builds</div>");
      return;
    }
    Set<String> jobs = new HashSet<>();
    List<Check> latest = new ArrayList<>();
    List<Check> earlier = new ArrayList<>();
    checks.stream().sorted(Check.NEWEST_FIRST)
        .forEach(check -> (!check.earlier() && jobs.add(check.job()) ? latest : earlier).add(check));
    if (latest.isEmpty()) {
      // There are no builds for the last commit
      latest.add(earlier.remove(0));
    }
    html.append("<div class=\"wrapped builds\">");
    addCheckTable(latest.subList(0, 1));
    addCollapsed((latest.size() - 1) + " more", latest.subList(1, latest.size()));
    addCollapsed(earlier.size() + (earlier.size() == 1 ? " earlier build" : " earlier builds"), earlier);
    html.append("</div>");
  }

  private void addCollapsed( String title, List<Check> checks ) {
    if (!checks.isEmpty()) {
      html.append("<details><summary>").append(title).append("</summary>");
      addCheckTable(checks);
      html.append("</details>");
    }
  }

  private void addCheckTable( List<Check> checks ) {
    html.append("<table class=\"list\">");
    for (Check check : checks) {
      addRow(symbol(check.state() == CheckState.SUCCESSFUL, check.state() == CheckState.FAILED)
          + link(check.url(), check.name()), check.state().label);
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

  static String style( Theme theme ) {
    return STYLE.formatted(theme.background(), theme.foreground(), theme.link(), theme.fontSize(), theme.codeSize(),
        theme.codeFamily());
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
