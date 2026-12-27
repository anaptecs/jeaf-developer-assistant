package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.BranchDeletion;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeMethod;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MessageType;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentKind;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Builds;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Label;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * GraphQL API of GitHub. Several small requests at the same time are much faster than a large one for all repositories.
 */
final class GitHubServer implements PullRequestServer {
  static final URI API = URI.create("https://api.github.com/graphql");

  private static final String PULL_REQUESTS = "pullRequests(states: OPEN, first: 100, after: %s) {"
      + " pageInfo { hasNextPage endCursor }"
      + " nodes { id number title url isDraft createdAt updatedAt headRefName baseRefName headRefOid"
      + " baseRef { target { oid } } isCrossRepository"
      + " viewerDidAuthor author { login avatarUrl(size: 64) } } }";

  /**
   * Loaded separately, because GitHub needs too much time if they are part of the request for the repositories.
   */
  private static final String SUMMARIES = """
      query($ids: [ID!]!) {
        nodes(ids: $ids) {
          ... on PullRequest {
            id totalCommentsCount
            labels(first: 10) { nodes { name color } }
            latestOpinionatedReviews(first: 20) { nodes { state author { login } } }
            commits(last: 100) { nodes { commit { statusCheckRollup { state } status { contexts { context } }
              checkSuites(first: 20) { nodes { status conclusion app { slug } } } } } }
          }
        }
      }
      """;

  private static final int REPOSITORIES_PER_REQUEST = 8;

  private static final int SUMMARIES_PER_REQUEST = 12;

  private static final int PARALLEL_REQUESTS = 8;

  /**
   * Pull requests with their repositories.
   */
  private record Page(Map<JsonObject, RemoteRepository> pullRequests, List<String> problems) {
  }

  /**
   * Also contains the pull requests waiting for a team of the user.
   */
  private static final String REVIEW_REQUESTS = "query($after: String) {"
      + " search(query: \"is:pr is:open review-requested:@me\", type: ISSUE, first: 100, after: $after) {"
      + " pageInfo { hasNextPage endCursor } nodes { ... on PullRequest { url } } } }";

  private static final String DETAILS = """
      query($owner: String!, $name: String!, $number: Int!) {
        viewer { login }
        repository(owner: $owner, name: $name) {
          viewerDefaultMergeMethod mergeCommitAllowed squashMergeAllowed rebaseMergeAllowed deleteBranchOnMerge
          pullRequest(number: $number) {
            body bodyHTML state mergeable mergeStateStatus headRefOid baseRef { target { oid } }
            headRepository { viewerPermission }
            mergeHeadline: viewerMergeHeadlineText(mergeType: MERGE) mergeBody: viewerMergeBodyText(mergeType: MERGE)
            squashHeadline: viewerMergeHeadlineText(mergeType: SQUASH) squashBody: viewerMergeBodyText(mergeType: SQUASH)
            reviewRequests(first: 100) { nodes { requestedReviewer {
              ... on User { login avatarUrl(size: 64) } ... on Bot { login avatarUrl(size: 64) } ... on Mannequin { login avatarUrl(size: 64) } } } }
            latestOpinionatedReviews(first: 100) { nodes { state author { login avatarUrl(size: 64) } } }
            reviews(last: 100) { totalCount nodes { id state body bodyHTML createdAt viewerDidAuthor
              author { login avatarUrl(size: 64) } } }
            comments(last: 100) { totalCount nodes { id body bodyHTML createdAt viewerDidAuthor author { login avatarUrl(size: 64) } } }
            pendingReviews: reviews(states: PENDING, first: 1) { nodes { id } }
            reviewThreads(last: 100) { totalCount nodes { id isResolved isOutdated path line startLine originalLine
              originalStartLine diffSide startDiffSide
              comments(first: 100) { totalCount nodes { id state body bodyHTML createdAt viewerDidAuthor
                author { login avatarUrl(size: 64) } } } } }
            commits(last: 100) { totalCount nodes { commit {
              abbreviatedOid messageHeadline authoredDate url author { name user { login avatarUrl(size: 64) } }
              status { contexts { context state targetUrl createdAt } }
              checkSuites(first: 20) { nodes { status conclusion updatedAt app { slug name }
                workflowRun { runNumber url workflow { name } } } } } } }
            lastCommit: commits(last: 1) { nodes { commit { statusCheckRollup { contexts(first: 100) { totalCount nodes {
              ... on CheckRun { name conclusion detailsUrl completedAt checkSuite { workflowRun { event workflow { name } } } }
              ... on StatusContext { context state targetUrl createdAt } } } } } } }
          }
        }
      }
      """;

  /**
   * Current state that is needed to change a pull request.
   */
  private static final String STATE = """
      query($owner: String!, $name: String!, $number: Int!) {
        viewer { login }
        repository(owner: $owner, name: $name) {
          pullRequest(number: $number) {
            id state mergeable mergeStateStatus headRefOid headRef { id }
            latestOpinionatedReviews(first: 100) { nodes { id state author { login } } }
            pendingReviews: reviews(states: PENDING, first: 1) { nodes { id } }
          }
        }
      }
      """;

  private static final String PEOPLE = """
      query($owner: String!, $name: String!, $query: String!) {
        repository(owner: $owner, name: $name) {
          mentionableUsers(query: $query, first: 10) { nodes { login name avatarUrl(size: 64) } }
        }
      }
      """;

  /**
   * Name used by GitHub for deleted accounts.
   */
  private static final String DELETED_ACCOUNT = "ghost";

  private static final String TEAM = "Team";

  private static final String REPOSITORY = "query($owner: String!, $name: String!) {"
      + " repository(owner: $owner, name: $name) { databaseId viewerPermission } }";

  private static final int MAX_PICTURE_BYTES = 10_000_000;

  private static final Set<String> WRITE_PERMISSIONS = Set.of("WRITE", "MAINTAIN", "ADMIN");

  /**
   * GitHub checks in the background whether a pull request can be merged.
   */
  private static final int STATE_ATTEMPTS = 4;

  private static final Duration STATE_PAUSE = Duration.ofSeconds(1);

  private final JsonClient client;

  private final URI api;

  private final URI uploads;

  GitHubServer( JsonClient client, URI api ) {
    this.client = client;
    this.api = api;
    uploads = URI.create(api.resolve("/user-attachments/assets").toString().replace("//api.", "//uploads."));
  }

  @Override
  public List<PullRequest> load( List<RemoteRepository> repositories, ServerLogin login, Consumer<String> problems )
    throws IOException, InterruptedException {
    ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS);
    try {
      Future<Set<String>> reviewRequests = executor.submit(( ) -> loadReviewRequests(login));
      List<Future<Page>> pages = new ArrayList<>();
      for (List<RemoteRepository> part : split(repositories, REPOSITORIES_PER_REQUEST)) {
        pages.add(executor.submit(( ) -> loadRepositories(part, login)));
      }
      Map<JsonObject, RemoteRepository> pullRequests = new LinkedHashMap<>();
      for (Future<Page> future : pages) {
        Page page = get(future);
        pullRequests.putAll(page.pullRequests());
        page.problems().forEach(problems);
      }
      Set<String> waitingForMyReview = get(reviewRequests);
      Map<String, PullRequestSummary> summaries = loadSummaries(
          pullRequests.keySet().stream().map(pullRequest -> JsonClient.text(pullRequest, "id")).toList(), login,
          executor, problems);
      return pullRequests.entrySet().stream()
          .map(entry -> toPullRequest(entry.getValue(), entry.getKey(), waitingForMyReview, summaries)).toList();
    }
    finally {
      executor.shutdownNow();
    }
  }

  private static <T> T get( Future<T> future ) throws IOException, InterruptedException {
    try {
      return future.get();
    }
    catch (ExecutionException e) {
      throw e.getCause() instanceof IOException cause ? cause : new IOException(e.getCause().toString(), e.getCause());
    }
  }

  private static <T> List<List<T>> split( List<T> values, int size ) {
    List<List<T>> parts = new ArrayList<>();
    for (int i = 0; i < values.size(); i += size) {
      parts.add(values.subList(i, Math.min(i + size, values.size())));
    }
    return parts;
  }

  private Page loadRepositories( List<RemoteRepository> repositories, ServerLogin login )
    throws IOException, InterruptedException {
    Page result = new Page(new LinkedHashMap<>(), new ArrayList<>());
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
          result.problems().add(repository.fullName() + ": " + errorMessage(response, alias(i)));
          continue;
        }
        JsonObject page = repositoryData.getAsJsonObject("pullRequests");
        for (JsonElement node : page.getAsJsonArray("nodes")) {
          result.pullRequests().put(node.getAsJsonObject(), repository);
        }
        String nextPage = nextPage(page);
        if (nextPage != null) {
          pending.put(repository, nextPage);
        }
      }
    }
    return result;
  }

  /**
   * @return Summaries by the IDs of their pull requests.
   */
  private Map<String, PullRequestSummary> loadSummaries( List<String> ids, ServerLogin login, ExecutorService executor,
      Consumer<String> problems ) throws InterruptedException {
    List<Callable<JsonObject>> requests = new ArrayList<>();
    for (List<String> part : split(ids, SUMMARIES_PER_REQUEST)) {
      JsonArray values = new JsonArray();
      part.forEach(values::add);
      JsonObject variables = new JsonObject();
      variables.add("ids", values);
      requests.add(( ) -> query(SUMMARIES, variables, login));
    }
    Map<String, PullRequestSummary> summaries = new HashMap<>();
    Set<String> errors = new LinkedHashSet<>();
    for (Future<JsonObject> future : executor.invokeAll(requests)) {
      try {
        JsonObject response = get(future);
        boolean incomplete = response.get("errors") instanceof JsonArray;
        for (JsonObject node : nodes(response, "data", new HashSet<>())) {
          summaries.put(JsonClient.text(node, "id"), toSummary(node, incomplete));
        }
        if (incomplete) {
          errors.add(errorMessage(response, null));
        }
      }
      catch (IOException e) {
        errors.add(e.getMessage());
      }
    }
    if (!errors.isEmpty()) {
      problems.accept("Some labels, reviews, builds or comments are missing: " + String.join(" ", errors));
    }
    return summaries;
  }

  /**
   * @param incomplete <code>true</code> if parts of the response may be missing.
   */
  private static PullRequestSummary toSummary( JsonObject pullRequest, boolean incomplete ) {
    Set<String> ignored = new HashSet<>();
    List<Label> labels = nodes(pullRequest, "labels", ignored).stream()
        .map(label -> new Label(JsonClient.text(label, "name"), JsonClient.text(label, "color"))).toList();
    Map<ReviewStatus, List<String>> reviews = nodes(pullRequest, "latestOpinionatedReviews", ignored).stream()
        .collect(Collectors.groupingBy(GitHubServer::toReviewStatus,
            Collectors.mapping(GitHubServer::login, Collectors.toList())));

    Builds builds = toBuilds(nodes(pullRequest, "commits", ignored));
    return new PullRequestSummary(labels, reviews.getOrDefault(ReviewStatus.APPROVED, List.of()),
        reviews.getOrDefault(ReviewStatus.CHANGES_REQUESTED, List.of()), incomplete && builds.count() == 0 ? null : builds,
        pullRequest.get("totalCommentsCount").getAsInt());
  }

  /**
   * @param commits Commits, newest last.
   */
  private static Builds toBuilds( List<JsonObject> commits ) {
    int count = 0;
    CheckState latest = null;
    for (JsonObject node : commits) {
      JsonObject commit = node.getAsJsonObject("commit");
      int builds = buildSuites(commit).size() + statusContexts(commit).size();
      if (builds > 0) {
        count += builds;
        latest = switch (commit.get("statusCheckRollup") instanceof JsonObject rollup ? JsonClient.text(rollup, "state") : "") {
          case "SUCCESS" -> CheckState.SUCCESSFUL;
          case "FAILURE", "ERROR" -> CheckState.FAILED;
          default -> CheckState.RUNNING;
        };
      }
    }
    return new Builds(count, latest);
  }

  @Override
  public PullRequestDetails loadDetails( PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject response = queryPullRequest(DETAILS, pullRequest, login);
    JsonObject repository = response.getAsJsonObject("data").getAsJsonObject("repository");
    JsonObject details = repository.getAsJsonObject("pullRequest");

    // Details without access are missing in the answer
    Set<String> problems = new LinkedHashSet<>();
    if (response.get("errors") instanceof JsonArray errors) {
      errors.forEach(error -> problems.add(JsonClient.text(error.getAsJsonObject(), "message")));
    }
    List<Commit> commits = new ArrayList<>();
    List<JsonObject> allCommits = nodes(details, "commits", problems);
    for (JsonObject node : allCommits) {
      commits.add(0, toCommit(node.getAsJsonObject("commit")));
    }
    List<Check> checks = new ArrayList<>();
    for (JsonObject node : nodes(details, "lastCommit", problems)) {
      if (node.getAsJsonObject("commit").get("statusCheckRollup") instanceof JsonObject rollup) {
        nodes(rollup, "contexts", problems).forEach(check -> checks.add(toCheck(check, false)));
      }
    }
    for (JsonObject node : allCommits.subList(0, Math.max(0, allCommits.size() - 1))) {
      checks.addAll(toEarlierBuilds(node.getAsJsonObject("commit")));
    }
    List<Reviewer> reviewers = toReviewers(details, pullRequest.author(), problems);
    List<CommentThread> threads = toThreads(details, problems);
    return new PullRequestDetails(
        toText(details), JsonClient.text(details, "headRefOid"), targetCommit(details), reviewers,
        toMyReview(response),
        isStateUnknown(details) ? new Mergeability(MergeState.CHECKING, List.of()) : toMergeability(details),
        toMergeOptions(repository, details, pullRequest.fromFork()), checks, Map.of(),
        threads, commits, toPeople(pullRequest, reviewers, threads), pendingReview(details) != null,
        List.copyOf(problems));
  }

  @Override
  public Mergeability loadMergeability( PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException {
    return toMergeability(pullRequest(loadState(pullRequest, login)));
  }

  private static List<Person> toPeople( PullRequest pullRequest, List<Reviewer> reviewers, List<CommentThread> threads ) {
    return Stream.of(Stream.of(new User(pullRequest.author(), pullRequest.authorPicture())),
        reviewers.stream().map(Reviewer::user),
        threads.stream().flatMap(thread -> thread.comments().stream()).map(Comment::author)).flatMap(users -> users)
        .filter(user -> !Set.of("", DELETED_ACCOUNT, TEAM).contains(user.name()))
        .collect(Collectors.toMap(User::name, user -> new Person(user.name(), "", user.picture()), ( first, second ) -> first,
            LinkedHashMap::new))
        .values().stream().toList();
  }

  @Override
  public List<Person> findPeople( PullRequest pullRequest, String query, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject variables = new JsonObject();
    variables.addProperty("owner", pullRequest.repository().owner());
    variables.addProperty("name", pullRequest.repository().name());
    variables.addProperty("query", query);
    JsonObject response = query(PEOPLE, variables, login);
    if (!(response.getAsJsonObject("data").get("repository") instanceof JsonObject repository)) {
      throw new IOException(errorMessage(response, "repository"));
    }
    return nodes(repository, "mentionableUsers", new HashSet<>()).stream()
        .map(user -> new Person(JsonClient.text(user, "login"), JsonClient.text(user, "name"), JsonClient.text(user, "avatarUrl")))
        .toList();
  }

  /**
   * Same request as GitHub CLI (gh pr comment --attach), it is not part of the documented API.
   */
  @Override
  public String uploadPicture( PullRequest pullRequest, byte[] png, ServerLogin login )
    throws IOException, InterruptedException {
    if (png.length > MAX_PICTURE_BYTES) {
      throw new IOException("GitHub only accepts screenshots up to 10 MB.");
    }
    JsonObject variables = new JsonObject();
    variables.addProperty("owner", pullRequest.repository().owner());
    variables.addProperty("name", pullRequest.repository().name());
    JsonObject response = query(REPOSITORY, variables, login);
    if (!(response.getAsJsonObject("data").get("repository") instanceof JsonObject repository)) {
      throw new IOException(errorMessage(response, "repository"));
    }
    if (!WRITE_PERMISSIONS.contains(JsonClient.text(repository, "viewerPermission"))) {
      throw new IOException("Without write access to the repository, screenshots can only be added on the website.");
    }
    String address = JsonClient.text(client.upload(URI.create(uploads + "?name=screenshot.png&content_type=image/png"
        + "&repository_id=" + JsonClient.text(repository, "databaseId")), login.asBearer(), png), "url");
    if (address.isEmpty()) {
      throw new IOException("GitHub did not return the address of the screenshot.");
    }
    return address;
  }

  @Override
  public void addComment( PullRequest pullRequest, String headCommit, NewComment comment, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject current = pullRequest(queryPullRequest(STATE, pullRequest, login));
    PullRequestServer.checkHeadCommit(headCommit, JsonClient.text(current, "headRefOid"));
    Anchor anchor = comment.anchor();
    JsonObject thread = new JsonObject();
    thread.addProperty("path", anchor.path());
    thread.addProperty("line", anchor.line());
    thread.addProperty("side", toDiffSide(anchor.side()));
    if (anchor.isRange()) {
      thread.addProperty("startLine", anchor.startLine());
      thread.addProperty("startSide", toDiffSide(anchor.startSide()));
    }
    thread.addProperty("body", comment.text());

    if (comment.draft()) {
      // Starts a review if there is none
      thread.add("pullRequestId", current.get("id"));
      JsonObject result =
          mutate("addPullRequestReviewThread", "AddPullRequestReviewThreadInput", thread, "thread { id }", login);
      if (!(result.get("thread") instanceof JsonObject)) {
        throw new IOException("GitHub doesn't accept comments on this line.");
      }
      return;
    }
    JsonArray threads = new JsonArray();
    threads.add(thread);
    JsonObject input = new JsonObject();
    input.add("pullRequestId", current.get("id"));
    input.addProperty("commitOID", headCommit);
    input.addProperty("event", "COMMENT");
    input.add("threads", threads);
    mutate("addPullRequestReview", "AddPullRequestReviewInput", input, login);
  }

  private static String toDiffSide( Side side ) {
    return side == Side.OLD ? "LEFT" : "RIGHT";
  }

  @Override
  public void reply( PullRequest pullRequest, String threadID, String text, boolean draft, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject input = new JsonObject();
    input.addProperty("pullRequestReviewThreadId", threadID);
    input.addProperty("body", text);
    if (draft) {
      // Without a review, GitHub publishes replies immediately
      input.addProperty("pullRequestReviewId", startReview(pullRequest, login));
    }
    mutate("addPullRequestReviewThreadReply", "AddPullRequestReviewThreadReplyInput", input, login);
  }

  /**
   * @return ID of the unfinished review.
   */
  private String startReview( PullRequest pullRequest, ServerLogin login ) throws IOException, InterruptedException {
    JsonObject current = pullRequest(queryPullRequest(STATE, pullRequest, login));
    String review = pendingReview(current);
    if (review != null) {
      return review;
    }
    JsonObject input = new JsonObject();
    input.add("pullRequestId", current.get("id"));
    input.add("commitOID", current.get("headRefOid"));
    return JsonClient.text(mutate("addPullRequestReview", "AddPullRequestReviewInput", input,
        "pullRequestReview { id }", login).getAsJsonObject("pullRequestReview"), "id");
  }

  /**
   * @return ID of the unfinished review or <code>null</code>. Reviews of other users are not visible.
   */
  private static String pendingReview( JsonObject pullRequest ) {
    return nodes(pullRequest, "pendingReviews", new HashSet<>()).stream().map(review -> JsonClient.text(review, "id"))
        .findFirst().orElse(null);
  }

  @Override
  public void editComment( PullRequest pullRequest, CommentKind kind, String commentID, String text, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject input = new JsonObject();
    input.addProperty(switch (kind) {
      case GENERAL -> "id";
      case REVIEW -> "pullRequestReviewId";
      case LINE -> "pullRequestReviewCommentId";
    }, commentID);
    input.addProperty("body", text);
    switch (kind) {
      case GENERAL -> mutate("updateIssueComment", "UpdateIssueCommentInput", input, login);
      case REVIEW -> mutate("updatePullRequestReview", "UpdatePullRequestReviewInput", input, login);
      case LINE -> mutate("updatePullRequestReviewComment", "UpdatePullRequestReviewCommentInput", input, login);
    }
  }

  @Override
  public void deleteComment( PullRequest pullRequest, CommentKind kind, String commentID, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject input = new JsonObject();
    input.addProperty("id", commentID);
    switch (kind) {
      case GENERAL -> mutate("deleteIssueComment", "DeleteIssueCommentInput", input, login);
      case LINE -> mutate("deletePullRequestReviewComment", "DeletePullRequestReviewCommentInput", input, login);
      // Is not offered to the user
      case REVIEW -> throw new IllegalArgumentException(kind.name());
    }
  }

  @Override
  public void resolve( PullRequest pullRequest, String threadID, boolean resolved, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject input = new JsonObject();
    input.addProperty("threadId", threadID);
    if (resolved) {
      mutate("resolveReviewThread", "ResolveReviewThreadInput", input, login);
    }
    else {
      mutate("unresolveReviewThread", "UnresolveReviewThreadInput", input, login);
    }
  }

  @Override
  public void review( PullRequest pullRequest, String headCommit, ReviewAction action, String comment,
      boolean reviewStarted, ServerLogin login ) throws IOException, InterruptedException {
    JsonObject response = queryPullRequest(STATE, pullRequest, login);
    JsonObject input = new JsonObject();
    if (action == ReviewAction.WITHDRAW) {
      JsonObject review = myReview(response);
      if (review == null) {
        throw new IOException("There is no review that can be withdrawn.");
      }
      input.add("pullRequestReviewId", review.get("id"));
      input.addProperty("message", "Review withdrawn");
      mutate("dismissPullRequestReview", "DismissPullRequestReviewInput", input, login);
      return;
    }
    JsonObject current = pullRequest(response);
    String pendingReview = pendingReview(current);
    if (action == ReviewAction.COMMENT) {
      if (pendingReview == null && comment.isEmpty()) {
        throw new IOException("There is no comment.");
      }
    }
    else {
      PullRequestServer.checkHeadCommit(headCommit, JsonClient.text(current, "headRefOid"));
    }
    input.addProperty("event", action.name());
    if (!comment.isEmpty()) {
      input.addProperty("body", comment);
    }
    if (pendingReview != null) {
      // Only one unfinished review is possible
      input.addProperty("pullRequestReviewId", pendingReview);
      mutate("submitPullRequestReview", "SubmitPullRequestReviewInput", input, login);
      return;
    }
    input.add("pullRequestId", current.get("id"));
    input.addProperty("commitOID", headCommit);
    mutate("addPullRequestReview", "AddPullRequestReviewInput", input, login);
  }

  @Override
  public void merge( PullRequest pullRequest, String headCommit, MergeRequest request, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject current = pullRequest(loadState(pullRequest, login));
    PullRequestServer.checkHeadCommit(headCommit, JsonClient.text(current, "headRefOid"));
    // GitHub would ignore missing reviews and checks if the user is allowed to bypass the rules
    Mergeability mergeability = toMergeability(current);
    if (mergeability.state() != MergeState.MERGEABLE) {
      throw new IOException("The pull request was not merged. " + mergeability.state().label + ". "
          + String.join(" ", mergeability.reasons()));
    }

    JsonObject input = new JsonObject();
    input.add("pullRequestId", current.get("id"));
    input.addProperty("expectedHeadOid", headCommit);
    input.addProperty("mergeMethod", request.method().id());
    if (request.method().messageType() != MessageType.NONE && !request.message().isBlank()) {
      String[] message = request.message().strip().split("\n", 2);
      input.addProperty("commitHeadline", message[0].strip());
      input.addProperty("commitBody", message.length > 1 ? message[1].strip() : "");
    }
    mutate("mergePullRequest", "MergePullRequestInput", input, login);

    if (request.deleteBranch() && current.get("headRef") instanceof JsonObject branch) {
      JsonObject deletion = new JsonObject();
      deletion.add("refId", branch.get("id"));
      try {
        mutate("deleteRef", "DeleteRefInput", deletion, login);
      }
      catch (IOException e) {
        throw PullRequestServer.branchNotDeleted(e);
      }
    }
  }

  private JsonObject loadState( PullRequest pullRequest, ServerLogin login ) throws IOException, InterruptedException {
    JsonObject response = queryPullRequest(STATE, pullRequest, login);
    for (int i = 1; i < STATE_ATTEMPTS && isStateUnknown(pullRequest(response)); i++) {
      Thread.sleep(STATE_PAUSE.toMillis());
      response = queryPullRequest(STATE, pullRequest, login);
    }
    return response;
  }

  private static boolean isStateUnknown( JsonObject pullRequest ) {
    return "OPEN".equals(JsonClient.text(pullRequest, "state"))
        && "UNKNOWN".equals(JsonClient.text(pullRequest, "mergeable"));
  }

  private JsonObject queryPullRequest( String query, PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject variables = new JsonObject();
    variables.addProperty("owner", pullRequest.repository().owner());
    variables.addProperty("name", pullRequest.repository().name());
    variables.addProperty("number", pullRequest.number());
    JsonObject response = query(query, variables, login);
    if (!(response.getAsJsonObject("data").get("repository") instanceof JsonObject repository)
        || !(repository.get("pullRequest") instanceof JsonObject)) {
      throw new IOException(errorMessage(response, "repository"));
    }
    return response;
  }

  private static JsonObject pullRequest( JsonObject response ) {
    return response.getAsJsonObject("data").getAsJsonObject("repository").getAsJsonObject("pullRequest");
  }

  private void mutate( String mutation, String inputType, JsonObject input, ServerLogin login )
    throws IOException, InterruptedException {
    mutate(mutation, inputType, input, "clientMutationId", login);
  }

  /**
   * @param fields Fields of the result.
   */
  private JsonObject mutate( String mutation, String inputType, JsonObject input, String fields, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject variables = new JsonObject();
    variables.add("input", input);
    JsonObject response = query("mutation($input: " + inputType + "!) { " + mutation
        + "(input: $input) { " + fields + " } }", variables, login);
    if (response.get("errors") instanceof JsonArray errors && !errors.isEmpty()) {
      throw new IOException(errorMessage(response, null));
    }
    return response.getAsJsonObject("data").getAsJsonObject(mutation);
  }

  /**
   * @return Approval or requested changes of the user or <code>null</code>.
   */
  private static JsonObject myReview( JsonObject response ) {
    if (response.getAsJsonObject("data").get("viewer") instanceof JsonObject viewer) {
      for (JsonObject review : nodes(pullRequest(response), "latestOpinionatedReviews", new HashSet<>())) {
        if (login(review).equals(JsonClient.text(viewer, "login"))
            && !"DISMISSED".equals(JsonClient.text(review, "state"))) {
          return review;
        }
      }
    }
    return null;
  }

  private static ReviewStatus toMyReview( JsonObject response ) {
    JsonObject review = myReview(response);
    return review == null ? null : toReviewStatus(review);
  }

  private static ReviewStatus toReviewStatus( JsonObject review ) {
    return switch (JsonClient.text(review, "state")) {
      case "APPROVED" -> ReviewStatus.APPROVED;
      case "CHANGES_REQUESTED" -> ReviewStatus.CHANGES_REQUESTED;
      default -> ReviewStatus.DISMISSED;
    };
  }

  private static MergeOptions toMergeOptions( JsonObject repository, JsonObject details, boolean fromFork ) {
    List<MergeMethod> methods = new ArrayList<>();
    if (isTrue(repository, "mergeCommitAllowed")) {
      methods.add(new MergeMethod("MERGE", "Create a merge commit", MessageType.COMPLETE,
          message(details, "mergeHeadline", "mergeBody")));
    }
    if (isTrue(repository, "squashMergeAllowed")) {
      methods.add(new MergeMethod("SQUASH", "Squash and merge", MessageType.COMPLETE,
          message(details, "squashHeadline", "squashBody")));
    }
    if (isTrue(repository, "rebaseMergeAllowed")) {
      methods.add(new MergeMethod("REBASE", "Rebase and merge", MessageType.NONE, ""));
    }
    String defaultMethod = JsonClient.text(repository, "viewerDefaultMergeMethod");
    methods.sort(Comparator.comparing(method -> !method.id().equals(defaultMethod)));

    // Branches of forks are not deleted by GitHub
    BranchDeletion deletion = !fromFork && isTrue(repository, "deleteBranchOnMerge") ? BranchDeletion.AUTOMATIC
        : details.get("headRepository") instanceof JsonObject source
            && WRITE_PERMISSIONS.contains(JsonClient.text(source, "viewerPermission")) ? BranchDeletion.OPTIONAL
                : BranchDeletion.NOT_POSSIBLE;
    return new MergeOptions(methods, deletion);
  }

  private static boolean isTrue( JsonObject object, String name ) {
    return "true".equals(JsonClient.text(object, name));
  }

  private static String message( JsonObject details, String headline, String body ) {
    return (JsonClient.text(details, headline) + "\n\n" + JsonClient.text(details, body)).strip();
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
    Map<String, Reviewer> reviewers = new LinkedHashMap<>();
    for (JsonObject review : nodes(details, "latestOpinionatedReviews", problems)) {
      reviewers.put(login(review), new Reviewer(author(review), toReviewStatus(review)));
    }
    for (JsonObject review : nodes(details, "reviews", problems)) {
      // Replies of the author are reviews as well
      if ("COMMENTED".equals(JsonClient.text(review, "state")) && !login(review).equals(author)) {
        reviewers.putIfAbsent(login(review), new Reviewer(author(review), ReviewStatus.COMMENTED));
      }
    }
    // Reviews may be requested again
    for (JsonObject request : nodes(details, "reviewRequests", problems)) {
      // Names of teams need additional permissions
      User reviewer = request.get("requestedReviewer") instanceof JsonObject user && user.has("login") ? toUser(user)
          : new User(TEAM, "");
      reviewers.put(reviewer.name(), new Reviewer(reviewer, ReviewStatus.PENDING));
    }
    return List.copyOf(reviewers.values());
  }

  private static Mergeability toMergeability( JsonObject details ) {
    switch (JsonClient.text(details, "state")) {
      case "MERGED":
        return new Mergeability(MergeState.MERGED, List.of());
      case "CLOSED":
        return new Mergeability(MergeState.CLOSED, List.of());
      default:
    }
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

  /**
   * GitHub also creates suites for apps that never add a build.
   */
  private static List<JsonObject> buildSuites( JsonObject commit ) {
    return nodes(commit, "checkSuites", new HashSet<>()).stream()
        .filter(suite -> !JsonClient.text(suite, "conclusion").isEmpty() || !"QUEUED".equals(JsonClient.text(suite, "status"))
            || "github-actions".equals(appText(suite, "slug")))
        .toList();
  }

  private static String appText( JsonObject suite, String name ) {
    return suite.get("app") instanceof JsonObject app ? JsonClient.text(app, name) : "";
  }

  private static List<JsonObject> statusContexts( JsonObject commit ) {
    List<JsonObject> contexts = new ArrayList<>();
    if (commit.get("status") instanceof JsonObject status) {
      status.getAsJsonArray("contexts").forEach(context -> contexts.add(context.getAsJsonObject()));
    }
    return contexts;
  }

  /**
   * @return Empty if the branch was deleted.
   */
  private static String targetCommit( JsonObject pullRequest ) {
    return pullRequest.get("baseRef") instanceof JsonObject branch
        ? JsonClient.text(branch.getAsJsonObject("target"), "oid") : "";
  }

  @Override
  public List<Check> loadBuilds( Collection<String> commits, ServerLogin login ) {
    // The builds of all commits are part of the details
    throw new UnsupportedOperationException();
  }

  private static List<Check> toEarlierBuilds( JsonObject commit ) {
    List<Check> builds = new ArrayList<>();
    for (JsonObject suite : buildSuites(commit)) {
      String name = appText(suite, "name");
      String url = "";
      if (suite.get("workflowRun") instanceof JsonObject run) {
        name = JsonClient.text(run.getAsJsonObject("workflow"), "name") + " #" + run.get("runNumber").getAsInt();
        url = JsonClient.text(run, "url");
      }
      builds.add(new Check(name, toCheckState(suite), url, name, date(suite, "updatedAt"), true));
    }
    statusContexts(commit).forEach(context -> builds.add(toCheck(context, true)));
    return builds;
  }

  private static Check toCheck( JsonObject check, boolean earlier ) {
    if (check.has("context")) {
      return new Check(JsonClient.text(check, "context"), switch (JsonClient.text(check, "state")) {
        case "SUCCESS" -> CheckState.SUCCESSFUL;
        case "FAILURE", "ERROR" -> CheckState.FAILED;
        default -> CheckState.RUNNING;
      }, JsonClient.text(check, "targetUrl"), JsonClient.text(check, "context"), date(check, "createdAt"),
          earlier);
    }
    // Several workflows may have jobs with the same name
    String job = JsonClient.text(check, "name");
    if (check.get("checkSuite") instanceof JsonObject suite && suite.get("workflowRun") instanceof JsonObject run) {
      job += "/" + JsonClient.text(run.getAsJsonObject("workflow"), "name") + "/" + JsonClient.text(run, "event");
    }
    return new Check(JsonClient.text(check, "name"), toCheckState(check), JsonClient.text(check, "detailsUrl"), job,
        date(check, "completedAt"), earlier);
  }

  private static CheckState toCheckState( JsonObject check ) {
    return switch (JsonClient.text(check, "conclusion")) {
      case "SUCCESS" -> CheckState.SUCCESSFUL;
      case "FAILURE", "TIMED_OUT", "STARTUP_FAILURE", "ACTION_REQUIRED" -> CheckState.FAILED;
      case "CANCELLED" -> CheckState.CANCELLED;
      case "NEUTRAL", "SKIPPED" -> CheckState.SKIPPED;
      case "" -> CheckState.RUNNING;
      default -> CheckState.UNKNOWN;
    };
  }

  private static Instant date( JsonObject object, String name ) {
    String date = JsonClient.text(object, name);
    return date.isEmpty() ? null : Instant.parse(date);
  }

  private static List<CommentThread> toThreads( JsonObject details, Set<String> problems ) {
    List<CommentThread> threads = new ArrayList<>();
    nodes(details, "comments", problems)
        .forEach(comment -> threads.add(new CommentThread("", null, false, List.of(toComment(comment, CommentKind.GENERAL)))));
    for (JsonObject review : nodes(details, "reviews", problems)) {
      if (!JsonClient.text(review, "body").isEmpty()) {
        threads.add(new CommentThread("", null, false, List.of(toComment(review, CommentKind.REVIEW))));
      }
    }
    for (JsonObject thread : nodes(details, "reviewThreads", problems)) {
      List<Comment> comments = nodes(thread, "comments", problems).stream()
          .map(comment -> toComment(comment, CommentKind.LINE)).toList();
      if (!comments.isEmpty()) {
        threads.add(new CommentThread(JsonClient.text(thread, "id"), toAnchor(thread),
            thread.get("isResolved").getAsBoolean(), comments));
      }
    }
    threads.sort(Comparator.comparing(thread -> thread.comments().get(0).created()));
    return threads;
  }

  private static Comment toComment( JsonObject comment, CommentKind kind ) {
    return new Comment(JsonClient.text(comment, "id"), kind, author(comment), isTrue(comment, "viewerDidAuthor"),
        "PENDING".equals(JsonClient.text(comment, "state")), Instant.parse(comment.get("createdAt").getAsString()),
        toText(comment));
  }

  private static RichText toText( JsonObject object ) {
    return new RichText(JsonClient.text(object, "body"), JsonClient.text(object, "bodyHTML"));
  }

  private static Anchor toAnchor( JsonObject thread ) {
    // Outdated threads only have their original lines
    boolean current = !JsonClient.text(thread, "line").isEmpty();
    int line = line(thread, current ? "line" : "originalLine");
    int startLine = line(thread, current ? "startLine" : "originalStartLine");
    Side side = toSide(thread, "diffSide");
    // The start is only valid if there is also a side
    boolean range = startLine > 0 && !JsonClient.text(thread, "startDiffSide").isEmpty();
    return new Anchor(JsonClient.text(thread, "path"), range ? toSide(thread, "startDiffSide") : side,
        range ? startLine : line, side, line, thread.get("isOutdated").getAsBoolean());
  }

  private static int line( JsonObject thread, String name ) {
    String line = JsonClient.text(thread, name);
    return line.isEmpty() ? 0 : Integer.parseInt(line);
  }

  private static Side toSide( JsonObject thread, String name ) {
    return "LEFT".equals(JsonClient.text(thread, name)) ? Side.OLD : Side.NEW;
  }

  private static Commit toCommit( JsonObject commit ) {
    User author = new User("", "");
    if (commit.get("author") instanceof JsonObject gitAuthor) {
      // Only known if the mail address belongs to an account
      author = gitAuthor.get("user") instanceof JsonObject user ? toUser(user)
          : new User(JsonClient.text(gitAuthor, "name"), "");
    }
    return new Commit(JsonClient.text(commit, "abbreviatedOid"), JsonClient.text(commit, "messageHeadline"), author,
        Instant.parse(commit.get("authoredDate").getAsString()), JsonClient.text(commit, "url"));
  }

  /**
   * @return Author or the name for deleted accounts.
   */
  private static User author( JsonObject object ) {
    return object.get("author") instanceof JsonObject user ? toUser(user) : new User(DELETED_ACCOUNT, "");
  }

  private static String login( JsonObject object ) {
    return author(object).name();
  }

  private static User toUser( JsonObject user ) {
    return new User(JsonClient.text(user, "login"), JsonClient.text(user, "avatarUrl"));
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
      Set<String> reviewRequests, Map<String, PullRequestSummary> summaries ) {
    String url = node.get("url").getAsString();
    // Author is missing if the account was deleted
    JsonObject author = node.get("author") instanceof JsonObject user ? user : new JsonObject();
    return new PullRequest(repository, node.get("number").getAsInt(), node.get("title").getAsString(),
        JsonClient.text(author, "login"),
        node.get("headRefName").getAsString(), node.get("baseRefName").getAsString(),
        node.get("headRefOid").getAsString(), targetCommit(node),
        Instant.parse(node.get("updatedAt").getAsString()), node.get("isDraft").getAsBoolean(),
        node.get("isCrossRepository").getAsBoolean(), url,
        node.get("viewerDidAuthor").getAsBoolean(), reviewRequests.contains(url),
        Instant.parse(node.get("createdAt").getAsString()), JsonClient.text(author, "avatarUrl"),
        summaries.getOrDefault(JsonClient.text(node, "id"), PullRequestSummary.EMPTY));
  }
}
