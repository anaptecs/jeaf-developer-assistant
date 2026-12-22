package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * GraphQL API of GitHub. All repositories are read with one request, further requests are only needed for repositories
 * with more than 100 open pull requests.
 */
final class GitHubServer implements PullRequestServer {
  static final URI API = URI.create("https://api.github.com/graphql");

  private static final String PULL_REQUESTS = "pullRequests(states: OPEN, first: 100, after: %s) {"
      + " pageInfo { hasNextPage endCursor }"
      + " nodes { number title url isDraft updatedAt headRefName baseRefName isCrossRepository viewerDidAuthor author { login } } }";

  /**
   * Also contains the pull requests waiting for a team of the user.
   */
  private static final String REVIEW_REQUESTS = "query($after: String) {"
      + " search(query: \"is:pr is:open review-requested:@me\", type: ISSUE, first: 100, after: $after) {"
      + " pageInfo { hasNextPage endCursor } nodes { ... on PullRequest { url } } } }";

  private static final String DETAILS = """
      query($owner: String!, $name: String!, $number: Int!) {
        repository(owner: $owner, name: $name) {
          pullRequest(number: $number) {
            createdAt bodyHTML mergeable mergeStateStatus
            reviewRequests(first: 100) { nodes { requestedReviewer {
              ... on User { login } ... on Bot { login } ... on Mannequin { login } } } }
            latestOpinionatedReviews(first: 100) { nodes { state author { login } } }
            reviews(last: 100) { totalCount nodes { state bodyHTML createdAt author { login } } }
            comments(last: 100) { totalCount nodes { bodyHTML createdAt author { login } } }
            reviewThreads(last: 100) { totalCount nodes { isResolved isOutdated path line
              comments(first: 100) { totalCount nodes { bodyHTML createdAt author { login } } } } }
            commits(last: 100) { totalCount nodes { commit {
              abbreviatedOid messageHeadline authoredDate url author { name user { login } } } } }
            lastCommit: commits(last: 1) { nodes { commit { statusCheckRollup { contexts(first: 100) { totalCount nodes {
              ... on CheckRun { name conclusion detailsUrl }
              ... on StatusContext { context state targetUrl } } } } } } }
          }
        }
      }
      """;

  private final JsonClient client;

  private final URI api;

  GitHubServer( JsonClient client, URI api ) {
    this.client = client;
    this.api = api;
  }

  @Override
  public List<PullRequest> load( List<RemoteRepository> repositories, ServerLogin login, Consumer<String> problems )
    throws IOException, InterruptedException {
    Set<String> reviewRequests = loadReviewRequests(login);
    List<PullRequest> pullRequests = new ArrayList<>();

    // Repositories with the cursor of their next page
    Map<RemoteRepository, String> pending = new LinkedHashMap<>();
    repositories.forEach(repository -> pending.put(repository, null));
    while (!pending.isEmpty()) {
      List<RemoteRepository> requested = new ArrayList<>(pending.keySet());
      JsonObject response = query(createQuery(pending), new JsonObject(), login);
      JsonObject data = response.getAsJsonObject("data");
      for (int i = 0; i < requested.size(); i++) {
        RemoteRepository repository = requested.get(i);
        pending.remove(repository);
        if (!(data.get(alias(i)) instanceof JsonObject repositoryData)) {
          problems.accept(repository.fullName() + ": " + errorMessage(response, alias(i)));
          continue;
        }
        JsonObject page = repositoryData.getAsJsonObject("pullRequests");
        for (JsonElement node : page.getAsJsonArray("nodes")) {
          pullRequests.add(toPullRequest(repository, node.getAsJsonObject(), reviewRequests));
        }
        String nextPage = nextPage(page);
        if (nextPage != null) {
          pending.put(repository, nextPage);
        }
      }
    }
    return pullRequests;
  }

  @Override
  public PullRequestDetails loadDetails( PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject variables = new JsonObject();
    variables.addProperty("owner", pullRequest.repository().owner());
    variables.addProperty("name", pullRequest.repository().name());
    variables.addProperty("number", pullRequest.number());
    JsonObject response = query(DETAILS, variables, login);
    if (!(response.getAsJsonObject("data").get("repository") instanceof JsonObject repository)
        || !(repository.get("pullRequest") instanceof JsonObject details)) {
      throw new IOException(errorMessage(response, "repository"));
    }

    // Details without access are missing in the answer
    Set<String> problems = new LinkedHashSet<>();
    if (response.get("errors") instanceof JsonArray errors) {
      errors.forEach(error -> problems.add(JsonClient.text(error.getAsJsonObject(), "message")));
    }
    List<Commit> commits = new ArrayList<>();
    for (JsonObject node : nodes(details, "commits", problems)) {
      commits.add(0, toCommit(node.getAsJsonObject("commit")));
    }
    List<Check> checks = new ArrayList<>();
    for (JsonObject node : nodes(details, "lastCommit", problems)) {
      if (node.getAsJsonObject("commit").get("statusCheckRollup") instanceof JsonObject rollup) {
        nodes(rollup, "contexts", problems).forEach(check -> checks.add(toCheck(check)));
      }
    }
    return new PullRequestDetails(Instant.parse(details.get("createdAt").getAsString()),
        JsonClient.text(details, "bodyHTML"), toReviewers(details, pullRequest.author(), problems),
        toMergeability(details), checks, toThreads(details, problems), commits, List.copyOf(problems));
  }

  /**
   * @return Entries of a list. Entries without access are left out.
   */
  private static List<JsonObject> nodes( JsonObject parent, String name, Set<String> problems ) {
    List<JsonObject> nodes = new ArrayList<>();
    if (parent.get(name) instanceof JsonObject list && list.get("nodes") instanceof JsonArray values) {
      for (JsonElement value : values) {
        if (value instanceof JsonObject node) {
          nodes.add(node);
        }
      }
      if (list.has("totalCount") && list.get("totalCount").getAsInt() > values.size()) {
        problems.add("Only " + values.size() + " of " + list.get("totalCount").getAsInt() + " entries are shown ("
            + name + ").");
      }
    }
    return nodes;
  }

  private static List<Reviewer> toReviewers( JsonObject details, String author, Set<String> problems ) {
    Map<String, ReviewStatus> reviewers = new LinkedHashMap<>();
    for (JsonObject review : nodes(details, "latestOpinionatedReviews", problems)) {
      reviewers.put(login(review), switch (JsonClient.text(review, "state")) {
        case "APPROVED" -> ReviewStatus.APPROVED;
        case "CHANGES_REQUESTED" -> ReviewStatus.CHANGES_REQUESTED;
        default -> ReviewStatus.DISMISSED;
      });
    }
    for (JsonObject review : nodes(details, "reviews", problems)) {
      // Replies of the author are reviews as well
      if ("COMMENTED".equals(JsonClient.text(review, "state")) && !login(review).equals(author)) {
        reviewers.putIfAbsent(login(review), ReviewStatus.COMMENTED);
      }
    }
    // Reviews may be requested again
    for (JsonObject request : nodes(details, "reviewRequests", problems)) {
      // Names of teams need additional permissions
      String login = request.get("requestedReviewer") instanceof JsonObject user ? JsonClient.text(user, "login") : "";
      reviewers.put(login.isEmpty() ? "Team" : login, ReviewStatus.PENDING);
    }
    return reviewers.entrySet().stream().map(entry -> new Reviewer(entry.getKey(), entry.getValue())).toList();
  }

  private static Mergeability toMergeability( JsonObject details ) {
    if ("CONFLICTING".equals(JsonClient.text(details, "mergeable"))) {
      return new Mergeability(MergeState.CONFLICTS, List.of());
    }
    return switch (JsonClient.text(details, "mergeStateStatus")) {
      case "CLEAN", "HAS_HOOKS" -> new Mergeability(MergeState.MERGEABLE, List.of());
      case "UNSTABLE" -> new Mergeability(MergeState.MERGEABLE, List.of("Not all checks are successful."));
      case "DIRTY" -> new Mergeability(MergeState.CONFLICTS, List.of());
      case "BLOCKED" -> new Mergeability(MergeState.BLOCKED, List.of("Required reviews or checks are missing."));
      case "BEHIND" -> new Mergeability(MergeState.BLOCKED,
          List.of("The source branch does not contain the latest changes of the target branch."));
      case "DRAFT" -> new Mergeability(MergeState.BLOCKED, List.of("The pull request is a draft."));
      default -> new Mergeability(MergeState.UNKNOWN, List.of("GitHub has not checked this yet."));
    };
  }

  private static Check toCheck( JsonObject check ) {
    if (check.has("context")) {
      return new Check(JsonClient.text(check, "context"), switch (JsonClient.text(check, "state")) {
        case "SUCCESS" -> CheckState.SUCCESSFUL;
        case "FAILURE", "ERROR" -> CheckState.FAILED;
        default -> CheckState.RUNNING;
      }, JsonClient.text(check, "targetUrl"));
    }
    return new Check(JsonClient.text(check, "name"), switch (JsonClient.text(check, "conclusion")) {
      case "SUCCESS" -> CheckState.SUCCESSFUL;
      case "FAILURE", "TIMED_OUT", "STARTUP_FAILURE", "ACTION_REQUIRED" -> CheckState.FAILED;
      case "CANCELLED" -> CheckState.CANCELLED;
      case "NEUTRAL", "SKIPPED" -> CheckState.SKIPPED;
      case "" -> CheckState.RUNNING;
      default -> CheckState.UNKNOWN;
    }, JsonClient.text(check, "detailsUrl"));
  }

  private static List<CommentThread> toThreads( JsonObject details, Set<String> problems ) {
    List<CommentThread> threads = new ArrayList<>();
    nodes(details, "comments", problems)
        .forEach(comment -> threads.add(new CommentThread("", false, List.of(toComment(comment)))));
    for (JsonObject review : nodes(details, "reviews", problems)) {
      if (!JsonClient.text(review, "bodyHTML").isEmpty()) {
        threads.add(new CommentThread("", false, List.of(toComment(review))));
      }
    }
    for (JsonObject thread : nodes(details, "reviewThreads", problems)) {
      String line = JsonClient.text(thread, "line");
      String location = JsonClient.text(thread, "path") + (line.isEmpty() ? "" : ":" + line)
          + (thread.get("isOutdated").getAsBoolean() ? " (outdated)" : "");
      List<Comment> comments = nodes(thread, "comments", problems).stream().map(GitHubServer::toComment).toList();
      if (!comments.isEmpty()) {
        threads.add(new CommentThread(location, thread.get("isResolved").getAsBoolean(), comments));
      }
    }
    threads.sort(Comparator.comparing(thread -> thread.comments().get(0).created()));
    return threads;
  }

  private static Comment toComment( JsonObject comment ) {
    return new Comment(login(comment), Instant.parse(comment.get("createdAt").getAsString()),
        JsonClient.text(comment, "bodyHTML"));
  }

  private static Commit toCommit( JsonObject commit ) {
    String author = "";
    if (commit.get("author") instanceof JsonObject gitAuthor) {
      // Only known if the mail address belongs to an account
      author = gitAuthor.get("user") instanceof JsonObject user ? JsonClient.text(user, "login")
          : JsonClient.text(gitAuthor, "name");
    }
    return new Commit(JsonClient.text(commit, "abbreviatedOid"), JsonClient.text(commit, "messageHeadline"), author,
        Instant.parse(commit.get("authoredDate").getAsString()), JsonClient.text(commit, "url"));
  }

  /**
   * @return Author, GitHub uses the name "ghost" for deleted accounts.
   */
  private static String login( JsonObject object ) {
    return object.get("author") instanceof JsonObject user ? JsonClient.text(user, "login") : "ghost";
  }

  private Set<String> loadReviewRequests( ServerLogin login ) throws IOException, InterruptedException {
    Set<String> urls = new HashSet<>();
    String cursor = null;
    do {
      JsonObject variables = new JsonObject();
      variables.addProperty("after", cursor);
      JsonObject response = query(REVIEW_REQUESTS, variables, login);
      if (!(response.getAsJsonObject("data").get("search") instanceof JsonObject page)) {
        throw new IOException(errorMessage(response, "search"));
      }
      for (JsonElement node : page.getAsJsonArray("nodes")) {
        urls.add(node.getAsJsonObject().get("url").getAsString());
      }
      cursor = nextPage(page);
    }
    while (cursor != null);
    return urls;
  }

  private JsonObject query( String query, JsonObject variables, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject body = new JsonObject();
    body.addProperty("query", query);
    body.add("variables", variables);
    JsonObject response = client.post(api, login.asBearer(), body);
    if (!(response.get("data") instanceof JsonObject)) {
      throw new IOException(errorMessage(response, null));
    }
    return response;
  }

  private static String createQuery( Map<RemoteRepository, String> pending ) {
    StringBuilder query = new StringBuilder("query {");
    int index = 0;
    for (Map.Entry<RemoteRepository, String> entry : pending.entrySet()) {
      query.append(' ').append(alias(index++)).append(": repository(owner: ").append(quote(entry.getKey().owner()))
          .append(", name: ").append(quote(entry.getKey().name())).append(") { ")
          .append(PULL_REQUESTS.formatted(entry.getValue() == null ? "null" : quote(entry.getValue()))).append(" }");
    }
    return query.append(" }").toString();
  }

  private static String alias( int index ) {
    return "r" + index;
  }

  private static String quote( String value ) {
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  private static String nextPage( JsonObject page ) {
    JsonObject pageInfo = page.getAsJsonObject("pageInfo");
    return pageInfo.get("hasNextPage").getAsBoolean() ? pageInfo.get("endCursor").getAsString() : null;
  }

  /**
   * @param alias Field of the response or <code>null</code> for the first error.
   */
  private static String errorMessage( JsonObject response, String alias ) {
    if (response.get("errors") instanceof JsonArray errors) {
      for (JsonElement element : errors) {
        JsonObject error = element.getAsJsonObject();
        if (alias == null || error.get("path") instanceof JsonArray path && !path.isEmpty()
            && alias.equals(path.get(0).getAsString())) {
          return error.get("message").getAsString();
        }
      }
    }
    return "No access to the pull requests.";
  }

  private static PullRequest toPullRequest( RemoteRepository repository, JsonObject node,
      Set<String> reviewRequests ) {
    String url = node.get("url").getAsString();
    // Author is missing if the account was deleted
    String author = node.get("author") instanceof JsonObject user ? user.get("login").getAsString() : "";
    return new PullRequest(repository, node.get("number").getAsInt(), node.get("title").getAsString(), author,
        node.get("headRefName").getAsString(), node.get("baseRefName").getAsString(),
        Instant.parse(node.get("updatedAt").getAsString()), node.get("isDraft").getAsBoolean(),
        node.get("isCrossRepository").getAsBoolean(), url,
        node.get("viewerDidAuthor").getAsBoolean(), reviewRequests.contains(url));
  }
}
