package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Optional;

import org.eclipse.jgit.api.CreateBranchCommand.SetupUpstreamMode;
import org.eclipse.jgit.api.FetchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand.FastForwardMode;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.eclipse.jgit.transport.CredentialItem;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.util.io.DisabledOutputStream;

/**
 * Branch of a pull request in a local repository.
 */
final class PullRequestBranch {
  private static final int TIMEOUT_SECONDS = 60;

  private final PullRequest pullRequest;

  private final LocalRepository local;

  /**
   * Branches of forks don't exist in the repository, therefore the ref that the server provides for the pull request is
   * used.
   */
  private final String remoteRef;

  private final String localBranch;

  PullRequestBranch( PullRequest pullRequest, LocalRepository local ) {
    this.pullRequest = pullRequest;
    this.local = local;
    if (pullRequest.fromFork()) {
      remoteRef = switch (pullRequest.repository().serverType()) {
        case GITHUB -> "refs/pull/" + pullRequest.number() + "/head";
        case BITBUCKET_DATA_CENTER -> "refs/pull-requests/" + pullRequest.number() + "/from";
      };
      localBranch = "pull-requests/" + pullRequest.number();
    }
    else {
      remoteRef = Constants.R_HEADS + pullRequest.sourceBranch();
      localBranch = pullRequest.sourceBranch();
    }
  }

  String localBranch( ) {
    return localBranch;
  }

  /**
   * @return <code>true</code> if the last commits of source and target branch were already fetched.
   */
  boolean isFetched( String sourceCommit, String targetCommit ) throws IOException {
    try (Repository repository = local.open()) {
      return isCommit(repository, trackingRef(localBranch), sourceCommit)
          && isCommit(repository, trackingRef(pullRequest.targetBranch()), targetCommit);
    }
  }

  private static boolean isCommit( Repository repository, String ref, String commit ) throws IOException {
    Ref branch = repository.exactRef(ref);
    return branch != null && branch.getObjectId().name().equals(commit);
  }

  /**
   * Fetches source and target branch.
   */
  void fetch( Logins logins ) throws IOException, GitAPIException {
    try (Repository repository = local.open(); Git git = new Git(repository)) {
      FetchCommand fetch = git.fetch().setRemote(local.remote()).setTimeout(TIMEOUT_SECONDS).setRefSpecs(
          new RefSpec("+" + remoteRef + ":" + trackingRef(localBranch)),
          new RefSpec("+" + Constants.R_HEADS + pullRequest.targetBranch() + ":"
              + trackingRef(pullRequest.targetBranch())));
      URIish uri = new RemoteConfig(repository.getConfig(), local.remote()).getURIs().get(0);
      // Logins for SSH are provided by EGit
      if ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) {
        URI server = pullRequest.repository().server();
        fetch.setCredentialsProvider(new ServerCredentials(server, logins.get(server)));
      }
      fetch.call();
    }
    catch (URISyntaxException e) {
      throw new IOException(e.getMessage(), e);
    }
  }

  /**
   * Checks out the fetched branch. An existing local branch is updated if this is possible without a merge. If local
   * changes are in the way then nothing is changed.
   *
   * @return Hint for the user or empty if the local branch contains all commits of the pull request.
   */
  Optional<String> checkOut( ) throws IOException, GitAPIException {
    try (Repository repository = local.open(); Git git = new Git(repository); RevWalk walk = new RevWalk(repository)) {
      if (!repository.getRepositoryState().canCheckout()) {
        throw new IOException("No branch can be checked out in the current state of the repository: "
            + repository.getRepositoryState().getDescription());
      }
      Ref branch = repository.exactRef(Constants.R_HEADS + localBranch);
      if (branch == null) {
        git.checkout().setCreateBranch(true).setName(localBranch).setStartPoint(trackingRef(localBranch))
            .setUpstreamMode(pullRequest.fromFork() ? SetupUpstreamMode.NOTRACK : SetupUpstreamMode.TRACK).call();
        return Optional.empty();
      }

      RevCommit localCommit = walk.parseCommit(branch.getObjectId());
      RevCommit remoteCommit = walk.parseCommit(repository.resolve(trackingRef(localBranch)));
      boolean upToDate = walk.isMergedInto(remoteCommit, localCommit);
      boolean fastForward = !upToDate && walk.isMergedInto(localCommit, remoteCommit);
      if (branch.getName().equals(repository.getFullBranch())) {
        if (fastForward) {
          fastForward(git, remoteCommit);
        }
      }
      else if (fastForward) {
        // Branch is updated first, so that the files are only changed once
        update(repository, branch.getName(), localCommit, remoteCommit);
        try {
          git.checkout().setName(localBranch).call();
        }
        catch (GitAPIException | RuntimeException e) {
          update(repository, branch.getName(), remoteCommit, localCommit);
          throw e;
        }
      }
      else {
        git.checkout().setName(localBranch).call();
      }
      return upToDate || fastForward ? Optional.empty()
          : Optional.of("The local branch was not updated, because it contains commits that are not part of "
              + local.remote() + "/" + localBranch + ".");
    }
  }

  private static void fastForward( Git git, RevCommit commit ) throws GitAPIException {
    MergeResult result = git.merge().include(commit).setFastForward(FastForwardMode.FF_ONLY).call();
    if (!result.getMergeStatus().isSuccessful()) {
      List<String> conflicts = result.getCheckoutConflicts() != null ? result.getCheckoutConflicts()
          : result.getFailingPaths() != null ? List.copyOf(result.getFailingPaths().keySet()) : List.of();
      throw new CheckoutConflictException(conflicts,
          new org.eclipse.jgit.errors.CheckoutConflictException(conflicts.toArray(String[]::new)));
    }
  }

  private static void update( Repository repository, String ref, ObjectId from, ObjectId to ) throws IOException {
    RefUpdate update = repository.updateRef(ref);
    update.setExpectedOldObjectId(from);
    update.setNewObjectId(to);
    RefUpdate.Result result = update.forceUpdate();
    if (result != RefUpdate.Result.FAST_FORWARD && result != RefUpdate.Result.FORCED) {
      throw new IOException("Unable to update " + ref + ": " + result);
    }
  }

  /**
   * @return Last fetched commit of the source branch.
   */
  String headCommit( ) throws IOException {
    try (Repository repository = local.open()) {
      return repository.resolve(trackingRef(localBranch)).name();
    }
  }

  /**
   * @return Differences between the fetched branch and the commit where it was created from the target branch.
   */
  List<ChangedFile> changes( ) throws IOException {
    try (Repository repository = local.open(); RevWalk walk = new RevWalk(repository);
        DiffFormatter formatter = new DiffFormatter(DisabledOutputStream.INSTANCE)) {
      RevCommit source = walk.parseCommit(repository.resolve(trackingRef(localBranch)));
      RevCommit target = walk.parseCommit(repository.resolve(trackingRef(pullRequest.targetBranch())));
      walk.setRevFilter(RevFilter.MERGE_BASE);
      walk.markStart(source);
      walk.markStart(target);
      RevCommit base = walk.next();
      if (base == null) {
        throw new IOException("Source and target branch have no common history.");
      }
      formatter.setRepository(repository);
      formatter.setDetectRenames(true);
      return formatter.scan(base, source).stream().map(entry -> new ChangedFile(local, entry)).toList();
    }
  }

  private String trackingRef( String branch ) {
    return Constants.R_REMOTES + local.remote() + "/" + branch;
  }

  /**
   * Never sends the login to another server, e.g. because of a redirect.
   */
  private static final class ServerCredentials extends UsernamePasswordCredentialsProvider {
    private final String host;

    ServerCredentials( URI server, ServerLogin login ) {
      super(login.user(), login.password());
      host = server.getHost();
    }

    @Override
    public boolean get( URIish uri, CredentialItem... items ) {
      return host.equalsIgnoreCase(uri.getHost()) && super.get(uri, items);
    }
  }
}
