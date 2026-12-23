package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.eclipse.core.runtime.jobs.ISchedulingRule;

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

  private Loaded<PullRequestDetails> details;

  /**
   * Commit of the shown changes or <code>null</code> if nothing could be loaded.
   */
  private final String openedCommit;

  private boolean idle = true;

  private boolean disposed;

  /**
   * @param openedCommit Commit of the shown changes or <code>null</code> if they could not be loaded.
   * @param changeListener Called after the pull request may have been changed on the server.
   */
  PullRequestSession( PullRequest pullRequest, PullRequestLoader loader, Loaded<PullRequestDetails> details,
      String openedCommit, Runnable changeListener ) {
    this.pullRequest = pullRequest;
    this.loader = loader;
    this.details = details;
    this.openedCommit =
        openedCommit != null || details.error() != null ? openedCommit : details.value().headCommit();
    this.changeListener = changeListener;
  }

  PullRequest pullRequest( ) {
    return pullRequest;
  }

  Loaded<PullRequestDetails> details( ) {
    return details;
  }

  /**
   * @return <code>false</code> while the pull request is reviewed, merged or loaded.
   */
  boolean isIdle( ) {
    return idle;
  }

  boolean isGitHub( ) {
    return pullRequest.repository().serverType() == ServerType.GITHUB;
  }

  /**
   * @return <code>true</code> if the shown changes are no longer complete.
   */
  boolean hasNewCommits( ) {
    return details.error() == null && openedCommit != null && !details.value().headCommit().equals(openedCommit);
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
      update(newDetails);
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
          update(newDetails);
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

  private PullRequestActionJob createJob( String name, PullRequestActionJob.Action action,
      PullRequestActionJob.Result result ) {
    PullRequestActionJob job =
        new PullRequestActionJob(name + " pull request #" + pullRequest.number(), pullRequest, loader, action, result);
    job.setRule(rule);
    return job;
  }

  private void update( Loaded<PullRequestDetails> newDetails ) {
    details = newDetails;
    notifyListeners();
  }

  private void notifyListeners( ) {
    // Editor may be closed in the meantime
    if (!disposed) {
      listeners.forEach(Runnable::run);
    }
  }
}
