package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.BranchDeletion;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeMethod;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeRequest;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MessageType;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Checks;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * REST API of Bitbucket Data Center. One request per repository is needed, therefore some of them are sent in parallel.
 */
final class BitbucketServer implements PullRequestServer {
  private static final String API = "/rest/api/1.0/";

  private static final String BUILD_STATUS_API = "/rest/build-status/1.0/";

  private static final String BRANCH_API = "/rest/branch-utils/1.0/";

  /**
   * Merge strategies that never create a commit.
   */
  private static final Set<String> FAST_FORWARD_ONLY = Set.of("ff-only", "rebase-ff-only");

  private static final int PARALLEL_REQUESTS = 6;

  private static final int COMMITS_PER_REQUEST = 100;

  private final JsonClient client;

  private final URI server;

  BitbucketServer( JsonClient client, URI server ) {
    this.client = client;
    this.server = server;
  }

  @Override
  public List<PullRequest> load( List<RemoteRepository> repositories, ServerLogin login, Consumer<String> problems )
    throws IOException, InterruptedException {
    // Also shows whether the login works, before the requests for the repositories are sent.
    Set<String> createdByMe = keys(loadPages(API, "dashboard/pull-requests?state=OPEN&role=AUTHOR", login));
    Set<String> waitingForMyReview =
        keys(loadPages(API, "dashboard/pull-requests?state=OPEN&role=REVIEWER&participantStatus=UNAPPROVED", login));

    ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS);
    try {
      List<Callable<List<JsonObject>>> requests = new ArrayList<>();
      for (RemoteRepository repository : repositories) {
        requests.add(( ) -> loadPages(API, repositoryResource(repository) + "/pull-requests?state=OPEN&avatarSize=64", login));
      }
      List<Future<List<JsonObject>>> responses = executor.invokeAll(requests);

      Map<JsonObject, RemoteRepository> pullRequests = new LinkedHashMap<>();
      for (int i = 0; i < repositories.size(); i++) {
        RemoteRepository repository = repositories.get(i);
        try {
          for (JsonObject pullRequest : responses.get(i).get()) {
            pullRequests.put(pullRequest, repository);
          }
        }
        catch (ExecutionException e) {
          if (!(e.getCause() instanceof IOException)) {
            throw new IOException(repository.fullName() + ": " + e.getCause(), e.getCause());
          }
          problems.accept(repository.fullName() + ": " + e.getCause().getMessage());
        }
      }
      Map<String, Checks> checks = loadChecks(
          pullRequests.keySet().stream().map(BitbucketServer::lastCommit).distinct().toList(), login, problems);
      return pullRequests.entrySet().stream().map(
          entry -> toPullRequest(entry.getValue(), entry.getKey(), createdByMe, waitingForMyReview, checks)).toList();
    }
    finally {
      executor.shutdownNow();
    }
  }

  /**
   * @return Results by commit, commits without builds are missing.
   */
  private Map<String, Checks> loadChecks( List<String> commits, ServerLogin login, Consumer<String> problems )
    throws InterruptedException {
    Map<String, Checks> checks = new HashMap<>();
    try {
      for (int i = 0; i < commits.size(); i += COMMITS_PER_REQUEST) {
        JsonArray part = new JsonArray();
        commits.subList(i, Math.min(i + COMMITS_PER_REQUEST, commits.size())).forEach(part::add);
        JsonObject response =
            client.post(URI.create(server + BUILD_STATUS_API + "commits/stats"), login.asBasic(), part);
        response.entrySet().forEach(entry -> checks.put(entry.getKey(), toChecks(entry.getValue().getAsJsonObject())));
      }
    }
    catch (IOException e) {
      problems.accept("Builds are missing: " + e.getMessage());
    }
    return checks;
  }

  private static Checks toChecks( JsonObject statistics ) {
    return new Checks(count(statistics, "successful"), count(statistics, "failed") + count(statistics, "cancelled"),
        count(statistics, "inProgress") + count(statistics, "unknown"));
  }

  private static int count( JsonObject object, String name ) {
    return object.has(name) ? object.get(name).getAsInt() : 0;
  }

  @Override
  public PullRequestDetails loadDetails( PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException {
    String resource = resource(pullRequest);
    JsonObject details = client.get(URI.create(server + API + resource), login.asBasic());
    String lastCommit = lastCommit(details);
    MergeState closed = switch (JsonClient.text(details, "state")) {
      case "MERGED" -> MergeState.MERGED;
      case "DECLINED" -> MergeState.CLOSED;
      default -> null;
    };

    ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS);
    try {
      Future<Mergeability> mergeability = executor.submit(( ) -> closed != null ? new Mergeability(closed, List.of())
          : toMergeability(client.get(URI.create(server + API + resource + "/merge"), login.asBasic())));
      Future<MergeOptions> mergeOptions = executor.submit(( ) -> toMergeOptions(client.get(
          URI.create(server + API + repositoryResource(pullRequest.repository()) + "/settings/pull-requests"),
          login.asBasic())));
      Future<List<Check>> checks =
          executor.submit(( ) -> loadPages(BUILD_STATUS_API, "commits/" + lastCommit + "?", login).stream()
              .map(BitbucketServer::toCheck).toList());
      Future<List<CommentThread>> threads =
          executor.submit(( ) -> toThreads(loadPages(API, resource + "/activities?", login)));
      Future<List<Commit>> commits = executor.submit(( ) -> loadPages(API, resource + "/commits?", login).stream()
          .map(commit -> toCommit(commit, pullRequest.webURL())).toList());

      List<String> problems = new ArrayList<>();
      return new PullRequestDetails(Instant.ofEpochMilli(details.get("createdDate").getAsLong()),
          Markdown.toHtml(JsonClient.text(details, "description")), lastCommit, toReviewers(details),
          toMyReview(details, login), get(mergeability, new Mergeability(MergeState.UNKNOWN, List.of()), "Merge", problems),
          get(mergeOptions, null, "Merge options", problems),
          get(checks, List.of(), "Builds", problems), get(threads, List.of(), "Comments", problems),
          get(commits, List.of(), "Commits", problems), problems);
    }
    finally {
      executor.shutdownNow();
    }
  }

  @Override
  public void review( PullRequest pullRequest, String headCommit, ReviewAction action, String comment,
      ServerLogin login ) throws IOException, InterruptedException {
    JsonObject participant = new JsonObject();
    participant.addProperty("status", switch (action) {
      case APPROVE -> "APPROVED";
      case REQUEST_CHANGES -> "NEEDS_WORK";
      case WITHDRAW -> "UNAPPROVED";
    });
    if (action != ReviewAction.WITHDRAW) {
      JsonObject current = client.get(URI.create(server + API + resource(pullRequest)), login.asBasic());
      PullRequestServer.checkHeadCommit(headCommit, lastCommit(current));
      // Rejected by Bitbucket if there is a newer commit in the meantime
      participant.addProperty("lastReviewedCommit", headCommit);
    }
    client.put(URI.create(server + API + resource(pullRequest) + "/participants/" + encode(loadUserSlug(login))),
        login.asBasic(), participant);
  }

  /**
   * @return Name of the user in addresses, it may differ from the login.
   */
  private String loadUserSlug( ServerLogin login ) throws IOException, InterruptedException {
    for (JsonObject user : loadPages(API, "users?filter=" + encode(login.user()), login)) {
      if (isUser(user, login)) {
        return JsonClient.text(user, "slug");
      }
    }
    throw new IOException("User " + login.user() + " was not found.");
  }

  /**
   * The mail address can be used as login as well.
   */
  private static boolean isUser( JsonObject user, ServerLogin login ) {
    return login.user().equalsIgnoreCase(JsonClient.text(user, "name"))
        || login.user().equalsIgnoreCase(JsonClient.text(user, "emailAddress"));
  }

  @Override
  public void merge( PullRequest pullRequest, String headCommit, MergeRequest request, ServerLogin login )
    throws IOException, InterruptedException {
    URI uri = URI.create(server + API + resource(pullRequest));
    JsonObject current = client.get(uri, login.asBasic());
    PullRequestServer.checkHeadCommit(headCommit, lastCommit(current));
    JsonObject merge = new JsonObject();
    merge.addProperty("strategyId", request.method().id());
    if (request.method().messageType() != MessageType.NONE && !request.message().isBlank()) {
      merge.addProperty("message", request.message().strip());
    }
    // Merge checks can't be bypassed, Bitbucket rejects the request
    client.post(URI.create(uri + "/merge?version=" + current.get("version").getAsInt()), login.asBasic(), merge);

    if (request.deleteBranch()) {
      try {
        deleteBranch(current.getAsJsonObject("fromRef"), headCommit, login);
      }
      catch (IOException e) {
        throw PullRequestServer.branchNotDeleted(e);
      }
    }
  }

  private void deleteBranch( JsonObject branch, String expectedCommit, ServerLogin login )
    throws IOException, InterruptedException {
    // May be a fork
    JsonObject repository = branch.getAsJsonObject("repository");
    JsonObject deletion = new JsonObject();
    deletion.add("name", branch.get("id"));
    deletion.addProperty("endPoint", expectedCommit);
    client.delete(URI.create(server + BRANCH_API + "projects/"
        + encode(JsonClient.text(repository.getAsJsonObject("project"), "key")) + "/repos/"
        + encode(JsonClient.text(repository, "slug")) + "/branches"), login.asBasic(), deletion);
  }

  private static String repositoryResource( RemoteRepository repository ) {
    return "projects/" + encode(repository.owner()) + "/repos/" + encode(repository.name());
  }

  private static String resource( PullRequest pullRequest ) {
    return repositoryResource(pullRequest.repository()) + "/pull-requests/" + pullRequest.number();
  }

  private static String lastCommit( JsonObject pullRequest ) {
    return pullRequest.getAsJsonObject("fromRef").get("latestCommit").getAsString();
  }

  private static MergeOptions toMergeOptions( JsonObject settings ) {
    JsonObject configuration = settings.getAsJsonObject("mergeConfig");
    List<MergeMethod> methods = new ArrayList<>();
    for (JsonElement element : configuration.getAsJsonArray("strategies")) {
      JsonObject strategy = element.getAsJsonObject();
      if (strategy.get("enabled").getAsBoolean()) {
        String id = JsonClient.text(strategy, "id");
        methods.add(new MergeMethod(id, JsonClient.text(strategy, "name"),
            FAST_FORWARD_ONLY.contains(id) ? MessageType.NONE : MessageType.WITHOUT_SUBJECT, ""));
      }
    }
    String defaultMethod = JsonClient.text(configuration.getAsJsonObject("defaultStrategy"), "id");
    methods.sort(Comparator.comparing(method -> !method.id().equals(defaultMethod)));
    return new MergeOptions(methods, BranchDeletion.OPTIONAL);
  }

  private static <T> T get( Future<T> response, T defaultValue, String name, List<String> problems )
    throws InterruptedException {
    try {
      return response.get();
    }
    catch (ExecutionException e) {
      Throwable cause = e.getCause();
      problems.add(name + ": " + (cause instanceof IOException ? cause.getMessage() : cause.toString()));
      return defaultValue;
    }
  }

  private static List<Reviewer> toReviewers( JsonObject details ) {
    List<Reviewer> reviewers = new ArrayList<>();
    for (JsonElement element : details.getAsJsonArray("reviewers")) {
      JsonObject reviewer = element.getAsJsonObject();
      reviewers.add(new Reviewer(displayName(reviewer.getAsJsonObject("user")), toReviewStatus(reviewer)));
    }
    return reviewers;
  }

  private static ReviewStatus toReviewStatus( JsonObject participant ) {
    return switch (JsonClient.text(participant, "status")) {
      case "APPROVED" -> ReviewStatus.APPROVED;
      case "NEEDS_WORK" -> ReviewStatus.CHANGES_REQUESTED;
      default -> ReviewStatus.PENDING;
    };
  }

  private static ReviewStatus toMyReview( JsonObject details, ServerLogin login ) {
    for (String role : List.of("reviewers", "participants")) {
      if (details.get(role) instanceof JsonArray participants) {
        for (JsonElement element : participants) {
          JsonObject participant = element.getAsJsonObject();
          ReviewStatus status = toReviewStatus(participant);
          if (status != ReviewStatus.PENDING && isUser(participant.getAsJsonObject("user"), login)) {
            return status;
          }
        }
      }
    }
    return null;
  }

  private static Mergeability toMergeability( JsonObject merge ) {
    List<String> reasons = new ArrayList<>();
    if (merge.get("vetoes") instanceof JsonArray vetoes) {
      for (JsonElement element : vetoes) {
        String message = JsonClient.text(element.getAsJsonObject(), "detailedMessage");
        reasons.add(message.isEmpty() ? JsonClient.text(element.getAsJsonObject(), "summaryMessage") : message);
      }
    }
    MergeState state = merge.get("conflicted").getAsBoolean() ? MergeState.CONFLICTS
        : merge.get("canMerge").getAsBoolean() ? MergeState.MERGEABLE : MergeState.BLOCKED;
    return new Mergeability(state, reasons);
  }

  private static Check toCheck( JsonObject build ) {
    String name = JsonClient.text(build, "name");
    return new Check(name.isEmpty() ? JsonClient.text(build, "key") : name, switch (JsonClient.text(build, "state")) {
      case "SUCCESSFUL" -> CheckState.SUCCESSFUL;
      case "FAILED" -> CheckState.FAILED;
      case "INPROGRESS" -> CheckState.RUNNING;
      case "CANCELLED" -> CheckState.CANCELLED;
      default -> CheckState.UNKNOWN;
    }, JsonClient.text(build, "url"));
  }

  private static List<CommentThread> toThreads( List<JsonObject> activities ) {
    List<CommentThread> threads = new ArrayList<>();
    Set<Long> known = new HashSet<>();
    // Newest activities are first
    for (int i = activities.size() - 1; i >= 0; i--) {
      JsonObject activity = activities.get(i);
      if (!"COMMENTED".equals(JsonClient.text(activity, "action"))
          || !"ADDED".equals(JsonClient.text(activity, "commentAction"))) {
        continue;
      }
      JsonObject comment = activity.getAsJsonObject("comment");
      List<Comment> comments = new ArrayList<>();
      addComments(comment, comments, known);
      // Replies are already part of their thread
      if (!comments.isEmpty()) {
        boolean resolved = "RESOLVED".equals(JsonClient.text(comment, "state"))
            || "true".equals(JsonClient.text(comment, "threadResolved"));
        threads.add(new CommentThread(location(activity), resolved, comments));
      }
    }
    return threads;
  }

  private static void addComments( JsonObject comment, List<Comment> comments, Set<Long> known ) {
    if (known.add(comment.get("id").getAsLong())) {
      comments.add(new Comment(displayName(comment.getAsJsonObject("author")),
          Instant.ofEpochMilli(comment.get("createdDate").getAsLong()),
          Markdown.toHtml(JsonClient.text(comment, "text"))));
      if (comment.get("comments") instanceof JsonArray replies) {
        replies.forEach(reply -> addComments(reply.getAsJsonObject(), comments, known));
      }
    }
  }

  private static String location( JsonObject activity ) {
    if (!(activity.get("commentAnchor") instanceof JsonObject anchor)) {
      return "";
    }
    // Comments on whole files have no line
    String line = JsonClient.text(anchor, "line");
    return JsonClient.text(anchor, "path") + (line.isEmpty() ? "" : ":" + line)
        + ("true".equals(JsonClient.text(anchor, "orphaned")) ? " (outdated)" : "");
  }

  private static Commit toCommit( JsonObject commit, String pullRequestURL ) {
    return new Commit(JsonClient.text(commit, "displayId"),
        JsonClient.text(commit, "message").lines().findFirst().orElse(""),
        displayName(commit.getAsJsonObject("author")),
        Instant.ofEpochMilli(commit.get("authorTimestamp").getAsLong()),
        pullRequestURL + "/commits/" + JsonClient.text(commit, "id"));
  }

  /**
   * Authors of commits only have a display name if they are users of Bitbucket.
   */
  private static String displayName( JsonObject user ) {
    String displayName = JsonClient.text(user, "displayName");
    return displayName.isEmpty() ? JsonClient.text(user, "name") : displayName;
  }

  /**
   * @param resource Resource with parameters, ends with ? if there are none.
   */
  private List<JsonObject> loadPages( String api, String resource, ServerLogin login ) throws IOException, InterruptedException {
    List<JsonObject> values = new ArrayList<>();
    int start = 0;
    boolean lastPage;
    do {
      JsonObject page = client.get(URI.create(server + api + resource + "&limit=100&start=" + start),
          login.asBasic());
      for (JsonElement value : page.getAsJsonArray("values")) {
        values.add(value.getAsJsonObject());
      }
      lastPage = page.get("isLastPage").getAsBoolean();
      if (!lastPage) {
        int nextStart = page.get("nextPageStart").getAsInt();
        if (nextStart <= start) {
          throw new IOException("Server always returns the same page.");
        }
        start = nextStart;
      }
    }
    while (!lastPage);
    return values;
  }

  private static String encode( String pathSegment ) {
    return URLEncoder.encode(pathSegment, StandardCharsets.UTF_8).replace("+", "%20");
  }

  private static Set<String> keys( List<JsonObject> pullRequests ) {
    Set<String> keys = new HashSet<>();
    pullRequests.forEach(pullRequest -> keys.add(key(pullRequest)));
    return keys;
  }

  /**
   * IDs of pull requests are only unique within their repository.
   */
  private static String key( JsonObject pullRequest ) {
    return repositoryID(pullRequest, "toRef") + "#" + pullRequest.get("id").getAsInt();
  }

  private static int repositoryID( JsonObject pullRequest, String ref ) {
    return pullRequest.getAsJsonObject(ref).getAsJsonObject("repository").get("id").getAsInt();
  }

  private PullRequest toPullRequest( RemoteRepository repository, JsonObject pullRequest,
      Set<String> createdByMe, Set<String> waitingForMyReview, Map<String, Checks> checks ) {
    String key = key(pullRequest);
    // Drafts are supported since Bitbucket 8.18
    boolean draft = pullRequest.has("draft") && pullRequest.get("draft").getAsBoolean();
    boolean fromFork = repositoryID(pullRequest, "fromRef") != repositoryID(pullRequest, "toRef");
    JsonObject author = pullRequest.getAsJsonObject("author").getAsJsonObject("user");
    String picture = JsonClient.text(author, "avatarUrl");
    int comments = pullRequest.get("properties") instanceof JsonObject properties ? count(properties, "commentCount") : 0;
    PullRequestSummary summary = new PullRequestSummary(List.of(), reviewers(pullRequest, ReviewStatus.APPROVED),
        reviewers(pullRequest, ReviewStatus.CHANGES_REQUESTED),
        checks.getOrDefault(lastCommit(pullRequest), PullRequestSummary.EMPTY.checks()), comments);
    return new PullRequest(repository, pullRequest.get("id").getAsInt(), pullRequest.get("title").getAsString(),
        displayName(author),
        pullRequest.getAsJsonObject("fromRef").get("displayId").getAsString(),
        pullRequest.getAsJsonObject("toRef").get("displayId").getAsString(),
        Instant.ofEpochMilli(pullRequest.get("updatedDate").getAsLong()), draft, fromFork,
        pullRequest.getAsJsonObject("links").getAsJsonArray("self").get(0).getAsJsonObject().get("href").getAsString(),
        createdByMe.contains(key), waitingForMyReview.contains(key),
        Instant.ofEpochMilli(pullRequest.get("createdDate").getAsLong()),
        // May only be a path
        picture.isEmpty() ? "" : server.resolve(picture).toString(), summary);
  }

  private static List<String> reviewers( JsonObject pullRequest, ReviewStatus status ) {
    return toReviewers(pullRequest).stream().filter(reviewer -> reviewer.status() == status).map(Reviewer::name).toList();
  }
}
