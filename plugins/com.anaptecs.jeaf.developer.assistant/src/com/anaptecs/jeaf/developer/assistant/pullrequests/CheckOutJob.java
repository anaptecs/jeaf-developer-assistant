package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspace;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.MultiStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.MultiRule;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.GitAPIException;

/**
 * Checks out the branch of a pull request and refreshes the projects of the repository.
 */
final class CheckOutJob extends Job {
  private static final int MAX_CONFLICTS = 10;

  private final PullRequestBranch branch;

  private final List<IProject> projects;

  private final Logins logins;

  /**
   * @param projects Projects in the work tree of the repository.
   */
  CheckOutJob( PullRequestBranch branch, List<IProject> projects, Logins logins ) {
    super("Checking out " + branch.localBranch());
    this.branch = branch;
    this.projects = projects;
    this.logins = logins;
    // Shows progress and errors in a dialog
    setUser(true);
  }

  @Override
  protected IStatus run( IProgressMonitor monitor ) {
    try {
      branch.fetch(logins);
      if (monitor.isCanceled()) {
        return Status.CANCEL_STATUS;
      }
      MultiStatus result = new MultiStatus(PullRequestsView.PLUGIN_ID, IStatus.OK,
          "Branch " + branch.localBranch() + " was checked out.");
      // Projects are locked, so that they aren't built while the files are changed
      ResourcesPlugin.getWorkspace().run(progress -> checkOut(result, progress),
          MultiRule.combine(projects.toArray(IProject[]::new)), IWorkspace.AVOID_UPDATE, monitor);
      return result.isOK() ? Status.OK_STATUS : result;
    }
    catch (CoreException e) {
      return e.getStatus();
    }
    catch (IOException | GitAPIException e) {
      return error(e.getMessage(), e);
    }
  }

  private void checkOut( MultiStatus result, IProgressMonitor monitor ) throws CoreException {
    try {
      Optional<String> hint = branch.checkOut();
      hint.ifPresent(message -> result.add(new Status(IStatus.WARNING, PullRequestsView.PLUGIN_ID, message)));
    }
    catch (CheckoutConflictException e) {
      throw new CoreException(error(conflictMessage(e.getConflictingPaths()), e));
    }
    catch (IOException | GitAPIException e) {
      throw new CoreException(error(e.getMessage(), e));
    }
    for (IProject project : projects) {
      try {
        project.refreshLocal(IResource.DEPTH_INFINITE, monitor);
      }
      catch (CoreException e) {
        // e.g. project doesn't exist in this branch
        result.add(e.getStatus());
      }
    }
  }

  private String conflictMessage( List<String> paths ) {
    StringBuilder message = new StringBuilder("Branch " + branch.localBranch()
        + " was not checked out, because these files contain local changes:");
    paths.stream().limit(MAX_CONFLICTS).forEach(path -> message.append("\n").append(path));
    if (paths.size() > MAX_CONFLICTS) {
      message.append("\n... and ").append(paths.size() - MAX_CONFLICTS).append(" more");
    }
    return message.toString();
  }

  private static IStatus error( String message, Exception e ) {
    return new Status(IStatus.ERROR, PullRequestsView.PLUGIN_ID, message, e);
  }
}
