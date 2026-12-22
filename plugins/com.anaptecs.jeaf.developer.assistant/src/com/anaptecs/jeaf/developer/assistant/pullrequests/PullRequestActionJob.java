package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;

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

  interface Result {
    /**
     * @param error Error message or <code>null</code> if the change was successful.
     */
    void accept( Loaded<PullRequestDetails> details, String error );
  }

  private final PullRequest pullRequest;

  private final PullRequestLoader loader;

  private final Action action;

  private final Result result;

  /**
   * @param result Receives the new details in the UI thread.
   */
  PullRequestActionJob( String name, PullRequest pullRequest, PullRequestLoader loader, Action action,
      Result result ) {
    super(name);
    this.pullRequest = pullRequest;
    this.loader = loader;
    this.action = action;
    this.result = result;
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
    String error = status.isOK() ? null : status.getMessage();
    Loaded<PullRequestDetails> details = Loaded.of(( ) -> loader.loadDetails(pullRequest));
    PlatformUI.getWorkbench().getDisplay().asyncExec(( ) -> result.accept(details, error));
    // Without a dialog, the error is shown by the receiver of the result
    return isUser() ? status : Status.OK_STATUS;
  }
}
