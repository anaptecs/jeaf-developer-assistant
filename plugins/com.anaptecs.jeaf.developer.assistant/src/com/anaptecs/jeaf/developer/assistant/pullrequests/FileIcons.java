package com.anaptecs.jeaf.developer.assistant.pullrequests;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.graphics.Image;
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
}
