package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.core.runtime.PlatformObject;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IPersistableElement;

/**
 * Opened pull request. It is not restored after a restart, because it may have been changed in the meantime.
 */
final class PullRequestEditorInput extends PlatformObject implements IEditorInput {
  private final PullRequestSession session;

  PullRequestEditorInput( PullRequestSession session ) {
    this.session = session;
  }

  PullRequestSession session( ) {
    return session;
  }

  @Override
  public boolean exists( ) {
    return false;
  }

  @Override
  public ImageDescriptor getImageDescriptor( ) {
    return ResourceLocator.imageDescriptorFromBundle(PullRequestsView.PLUGIN_ID, "icons/pull_request.png")
        .orElseThrow();
  }

  @Override
  public String getName( ) {
    return "#" + session.pullRequest().number() + " " + session.pullRequest().title();
  }

  @Override
  public IPersistableElement getPersistable( ) {
    return null;
  }

  @Override
  public String getToolTipText( ) {
    return session.pullRequest().repository().fullName() + " " + getName();
  }
}
