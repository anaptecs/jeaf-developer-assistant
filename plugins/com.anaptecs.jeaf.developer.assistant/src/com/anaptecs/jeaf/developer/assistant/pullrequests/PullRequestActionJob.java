package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.function.Consumer;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.ui.PlatformUI;

/**
 * Changes a pull request on the server and loads its details again, even if the change failed.
 */
final class PullRequestActionJob extends Job {
  interface Action {
    void run( ) throws IOException, InterruptedException;
  }

  private final PullRequest pullRequest;

  private final PullRequestLoader loader;

  private final Action action;

  private final Consumer<Loaded<PullRequestDetails>> result;

  /**
   * @param result Receives the new details in the UI thread.
   */
  PullRequestActionJob( String name, PullRequest pullRequest, PullRequestLoader loader, Action action,
      Consumer<Loaded<PullRequestDetails>> result ) {
    super(name);
    this.pullRequest = pullRequest;
    this.loader = loader;
    this.action = action;
    this.result = result;
    // Shows progress and errors in a dialog
    setUser(true);
  }

  @Override
  protected IStatus run( IProgressMonitor monitor ) {
    IStatus status = Status.OK_STATUS;
    try {
      action.run();
    }
    // Runtime exceptions are caused by answers with an unexpected structure
    catch (IOException | RuntimeException e) {
      status = new Status(IStatus.ERROR, PullRequestsView.PLUGIN_ID,
          e.getMessage() != null ? e.getMessage() : e.toString(), e);
    }
    catch (InterruptedException e) {
      status = Status.CANCEL_STATUS;
    }
    Loaded<PullRequestDetails> details = Loaded.of(( ) -> loader.loadDetails(pullRequest));
    PlatformUI.getWorkbench().getDisplay().asyncExec(( ) -> result.accept(details));
    return status;
  }
}
