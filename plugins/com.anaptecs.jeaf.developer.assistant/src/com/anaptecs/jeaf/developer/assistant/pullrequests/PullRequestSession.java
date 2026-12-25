package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.ISchedulingRule;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.ui.PlatformUI;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;

/**
 * Pull request that is shown in an editor with the current state on the server.
 */
final class PullRequestSession {
  /**
   * Changes of one pull request are executed one after the other, so that the last details are the current ones.
   */
  private static final class Rule implements ISchedulingRule {
    @Override
    public boolean contains( ISchedulingRule rule ) {
      return rule == this;
    }

    @Override
    public boolean isConflicting( ISchedulingRule rule ) {
      return rule == this;
    }
  }

  private final PullRequest pullRequest;

  private final PullRequestLoader loader;

  private final Runnable changeListener;

  private final List<Runnable> listeners = new ArrayList<>();

  private final ISchedulingRule rule = new Rule();

  private Loaded<PullRequestDetails> details = Loaded.loading();

  private Loaded<List<ChangedFile>> files = Loaded.loading();

  /**
   * Commit of the shown changes or <code>null</code> if nothing could be loaded.
   */
  private String openedCommit;

  /**
   * Fetches the shown changes if they turn out to be outdated, <code>null</code> if they were already fetched.
   */
  private Runnable fetch;

  private boolean idle = true;

  private boolean disposed;

  /**
   * @param changeListener Called after the pull request may have been changed on the server.
   */
  PullRequestSession( PullRequest pullRequest, PullRequestLoader loader, Runnable changeListener ) {
    this.pullRequest = pullRequest;
    this.loader = loader;
    this.changeListener = changeListener;
  }

  /**
   * Loads details and changes independently of each other. The work tree is not changed.
   */
  void load( LocalRepository local, Logins logins ) {
    Job detailsJob = Job.create("Loading pull request #" + pullRequest.number(), monitor -> {
      Loaded<PullRequestDetails> loaded = Loaded.of(( ) -> loader.loadDetails(pullRequest));
      runInUI(( ) -> setDetails(loaded));
      return Status.OK_STATUS;
    });
    detailsJob.setRule(rule);
    detailsJob.schedule();
    loadChanges(new PullRequestBranch(pullRequest, local), logins, false);
  }

  /**
   * @param alwaysFetch <code>false</code> to fetch only if the commits known from the list don't exist locally.
   */
  private void loadChanges( PullRequestBranch branch, Logins logins, boolean alwaysFetch ) {
    Job.create("Loading changes of pull request #" + pullRequest.number(), monitor -> {
      AtomicReference<String> headCommit = new AtomicReference<>();
      AtomicBoolean fetched = new AtomicBoolean();
      Loaded<List<ChangedFile>> loaded = Loaded.of(( ) -> {
        if (alwaysFetch || !branch.isFetched(pullRequest.sourceCommit(), pullRequest.targetCommit())) {
          branch.fetch(logins);
          fetched.set(true);
        }
        headCommit.set(branch.headCommit());
        return branch.changes();
      });
      runInUI(( ) -> {
        if (loaded.error() == null && !fetched.get()) {
          fetch = ( ) -> loadChanges(branch, logins, true);
        }
        if (!isShown(loaded, headCommit.get())) {
          setFiles(loaded, headCommit.get());
        }
      });
      return Status.OK_STATUS;
    }).schedule();
  }

  private boolean isShown( Loaded<List<ChangedFile>> loaded, String commit ) {
    List<ChangedFile> shown = files.value();
    List<ChangedFile> current = loaded.value();
    return shown != null && current != null && shown.size() == current.size() && commit.equals(openedCommit)
        && IntStream.range(0, shown.size()).allMatch(i -> shown.get(i).isSameChange(current.get(i)));
  }

  /**
   * The list may be older than the details, so that changes without the last commits are shown.
   */
  private void updateOutdatedChanges( ) {
    PullRequestDetails current = details.value();
    if (fetch == null || current == null || files.isLoading()) {
      return;
    }
    boolean newCommits = !current.headCommit().equals(pullRequest.sourceCommit());
    if (current.open() && (newCommits || !current.targetCommit().equals(pullRequest.targetCommit()))) {
      if (newCommits) {
        files = Loaded.loading();
        openedCommit = null;
      }
      fetch.run();
    }
    fetch = null;
  }

  private static void runInUI( Runnable task ) {
    PlatformUI.getWorkbench().getDisplay().asyncExec(task);
  }

  /**
   * @param commit Commit of the changes or <code>null</code> if they could not be loaded.
   */
  void setFiles( Loaded<List<ChangedFile>> newFiles, String commit ) {
    files = newFiles;
    openedCommit = commit;
    updateOutdatedChanges();
    updateOpenedCommit();
    notifyListeners();
  }

  /**
   * Without changes, new commits are detected by means of the details that were loaded first.
   */
  private void updateOpenedCommit( ) {
    if (openedCommit == null && !files.isLoading() && details.value() != null) {
      openedCommit = details.value().headCommit();
    }
  }

  PullRequest pullRequest( ) {
    return pullRequest;
  }

  Loaded<PullRequestDetails> details( ) {
    return details;
  }

  Loaded<List<ChangedFile>> files( ) {
    return files;
  }

  /**
   * @return <code>false</code> while the pull request is reviewed, merged or loaded.
   */
  boolean isIdle( ) {
    return idle && !details.isLoading() && !files.isLoading();
  }

  boolean isGitHub( ) {
    return pullRequest.repository().serverType() == ServerType.GITHUB;
  }

  /**
   * @return <code>true</code> if the shown changes are no longer complete.
   */
  boolean hasNewCommits( ) {
    return details.value() != null && openedCommit != null && !details.value().headCommit().equals(openedCommit);
  }

  /**
   * @param listener Called after the state has changed.
   */
  void addListener( Runnable listener ) {
    listeners.add(listener);
  }

  void dispose( ) {
    disposed = true;
  }

  void refresh( ) {
    run("Loading", ( ) -> {
    }, error -> {
    });
  }

  /**
   * Changes the pull request, errors are shown in a dialog.
   */
  void change( String name, PullRequestLoader.Change change ) {
    change(name, change, error -> {
    });
  }

  /**
   * @param result Receives the error message or <code>null</code> before the listeners are called.
   */
  void change( String name, PullRequestLoader.Change change, Consumer<String> result ) {
    run(name, ( ) -> loader.change(pullRequest, change), error -> {
      result.accept(error);
      changeListener.run();
    });
  }

  private void run( String name, PullRequestActionJob.Action action, Consumer<String> result ) {
    idle = false;
    notifyListeners();
    PullRequestActionJob job = createJob(name, action, ( newDetails, error ) -> {
      idle = true;
      result.accept(error);
      setDetails(newDetails);
    });
    // Shows progress and errors in a dialog
    job.setUser(true);
    job.schedule();
  }

  /**
   * Changes a comment in the background.
   *
   * @param visible <code>true</code> if the number of comments changes for others.
   * @param result Receives the error message or <code>null</code> before the listeners are called.
   */
  void changeComment( String name, PullRequestLoader.Change change, boolean visible, Consumer<String> result ) {
    PullRequestActionJob job =
        createJob(name, ( ) -> loader.change(pullRequest, change), ( newDetails, error ) -> {
          if (!disposed) {
            result.accept(error);
          }
          setDetails(newDetails);
          if (visible && error == null) {
            changeListener.run();
          }
        });
    job.schedule();
  }

  /**
   * @return Users known by the server, must not be called in the UI thread.
   */
  List<Person> findPeople( String query ) throws IOException, InterruptedException {
    return loader.findPeople(pullRequest, query);
  }

  /**
   * @param result Receives the address of the picture.
   */
  void uploadPicture( byte[] png, Consumer<Loaded<String>> result ) {
    Job.create("Uploading screenshot for pull request #" + pullRequest.number(), monitor -> {
      Loaded<String> address = Loaded.of(( ) -> loader.uploadPicture(pullRequest, png));
      runInUI(( ) -> result.accept(address));
      return Status.OK_STATUS;
    }).schedule();
  }

  private PullRequestActionJob createJob( String name, PullRequestActionJob.Action action,
      PullRequestActionJob.Result result ) {
    PullRequestActionJob job =
        new PullRequestActionJob(name + " pull request #" + pullRequest.number(), pullRequest, loader, action, result);
    job.setRule(rule);
    return job;
  }

  void setDetails( Loaded<PullRequestDetails> newDetails ) {
    details = newDetails;
    updateOutdatedChanges();
    updateOpenedCommit();
    notifyListeners();
    if (!disposed && newDetails.value() != null && newDetails.value().mergeability().state() == MergeState.CHECKING) {
      loadMergeability();
    }
  }

  /**
   * @param result Receives the builds of the commits, not called if the editor was closed.
   */
  void loadBuilds( Collection<String> commits, Consumer<Loaded<List<Check>>> result ) {
    Job.create("Loading builds of pull request #" + pullRequest.number(), monitor -> {
      Loaded<List<Check>> loaded = Loaded.of(( ) -> loader.loadBuilds(pullRequest, commits));
      runInUI(( ) -> {
        if (!disposed) {
          result.accept(loaded);
        }
      });
      return Status.OK_STATUS;
    }).schedule();
  }

  private void loadMergeability( ) {
    Loaded<PullRequestDetails> checkedDetails = details;
    Job.create("Checking pull request #" + pullRequest.number(), monitor -> {
      Loaded<Mergeability> loaded = Loaded.of(( ) -> loader.loadMergeability(pullRequest));
      runInUI(( ) -> {
        // There may be newer details in the meantime
        if (details == checkedDetails) {
          Mergeability mergeability = loaded.error() == null ? loaded.value()
              : new Mergeability(MergeState.UNKNOWN, List.of(loaded.error()));
          details = new Loaded<>(checkedDetails.value().withMergeability(mergeability), null);
          notifyListeners();
        }
      });
      return Status.OK_STATUS;
    }).schedule();
  }

  private void notifyListeners( ) {
    // Editor may be closed in the meantime
    if (!disposed) {
      listeners.forEach(Runnable::run);
    }
  }
}
