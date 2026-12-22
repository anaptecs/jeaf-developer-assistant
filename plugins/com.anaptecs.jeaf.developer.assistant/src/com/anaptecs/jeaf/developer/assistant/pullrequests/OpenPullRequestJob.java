package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;

/**
 * Opens an editor with the details and the changes of a pull request. The work tree is not changed.
 */
final class OpenPullRequestJob extends Job {
  private final PullRequest pullRequest;

  private final LocalRepository local;

  private final Logins logins;

  private final PullRequestLoader loader;

  private final Runnable changeListener;

  /**
   * @param changeListener Called after the pull request may have been changed in the editor.
   */
  OpenPullRequestJob( PullRequest pullRequest, LocalRepository local, Logins logins, PullRequestLoader loader,
      Runnable changeListener ) {
    super("Loading pull request #" + pullRequest.number());
    this.pullRequest = pullRequest;
    this.local = local;
    this.logins = logins;
    this.loader = loader;
    this.changeListener = changeListener;
    // Shows progress in a dialog
    setUser(true);
  }

  @Override
  protected IStatus run( IProgressMonitor monitor ) {
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      CompletableFuture<Loaded<PullRequestDetails>> loadDetails =
          CompletableFuture.supplyAsync(( ) -> Loaded.of(( ) -> loader.loadDetails(pullRequest)), executor);
      AtomicReference<String> headCommit = new AtomicReference<>();
      Loaded<List<ChangedFile>> changes = Loaded.of(( ) -> {
        PullRequestBranch branch = new PullRequestBranch(pullRequest, local);
        branch.fetch(logins);
        headCommit.set(branch.headCommit());
        return branch.changes();
      });
      Loaded<PullRequestDetails> details = loadDetails.join();
      if (monitor.isCanceled()) {
        return Status.CANCEL_STATUS;
      }
      PlatformUI.getWorkbench().getDisplay().asyncExec(( ) -> open(new PullRequestEditorInput(
          new PullRequestSession(pullRequest, loader, details, headCommit.get(), changeListener), changes)));
      return Status.OK_STATUS;
    }
    finally {
      executor.shutdownNow();
    }
  }

  private static void open( PullRequestEditorInput input ) {
    try {
      PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().openEditor(input, PullRequestEditor.ID);
    }
    catch (PartInitException e) {
      ILog.of(OpenPullRequestJob.class).error("Unable to open the pull request", e);
    }
  }
}
