package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.viewers.DecorationOverlayIcon;
import org.eclipse.jface.viewers.IDecoration;
import org.eclipse.swt.graphics.Image;
import org.eclipse.team.ui.TeamImages;
import org.eclipse.ui.IEditorDescriptor;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.PlatformUI;

/**
 * Icons of the editors that Eclipse uses for the files.
 */
final class FileIcons {
  private FileIcons( ) {
  }

  static Image get( String fileName ) {
    IEditorDescriptor editor = PlatformUI.getWorkbench().getEditorRegistry().getDefaultEditor(fileName,
        Platform.getContentTypeManager().findContentTypeFor(fileName));
    // Other programs of the operating system would add their own icons
    ImageDescriptor icon = editor != null && editor.isInternal() ? editor.getImageDescriptor() : null;
    return icon != null ? JFaceResources.getResources().get(icon)
        : PlatformUI.getWorkbench().getSharedImages().getImage(ISharedImages.IMG_OBJ_FILE);
  }

  /**
   * @return Icon with the symbol that EGit uses for files in a repository.
   */
  static Image getModified( String fileName ) {
    return JFaceResources.getResources().get(new DecorationOverlayIcon(get(fileName),
        TeamImages.getImageDescriptor(org.eclipse.team.ui.ISharedImages.IMG_CHECKEDIN_OVR), IDecoration.BOTTOM_RIGHT));
  }
}
