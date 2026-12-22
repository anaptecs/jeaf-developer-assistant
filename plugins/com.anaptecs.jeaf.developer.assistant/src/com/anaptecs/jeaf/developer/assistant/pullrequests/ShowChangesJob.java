package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.List;

import org.eclipse.compare.CompareUI;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.ui.PlatformUI;

/**
 * Shows the changes of a pull request in the compare editor. The work tree is not changed.
 */
final class ShowChangesJob extends Job {
  private final PullRequest pullRequest;

  private final LocalRepository local;

  private final Logins logins;

  ShowChangesJob( PullRequest pullRequest, LocalRepository local, Logins logins ) {
    super("Loading changes of #" + pullRequest.number());
    this.pullRequest = pullRequest;
    this.local = local;
    this.logins = logins;
    // Shows progress and errors in a dialog
    setUser(true);
  }

  @Override
  protected IStatus run( IProgressMonitor monitor ) {
    try {
      PullRequestBranch branch = new PullRequestBranch(pullRequest, local);
      branch.fetch(logins);
      List<DiffEntry> changes = branch.changes();
      if (monitor.isCanceled()) {
        return Status.CANCEL_STATUS;
      }
      PlatformUI.getWorkbench().getDisplay()
          .asyncExec(( ) -> CompareUI.openCompareEditor(new ChangesInput(pullRequest, local, changes)));
      return Status.OK_STATUS;
    }
    catch (IOException | GitAPIException e) {
      return new Status(IStatus.ERROR, PullRequestsView.PLUGIN_ID, e.getMessage(), e);
    }
  }
}
