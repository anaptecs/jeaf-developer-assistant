package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

  /**
   * Adds the addresses of the pictures of users to the answers.
   */
  private static final String PICTURES = "avatarSize=64";

  private static final int PARALLEL_REQUESTS = 6;

  private static final int COMMITS_PER_REQUEST = 100;

  /**
   * Every commit needs an own request.
   */
  private static final int MAX_COMMITS_WITH_BUILDS = 50;

  private static final int MAX_PEOPLE = 10;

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
        requests.add(( ) -> loadPages(API, repositoryResource(repository) + "/pull-requests?state=OPEN&" + PICTURES, login));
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
      Map<JsonObject, Builds> builds = loadBuilds(pullRequests, login, executor, problems);
      return pullRequests.entrySet().stream().map(
          entry -> toPullRequest(entry.getValue(), entry.getKey(), createdByMe, waitingForMyReview, builds)).toList();
    }
    finally {
      executor.shutdownNow();
    }
  }

  /**
   * @return Builds of all commits, pull requests are missing if their builds could not be loaded.
   */
  private Map<JsonObject, Builds> loadBuilds( Map<JsonObject, RemoteRepository> pullRequests, ServerLogin login,
      ExecutorService executor, Consumer<String> problems ) throws InterruptedException {
    Map<JsonObject, Future<List<String>>> responses = new LinkedHashMap<>();
    pullRequests.forEach(( pullRequest, repository ) -> responses.put(pullRequest, executor.submit(( ) -> commitIDs(
        loadPages(API, repositoryResource(repository) + "/pull-requests/" + pullRequest.get("id").getAsInt() + "/commits?",
            login)))));

    List<String> errors = new ArrayList<>();
    Map<JsonObject, List<String>> commits = new LinkedHashMap<>();
    for (Map.Entry<JsonObject, Future<List<String>>> entry : responses.entrySet()) {
      List<String> ids = get(entry.getValue(), null, "Builds are missing", errors);
      if (ids != null) {
        commits.put(entry.getKey(), ids);
      }
    }
    List<String> allCommits = commits.values().stream().flatMap(List::stream).distinct().toList();
    Map<String, Builds> buildsByCommit =
        get(executor.submit(( ) -> countBuilds(allCommits, login)), null, "Builds are missing", errors);
    errors.stream().distinct().forEach(problems);

    Map<JsonObject, Builds> builds = new HashMap<>();
    if (buildsByCommit != null) {
      commits.forEach(( pullRequest, ids ) -> builds.put(pullRequest, ids.stream().filter(buildsByCommit::containsKey)
          .map(buildsByCommit::get)
          // Newest commits are first
          .reduce(( newer, older ) -> new Builds(newer.count() + older.count(), newer.latest())).orElse(Builds.NONE)));
    }
    return builds;
  }

  private static List<String> commitIDs( List<JsonObject> commits ) {
    return commits.stream().map(commit -> JsonClient.text(commit, "id")).toList();
  }

  /**
   * @return Builds by commit, commits without builds are missing.
   */
  private Map<String, Builds> countBuilds( List<String> commits, ServerLogin login ) throws IOException, InterruptedException {
    Map<String, Builds> builds = new HashMap<>();
    for (int i = 0; i < commits.size(); i += COMMITS_PER_REQUEST) {
      JsonArray part = new JsonArray();
      commits.subList(i, Math.min(i + COMMITS_PER_REQUEST, commits.size())).forEach(part::add);
      JsonObject response = client.post(URI.create(server + BUILD_STATUS_API + "commits/stats"), login.asBasic(), part);
      for (Map.Entry<String, JsonElement> entry : response.entrySet()) {
        Builds commitBuilds = toBuilds(entry.getValue().getAsJsonObject());
        if (commitBuilds.count() > 0) {
          builds.put(entry.getKey(), commitBuilds);
        }
      }
    }
    return builds;
  }

  private static Builds toBuilds( JsonObject statistics ) {
    int failed = count(statistics, "failed") + count(statistics, "cancelled");
    int running = count(statistics, "inProgress") + count(statistics, "unknown");
    int count = count(statistics, "successful") + failed + running;
    return count == 0 ? Builds.NONE : new Builds(count,
        failed > 0 ? CheckState.FAILED : running > 0 ? CheckState.RUNNING : CheckState.SUCCESSFUL);
  }

  private static int count( JsonObject object, String name ) {
    return object.has(name) ? object.get(name).getAsInt() : 0;
  }

  @Override
  public PullRequestDetails loadDetails( PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException {
    String resource = resource(pullRequest);
    JsonObject details = client.get(URI.create(server + API + resource + "?" + PICTURES), login.asBasic());
    String lastCommit = lastCommit(details);
    MergeState mergeState = switch (JsonClient.text(details, "state")) {
      case "MERGED" -> MergeState.MERGED;
      case "DECLINED" -> MergeState.CLOSED;
      default -> MergeState.CHECKING;
    };

    ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS);
    try {
      Future<MergeOptions> mergeOptions = executor.submit(( ) -> toMergeOptions(client.get(
          URI.create(server + API + repositoryResource(pullRequest.repository()) + "/settings/pull-requests"),
          login.asBasic())));
      Future<List<Check>> checks =
          executor.submit(( ) -> loadChecks(lastCommit, false, login));
      Future<List<CommentThread>> threads =
          executor.submit(( ) -> toThreads(loadPages(API, resource + "/activities?" + PICTURES, login), login));
      Future<List<JsonObject>> drafts = executor.submit(( ) -> loadPages(API, resource + "/review?" + PICTURES, login));
      Future<List<JsonObject>> commitData = executor.submit(( ) -> loadPages(API, resource + "/commits?" + PICTURES, login));

      List<String> problems = new ArrayList<>();
      List<CommentThread> allThreads = addDrafts(get(threads, List.of(), "Comments", problems),
          get(drafts, List.of(), "Collected comments", problems), login);
      List<JsonObject> commits = get(commitData, List.of(), "Commits", problems);
      List<Check> allChecks = new ArrayList<>(get(checks, List.of(), "Builds", problems));
      Map<String, Builds> earlierBuilds = countEarlierBuilds(
          commitIDs(commits).stream().filter(id -> !id.equals(lastCommit)).toList(), login, problems);
      if (allChecks.isEmpty() && !earlierBuilds.isEmpty()) {
        // The newest build is always shown
        String newest = earlierBuilds.keySet().iterator().next();
        allChecks.addAll(get(executor.submit(( ) -> loadChecks(newest, true, login)), List.of(), "Builds", problems));
        earlierBuilds.remove(newest);
      }
      boolean reviewStarted =
          allThreads.stream().flatMap(thread -> thread.comments().stream()).anyMatch(Comment::draft);
      return new PullRequestDetails(
          toText(JsonClient.text(details, "description")), lastCommit,
          lastCommit(details, "toRef"), toReviewers(details),
          toMyReview(details, login), new Mergeability(mergeState, List.of()),
          get(mergeOptions, null, "Merge options", problems),
          allChecks, earlierBuilds, allThreads,
          commits.stream().map(commit -> toCommit(commit, pullRequest.webURL())).toList(), toPeople(details), reviewStarted,
          problems.stream().distinct().toList());
    }
    finally {
      executor.shutdownNow();
    }
  }

  @Override
  public Mergeability loadMergeability( PullRequest pullRequest, ServerLogin login )
    throws IOException, InterruptedException {
    return toMergeability(client.get(URI.create(server + API + resource(pullRequest) + "/merge"), login.asBasic()));
  }

  /**
   * The REST API doesn't support it.
   */
  @Override
  public String uploadPicture( PullRequest pullRequest, byte[] png, ServerLogin login ) throws IOException {
    throw new IOException("On Bitbucket, screenshots can only be added on the website.");
  }

  @Override
  public void addComment( PullRequest pullRequest, String headCommit, NewComment comment, ServerLogin login )
    throws IOException, InterruptedException {
    URI uri = URI.create(server + API + resource(pullRequest));
    PullRequestServer.checkHeadCommit(headCommit, lastCommit(client.get(uri, login.asBasic())));
    Anchor anchor = comment.anchor();
    Map<Side, Set<Integer>> changedLines = loadChangedLines(uri, comment, login);
    JsonObject jsonAnchor = new JsonObject();
    jsonAnchor.addProperty("diffType", "EFFECTIVE");
    jsonAnchor.addProperty("path", anchor.path());
    if (!comment.previousPath().equals(anchor.path())) {
      jsonAnchor.addProperty("srcPath", comment.previousPath());
    }
    jsonAnchor.addProperty("line", anchor.line());
    jsonAnchor.addProperty("lineType", lineType(anchor.side(), anchor.line(), changedLines));
    jsonAnchor.addProperty("fileType", anchor.side() == Side.OLD ? "FROM" : "TO");
    if (anchor.isRange()) {
      JsonObject start = new JsonObject();
      start.addProperty("startLine", anchor.startLine());
      start.addProperty("startLineType", lineType(anchor.startSide(), anchor.startLine(), changedLines));
      jsonAnchor.add("multilineMarker", start);
    }
    JsonObject body = createComment(comment.text(), comment.draft());
    body.add("anchor", jsonAnchor);
    client.post(URI.create(uri + "/comments"), login.asBasic(), body);
  }

  private static JsonObject createComment( String text, boolean draft ) {
    JsonObject comment = new JsonObject();
    comment.addProperty("text", text);
    if (draft) {
      comment.addProperty("state", "PENDING");
    }
    return comment;
  }

  private static String lineType( Side side, int line, Map<Side, Set<Integer>> changedLines ) {
    return !changedLines.get(side).contains(line) ? "CONTEXT" : side == Side.OLD ? "REMOVED" : "ADDED";
  }

  /**
   * The type of a line has to match the changes calculated by Bitbucket, they may differ from the ones of JGit.
   */
  private Map<Side, Set<Integer>> loadChangedLines( URI pullRequest, NewComment comment, ServerLogin login )
    throws IOException, InterruptedException {
    String path = Stream.of(comment.anchor().path().split("/")).map(BitbucketServer::encode)
        .collect(Collectors.joining("/"));
    JsonObject response = client.get(URI.create(pullRequest + "/diff/" + path
        + "?contextLines=0&withComments=false&srcPath=" + encode(comment.previousPath())), login.asBasic());
    Map<Side, Set<Integer>> lines = Map.of(Side.OLD, new HashSet<>(), Side.NEW, new HashSet<>());
    for (JsonObject diff : objects(response, "diffs")) {
      for (JsonObject hunk : objects(diff, "hunks")) {
        for (JsonObject segment : objects(hunk, "segments")) {
          String type = JsonClient.text(segment, "type");
          for (JsonObject line : objects(segment, "lines")) {
            if ("REMOVED".equals(type)) {
              lines.get(Side.OLD).add(line.get("source").getAsInt());
            }
            else if ("ADDED".equals(type)) {
              lines.get(Side.NEW).add(line.get("destination").getAsInt());
            }
          }
        }
      }
    }
    return lines;
  }

  /**
   * @return Entries of an optional array.
   */
  private static List<JsonObject> objects( JsonObject parent, String name ) {
    List<JsonObject> objects = new ArrayList<>();
    if (parent.get(name) instanceof JsonArray values) {
      values.forEach(value -> objects.add(value.getAsJsonObject()));
    }
    return objects;
  }

  @Override
  public void reply( PullRequest pullRequest, String threadID, String text, boolean draft, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject parent = new JsonObject();
    parent.addProperty("id", Long.valueOf(threadID));
    JsonObject reply = createComment(text, draft);
    reply.add("parent", parent);
    client.post(URI.create(server + API + resource(pullRequest) + "/comments"), login.asBasic(), reply);
  }

  @Override
  public void editComment( PullRequest pullRequest, CommentKind kind, String commentID, String text, ServerLogin login )
    throws IOException, InterruptedException {
    URI uri = commentURI(pullRequest, commentID);
    JsonObject change = new JsonObject();
    change.addProperty("text", text);
    change.add("version", client.get(uri, login.asBasic()).get("version"));
    client.put(uri, login.asBasic(), change);
  }

  @Override
  public void deleteComment( PullRequest pullRequest, CommentKind kind, String commentID, ServerLogin login )
    throws IOException, InterruptedException {
    URI uri = commentURI(pullRequest, commentID);
    int version = client.get(uri, login.asBasic()).get("version").getAsInt();
    client.delete(URI.create(uri + "?version=" + version), login.asBasic());
  }

  @Override
  public void resolve( PullRequest pullRequest, String threadID, boolean resolved, ServerLogin login )
    throws IOException, InterruptedException {
    URI uri = commentURI(pullRequest, threadID);
    JsonObject comment = client.get(uri, login.asBasic());
    JsonObject change = new JsonObject();
    if ("BLOCKER".equals(JsonClient.text(comment, "severity"))) {
      // Task
      change.addProperty("state", resolved ? "RESOLVED" : "OPEN");
    }
    else {
      change.addProperty("threadResolved", resolved);
    }
    change.add("version", comment.get("version"));
    client.put(uri, login.asBasic(), change);
  }

  private URI commentURI( PullRequest pullRequest, String commentID ) {
    return URI.create(server + API + resource(pullRequest) + "/comments/" + encode(commentID));
  }

  @Override
  public void review( PullRequest pullRequest, String headCommit, ReviewAction action, String comment,
      boolean reviewStarted, ServerLogin login ) throws IOException, InterruptedException {
    URI uri = URI.create(server + API + resource(pullRequest));
    if (action != ReviewAction.WITHDRAW) {
      JsonObject current = client.get(uri, login.asBasic());
      if (action != ReviewAction.COMMENT) {
        PullRequestServer.checkHeadCommit(headCommit, lastCommit(current));
      }
      if (reviewStarted) {
        client.put(URI.create(uri + "/review?version=" + current.get("version").getAsInt()), login.asBasic(),
            new JsonObject());
      }
    }
    if (action != ReviewAction.COMMENT) {
      changeStatus(uri, headCommit, action, login);
    }
    // At the end, so that it is not sent twice if the user tries again after an error
    if (action != ReviewAction.WITHDRAW && !comment.isEmpty()) {
      client.post(URI.create(uri + "/comments"), login.asBasic(), createComment(comment, false));
    }
  }

  private void changeStatus( URI uri, String headCommit, ReviewAction action, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject participant = new JsonObject();
    participant.addProperty("status", switch (action) {
      case APPROVE -> "APPROVED";
      case REQUEST_CHANGES -> "NEEDS_WORK";
      case WITHDRAW -> "UNAPPROVED";
      case COMMENT -> throw new IllegalArgumentException(action.name());
    });
    if (action != ReviewAction.WITHDRAW) {
      // Rejected by Bitbucket if there is a newer commit in the meantime
      participant.addProperty("lastReviewedCommit", headCommit);
    }
    client.put(URI.create(uri + "/participants/" + encode(loadUserSlug(login))), login.asBasic(), participant);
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
    return lastCommit(pullRequest, "fromRef");
  }

  private static String lastCommit( JsonObject pullRequest, String ref ) {
    return pullRequest.getAsJsonObject(ref).get("latestCommit").getAsString();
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

  private List<Reviewer> toReviewers( JsonObject details ) {
    List<Reviewer> reviewers = new ArrayList<>();
    for (JsonElement element : details.getAsJsonArray("reviewers")) {
      JsonObject reviewer = element.getAsJsonObject();
      reviewers.add(new Reviewer(toUser(reviewer.getAsJsonObject("user")), toReviewStatus(reviewer)));
    }
    return reviewers;
  }

  /**
   * Authors of comments are participants.
   */
  private List<Person> toPeople( JsonObject details ) {
    List<JsonObject> participants = new ArrayList<>();
    if (details.get("author") instanceof JsonObject author) {
      participants.add(author);
    }
    participants.addAll(objects(details, "reviewers"));
    participants.addAll(objects(details, "participants"));
    return participants.stream().map(participant -> toPerson(participant.getAsJsonObject("user"))).distinct().toList();
  }

  private Person toPerson( JsonObject user ) {
    return new Person(JsonClient.text(user, "name"), displayName(user), picture(user));
  }

  @Override
  public List<Person> findPeople( PullRequest pullRequest, String query, ServerLogin login )
    throws IOException, InterruptedException {
    JsonObject page = client.get(
        URI.create(server + API + "users?filter=" + encode(query) + "&limit=" + MAX_PEOPLE + "&" + PICTURES), login.asBasic());
    return objects(page, "values").stream().map(this::toPerson).toList();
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

  private List<Check> loadChecks( String commit, boolean earlier, ServerLogin login ) throws IOException, InterruptedException {
    return loadPages(BUILD_STATUS_API, "commits/" + commit + "?", login).stream().map(build -> toCheck(build, earlier))
        .toList();
  }

  /**
   * @param commits Commits, newest first.
   * @return Commits with builds in the same order.
   */
  private Map<String, Builds> countEarlierBuilds( List<String> commits, ServerLogin login, List<String> problems )
    throws InterruptedException {
    Map<String, Builds> builds = Map.of();
    try {
      builds = countBuilds(commits, login);
    }
    catch (IOException | RuntimeException e) {
      problems.add("Builds: " + (e instanceof IOException ? e.getMessage() : e.toString()));
    }
    List<String> commitsWithBuilds = commits.stream().filter(builds::containsKey).toList();
    if (commitsWithBuilds.size() > MAX_COMMITS_WITH_BUILDS) {
      problems.add("Only builds of the last " + MAX_COMMITS_WITH_BUILDS + " commits are shown.");
    }
    Map<String, Builds> result = new LinkedHashMap<>();
    for (String commit : commitsWithBuilds.subList(0, Math.min(MAX_COMMITS_WITH_BUILDS, commitsWithBuilds.size()))) {
      result.put(commit, builds.get(commit));
    }
    return result;
  }

  @Override
  public List<Check> loadBuilds( Collection<String> commits, ServerLogin login )
    throws IOException, InterruptedException {
    ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_REQUESTS);
    try {
      List<Future<List<Check>>> responses = new ArrayList<>();
      for (String commit : commits) {
        responses.add(executor.submit(( ) -> loadChecks(commit, true, login)));
      }
      List<Check> checks = new ArrayList<>();
      for (Future<List<Check>> response : responses) {
        checks.addAll(response.get());
      }
      return checks;
    }
    catch (ExecutionException e) {
      throw e.getCause() instanceof IOException cause ? cause : new IOException(e.getCause().toString(), e.getCause());
    }
    finally {
      executor.shutdownNow();
    }
  }

  private static Check toCheck( JsonObject build, boolean earlier ) {
    String name = JsonClient.text(build, "name");
    return new Check(name.isEmpty() ? JsonClient.text(build, "key") : name, switch (JsonClient.text(build, "state")) {
      case "SUCCESSFUL" -> CheckState.SUCCESSFUL;
      case "FAILED" -> CheckState.FAILED;
      case "INPROGRESS" -> CheckState.RUNNING;
      case "CANCELLED" -> CheckState.CANCELLED;
      default -> CheckState.UNKNOWN;
    }, JsonClient.text(build, "url"), JsonClient.text(build, "key"),
        build.has("dateAdded") ? Instant.ofEpochMilli(build.get("dateAdded").getAsLong()) : null, earlier);
  }

  private List<CommentThread> toThreads( List<JsonObject> activities, ServerLogin login ) {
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
      addComments(comment, comments, known, login);
      // Replies are already part of their thread
      if (!comments.isEmpty()) {
        threads.add(toThread(comment, activity.get("commentAnchor"), comments));
      }
    }
    return threads;
  }

  private static CommentThread toThread( JsonObject comment, JsonElement anchor, List<Comment> comments ) {
    boolean resolved = "RESOLVED".equals(JsonClient.text(comment, "state"))
        || "true".equals(JsonClient.text(comment, "threadResolved"));
    return new CommentThread(JsonClient.text(comment, "id"),
        anchor instanceof JsonObject jsonAnchor ? toAnchor(jsonAnchor) : null, resolved, comments);
  }

  /**
   * Adds the collected comments of the user, they are not part of the activities.
   */
  private List<CommentThread> addDrafts( List<CommentThread> threads, List<JsonObject> drafts,
      ServerLogin login ) {
    List<CommentThread> result = new ArrayList<>(threads);
    for (JsonObject draft : drafts) {
      List<Comment> comments = new ArrayList<>();
      addComments(draft, comments, new HashSet<>(), login);
      // Replies belong to the thread of their comment
      Set<String> ids = comments.stream().map(Comment::id).collect(Collectors.toCollection(HashSet::new));
      if (draft.get("parent") instanceof JsonObject parent) {
        ids.add(JsonClient.text(parent, "id"));
      }
      Optional<CommentThread> existing = result.stream()
          .filter(thread -> thread.comments().stream().anyMatch(comment -> ids.contains(comment.id()))).findFirst();
      if (existing.isEmpty()) {
        result.add(toThread(draft, draft.get("anchor"), comments));
        continue;
      }
      CommentThread thread = existing.get();
      List<Comment> merged = new ArrayList<>(thread.comments());
      comments.stream().filter(comment -> merged.stream().noneMatch(known -> known.id().equals(comment.id())))
          .forEach(merged::add);
      result.set(result.indexOf(thread), new CommentThread(thread.id(), thread.anchor(), thread.resolved(), merged));
    }
    return result;
  }

  private void addComments( JsonObject comment, List<Comment> comments, Set<Long> known, ServerLogin login ) {
    if (known.add(comment.get("id").getAsLong())) {
      JsonObject author = comment.getAsJsonObject("author");
      comments.add(new Comment(JsonClient.text(comment, "id"), CommentKind.GENERAL, toUser(author), isUser(author, login),
          "PENDING".equals(JsonClient.text(comment, "state")),
          Instant.ofEpochMilli(comment.get("createdDate").getAsLong()), toText(JsonClient.text(comment, "text"))));
      objects(comment, "comments").forEach(reply -> addComments(reply, comments, known, login));
    }
  }

  private static RichText toText( String markdown ) {
    return new RichText(markdown, "");
  }

  private static Anchor toAnchor( JsonObject anchor ) {
    // Comments on whole files have no line
    int line = anchor.has("line") ? anchor.get("line").getAsInt() : 0;
    Side side = "FROM".equals(JsonClient.text(anchor, "fileType")) ? Side.OLD : Side.NEW;
    Side startSide = side;
    int startLine = line;
    if (anchor.get("multilineMarker") instanceof JsonObject start && start.has("startLine")) {
      startLine = start.get("startLine").getAsInt();
      startSide = switch (JsonClient.text(start, "startLineType")) {
        case "REMOVED" -> Side.OLD;
        case "ADDED" -> Side.NEW;
        default -> side;
      };
    }
    return new Anchor(path(anchor), startSide, startLine, side, line,
        "true".equals(JsonClient.text(anchor, "orphaned")));
  }

  /**
   * Depending on the resource, paths are texts or objects.
   */
  private static String path( JsonObject anchor ) {
    if (anchor.get("path") instanceof JsonObject path && path.get("components") instanceof JsonArray components) {
      return components.asList().stream().map(JsonElement::getAsString).collect(Collectors.joining("/"));
    }
    return JsonClient.text(anchor, "path");
  }

  private Commit toCommit( JsonObject commit, String pullRequestURL ) {
    return new Commit(JsonClient.text(commit, "displayId"),
        JsonClient.text(commit, "message").lines().findFirst().orElse(""),
        toUser(commit.getAsJsonObject("author")),
        Instant.ofEpochMilli(commit.get("authorTimestamp").getAsLong()),
        pullRequestURL + "/commits/" + JsonClient.text(commit, "id"));
  }

  private User toUser( JsonObject user ) {
    return new User(displayName(user), picture(user));
  }

  /**
   * @return Address or an empty string if there is no picture.
   */
  private String picture( JsonObject user ) {
    String picture = JsonClient.text(user, "avatarUrl");
    // May only be a path
    return picture.isEmpty() ? "" : server.resolve(picture).toString();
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
      Set<String> createdByMe, Set<String> waitingForMyReview, Map<JsonObject, Builds> builds ) {
    String key = key(pullRequest);
    // Drafts are supported since Bitbucket 8.18
    boolean draft = pullRequest.has("draft") && pullRequest.get("draft").getAsBoolean();
    boolean fromFork = repositoryID(pullRequest, "fromRef") != repositoryID(pullRequest, "toRef");
    JsonObject author = pullRequest.getAsJsonObject("author").getAsJsonObject("user");
    int comments = pullRequest.get("properties") instanceof JsonObject properties ? count(properties, "commentCount") : 0;
    PullRequestSummary summary = new PullRequestSummary(List.of(), reviewers(pullRequest, ReviewStatus.APPROVED),
        reviewers(pullRequest, ReviewStatus.CHANGES_REQUESTED),
        builds.get(pullRequest), comments);
    return new PullRequest(repository, pullRequest.get("id").getAsInt(), pullRequest.get("title").getAsString(),
        displayName(author),
        pullRequest.getAsJsonObject("fromRef").get("displayId").getAsString(),
        pullRequest.getAsJsonObject("toRef").get("displayId").getAsString(), lastCommit(pullRequest),
        lastCommit(pullRequest, "toRef"),
        Instant.ofEpochMilli(pullRequest.get("updatedDate").getAsLong()), draft, fromFork,
        pullRequest.getAsJsonObject("links").getAsJsonArray("self").get(0).getAsJsonObject().get("href").getAsString(),
        createdByMe.contains(key), waitingForMyReview.contains(key),
        Instant.ofEpochMilli(pullRequest.get("createdDate").getAsLong()),
        picture(author), summary);
  }

  private List<String> reviewers( JsonObject pullRequest, ReviewStatus status ) {
    return toReviewers(pullRequest).stream().filter(reviewer -> reviewer.status() == status).map(Reviewer::name).toList();
  }
}
