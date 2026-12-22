package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.eclipse.compare.CompareUI;
import org.eclipse.compare.IEncodedStreamContentAccessor;
import org.eclipse.compare.ITypedElement;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.QualifiedName;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.content.IContentDescription;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.swt.graphics.Image;

/**
 * Version of a file in a Git repository. The content is read when it is shown.
 */
final class ChangedFile implements ITypedElement, IEncodedStreamContentAccessor {
  private final LocalRepository local;

  private final String name;

  private final FileMode mode;

  private final ObjectId id;

  ChangedFile( LocalRepository local, String path, FileMode mode, ObjectId id ) {
    this.local = local;
    this.name = path.substring(path.lastIndexOf('/') + 1);
    this.mode = mode;
    this.id = id;
  }

  @Override
  public String getName( ) {
    return name;
  }

  @Override
  public String getType( ) {
    int extension = name.lastIndexOf('.');
    return extension >= 0 ? name.substring(extension + 1) : ITypedElement.TEXT_TYPE;
  }

  @Override
  public Image getImage( ) {
    return CompareUI.getImage(getType());
  }

  @Override
  public InputStream getContents( ) throws CoreException {
    // Submodules only have a commit but no content
    if (FileMode.GITLINK.equals(mode)) {
      return new ByteArrayInputStream(("Submodule commit " + id.name()).getBytes(StandardCharsets.UTF_8));
    }
    try (Repository repository = local.open()) {
      return new ByteArrayInputStream(repository.open(id).getBytes());
    }
    catch (IOException e) {
      throw new CoreException(new Status(IStatus.ERROR, PullRequestsView.PLUGIN_ID, "Unable to read " + name, e));
    }
  }

  @Override
  public String getCharset( ) throws CoreException {
    try (InputStream contents = getContents()) {
      IContentDescription description = Platform.getContentTypeManager().getDescriptionFor(contents, name,
          new QualifiedName[] { IContentDescription.CHARSET });
      return description != null && description.getCharset() != null ? description.getCharset()
          : StandardCharsets.UTF_8.name();
    }
    catch (IOException e) {
      throw new CoreException(new Status(IStatus.ERROR, PullRequestsView.PLUGIN_ID, "Unable to read " + name, e));
    }
  }
}
