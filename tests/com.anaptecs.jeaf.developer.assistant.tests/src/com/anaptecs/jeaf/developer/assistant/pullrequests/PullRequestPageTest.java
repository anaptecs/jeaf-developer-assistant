package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.EarlierBuilds;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.Theme;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Builds;

class PullRequestPageTest {
  /**
   * Must never be part of the page.
   */
  private static final String TAG = "<x \"'&>";

  @Test
  void valuesAreEscaped( ) {
    String html = create(new PullRequestDetails("<p>Text</p>", "abc", "",
        List.of(new Reviewer(TAG, ReviewStatus.APPROVED)), null, new Mergeability(MergeState.BLOCKED, List.of(TAG)), null,
        List.of(new Check(TAG, CheckState.FAILED, "https://ci.example.org/?a=1&b=\"" + TAG, TAG, Instant.EPOCH, false),
            new Check("script", CheckState.FAILED, "javascript:alert(1)", "script", null, false)), Map.of(),
        List.of(new CommentThread(TAG, new Anchor(TAG, Side.NEW, 1, Side.NEW, 1, false), true,
            List.of(new Comment(TAG, TAG, true, false, Instant.EPOCH, "<p>Comment</p>", TAG)))),
        List.of(new Commit(TAG, TAG, TAG, Instant.EPOCH, "")), List.of(), false, List.of(TAG)));
    assertFalse(html.contains("<x"), html);
    assertFalse(html.contains("javascript:"), html);
    assertTrue(html.contains("<a href=\"https://ci.example.org/?a=1&amp;b=&quot;&lt;x &quot;&#39;&amp;&gt;\">"), html);
    // Texts are already HTML
    assertTrue(html.contains("<p>Text</p>"));
    assertTrue(html.contains("<p>Comment</p>"));
    assertTrue(html.indexOf("<h2>Builds") < html.indexOf("<h2>Merge"));
    // Only the own script is executed
    assertTrue(html.contains("default-src 'none'"));
    assertTrue(html.contains("; script-src 'nonce-secret'"));
    assertTrue(html.contains("body { background: #ffffff; color: #000000;"));
  }

  @Test
  void linksAreNotOpenedInNewWindows( ) {
    String html = create(new PullRequestDetails(
        "<a target=\"_blank\" rel=\"x\" href=\"https://a.org\">A</a> <code>target=\"_blank\"</code>", "abc", "", List.of(), null,
        new Mergeability(MergeState.MERGEABLE, List.of()), null, List.of(), Map.of(), List.of(), List.of(), List.of(), false, List.of()));
    assertTrue(html.contains("<a rel=\"x\" href=\"https://a.org\">A</a> <code>target=\"_blank\"</code>"), html);
  }

  @Test
  void locationsOfComments( ) {
    Comment comment = new Comment("c", "jane", false, false, Instant.EPOCH, "<p>Text</p>", "Text");
    String html = create(new PullRequestDetails("", "abc", "", List.of(), null,
        new Mergeability(MergeState.MERGEABLE, List.of()), null, List.of(), Map.of(),
        List.of(new CommentThread("T1", new Anchor("src/a/A.java", Side.NEW, 3, Side.NEW, 5, true), false, List.of(comment)),
            new CommentThread("T2", new Anchor("pom.xml", Side.NEW, 0, Side.NEW, 0, false), false, List.of(comment)),
            new CommentThread("", null, false, List.of(comment))),
        List.of(), List.of(), false, List.of()));
    assertTrue(html.contains("<a href=\"#\" data-thread=\"T1\" title=\"src/a/A.java\">A.java:3-5</a>"
        + " <span class=\"muted\">src/a (outdated)</span>"), html);
    assertTrue(html.contains("title=\"pom.xml\">pom.xml</a>"), html);
    assertEquals(2, html.split("<a href=\"#\"", -1).length - 1);
  }

  @Test
  void reviewersByStatusAndName( ) {
    String html = create(new PullRequestDetails("", "abc", "",
        List.of(new Reviewer("R6", ReviewStatus.PENDING), new Reviewer("r5", ReviewStatus.PENDING),
            new Reviewer("R4", ReviewStatus.COMMENTED), new Reviewer("R3", ReviewStatus.CHANGES_REQUESTED),
            new Reviewer("R2", ReviewStatus.APPROVED), new Reviewer("R1", ReviewStatus.APPROVED)),
        null, new Mergeability(MergeState.MERGEABLE, List.of()), null, List.of(), Map.of(), List.of(), List.of(), List.of(), false,
        List.of()));
    assertEquals(List.of("R1", "R2", "R3", "R4", "r5", "R6"),
        Pattern.compile("</span>(R\\d)</td>", Pattern.CASE_INSENSITIVE).matcher(html).results().map(result -> result.group(1))
            .toList());
  }

  @Test
  void onlyNewestBuildIsVisible( ) {
    assertEquals("Java25 | 3 more Java17 Java21 deploy | 1 earlier build Java25/1", builds(
        check("Java17", "17", CheckState.FAILED, 30), check("deploy", "deploy", CheckState.SKIPPED, 90),
        check("Java25/1", "25", CheckState.FAILED, 10), check("Java25", "25", CheckState.SUCCESSFUL, 40),
        check("Java21", "21", CheckState.SUCCESSFUL, 20)));
    // Newest result is not known yet
    assertEquals("B | 1 earlier build A",
        builds(check("A", "job", CheckState.SUCCESSFUL, 10), new Check("B", CheckState.RUNNING, "", "job", null, false)));
    assertEquals("A", builds(check("A", "job", CheckState.SUCCESSFUL, 10)));
    assertEquals("A | 2 earlier builds Old2 Old1", builds(check("Old1", "1", CheckState.SUCCESSFUL, 1),
        check("A", "job", CheckState.SUCCESSFUL, 10), check("Old2", "job", CheckState.FAILED, 2)));
    // No builds for the last commit
    assertEquals("Old2 | 1 earlier build Old1",
        builds(check("Old1", "1", CheckState.SUCCESSFUL, 1), check("Old2", "job", CheckState.FAILED, 2)));
    assertEquals("No builds", builds());
  }

  @Test
  void buildsLoadedOnDemand( ) {
    Check repeated = check("Java25/1", "25", CheckState.FAILED, 10);
    Map<String, Builds> unloaded = Map.of("a", new Builds(2, CheckState.FAILED), "b", new Builds(1, CheckState.FAILED));
    PullRequestDetails details = new PullRequestDetails("", "abc", "", List.of(), null,
        new Mergeability(MergeState.MERGEABLE, List.of()), null,
        List.of(repeated, check("Java25", "25", CheckState.SUCCESSFUL, 40)), unloaded, List.of(), List.of(), List.of(),
        false, List.of());
    assertEquals("Java25 | 4 earlier builds Loading...", builds(details));

    // Newest first, number of builds may be different in the meantime
    EarlierBuilds loaded = PullRequestPage.createEarlierBuilds(details, new Loaded<>(
        List.of(check("Old1", "1", CheckState.SUCCESSFUL, 1), check("Old2", "1", CheckState.FAILED, 20)), null));
    assertEquals("3 earlier builds", loaded.title());
    assertEquals("Old2 Java25/1 Old1", names(loaded.content()));
    EarlierBuilds error = PullRequestPage.createEarlierBuilds(details, new Loaded<>(null, TAG));
    assertNull(error.title());
    assertFalse(error.content().contains(TAG));
  }

  private static Check check( String name, String job, CheckState state, int finished ) {
    return new Check(name, state, "", job, Instant.ofEpochSecond(finished), name.startsWith("Old"));
  }

  /**
   * @return Names of the builds, collapsed sections are separated by |.
   */
  private static String builds( Check... checks ) {
    return builds(new PullRequestDetails("", "abc", "", List.of(), null,
        new Mergeability(MergeState.MERGEABLE, List.of()), null, List.of(checks), Map.of(), List.of(), List.of(),
        List.of(), false, List.of()));
  }

  private static String builds( PullRequestDetails details ) {
    String html = create(details);
    return names(html.substring(html.indexOf("<h2>Builds</h2>") + "<h2>Builds</h2>".length(), html.indexOf("<h2>Merge")));
  }

  private static String names( String html ) {
    return html.replaceAll("<details[^>]*>", "|").replaceAll("<span class=\"[a-z]+\">.</span>|<td>[A-Z][a-z]+</td>", "")
        .replaceAll("<[^>]*>", " ").replaceAll(" +", " ").strip();
  }

  @Test
  void noMergeWarnings( ) {
    assertEquals(List.of(), new PullRequestDetails("", "abc", "",
        List.of(new Reviewer("anna", ReviewStatus.APPROVED), new Reviewer("ben", ReviewStatus.PENDING)), null,
        new Mergeability(MergeState.MERGEABLE, List.of()), null, List.of(), Map.of(), List.of(), List.of(), List.of(), false, List.of())
            .mergeWarnings());
  }

  private static String create( PullRequestDetails details ) {
    return PullRequestPage.create(new PullRequest(
        new RemoteRepository(ServerType.GITHUB, URI.create("https://github.com"), TAG, TAG), 7, TAG, TAG, TAG, TAG, TAG, TAG,
        Instant.EPOCH, true, false, "https://github.com/a/b/pull/7", false, false,
        Instant.EPOCH, "", PullRequestSummary.EMPTY), details, 0, "secret",
        new Theme("#ffffff", "#000000", "#0000ff", "13px", "12px", "monospace"));
  }
}
