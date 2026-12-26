package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.QualifiedName;
import org.eclipse.core.runtime.content.IContentDescription;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffEntry.ChangeType;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;

/**
 * File that is changed by a pull request. The contents are read when they are shown.
 */
record ChangedFile(LocalRepository local, DiffEntry entry) {
  /**
   * @return <code>true</code> if paths and contents are the same.
   */
  boolean isSameChange( ChangedFile other ) {
    return entry.getChangeType() == other.entry.getChangeType() && path().equals(other.path())
        && previousPath().equals(other.previousPath()) && entry.getOldId().equals(other.entry.getOldId())
        && entry.getNewId().equals(other.entry.getNewId());
  }

  /**
   * @return Current path, for deleted files the last one.
   */
  String path( ) {
    return entry.getChangeType() == ChangeType.DELETE ? entry.getOldPath() : entry.getNewPath();
  }

  /**
   * @return Path before the pull request, for added files the same as the current one.
   */
  String previousPath( ) {
    return entry.getChangeType() == ChangeType.ADD ? entry.getNewPath() : entry.getOldPath();
  }

  String name( ) {
    return path().substring(path().lastIndexOf('/') + 1);
  }

  /**
   * @return Folder or an empty string.
   */
  String folder( ) {
    int end = path().lastIndexOf('/');
    return end >= 0 ? path().substring(0, end) : "";
  }

  /**
   * @return Kind of change, empty if only the content was changed.
   */
  String kind( ) {
    return switch (entry.getChangeType()) {
      case ADD -> "added";
      case DELETE -> "deleted";
      case RENAME -> "moved";
      case COPY -> "copied";
      case MODIFY -> "";
    };
  }

  /**
   * @return <code>true</code> if the conversation is about this file.
   */
  boolean isSubjectOf( CommentThread thread ) {
    return thread.anchor() != null
        && (thread.anchor().path().equals(path()) || thread.anchor().path().equals(previousPath()));
  }

  UnifiedDiff createDiff( ) throws IOException {
    try (Repository repository = local.open()) {
      byte[] oldContent = read(repository, entry.getOldMode(), entry.getOldId().toObjectId());
      byte[] newContent = read(repository, entry.getNewMode(), entry.getNewId().toObjectId());
      return RawText.isBinary(oldContent) || RawText.isBinary(newContent) ? UnifiedDiff.BINARY
          : UnifiedDiff.create(decode(oldContent), decode(newContent));
    }
  }

  private static byte[] read( Repository repository, FileMode mode, ObjectId id ) throws IOException {
    return FileMode.MISSING.equals(mode) ? new byte[0]
        // Submodules only have a commit but no content
        : FileMode.GITLINK.equals(mode) ? ("Submodule commit " + id.name() + "\n").getBytes(StandardCharsets.UTF_8)
            : repository.open(id).getBytes();
  }

  private String decode( byte[] content ) throws IOException {
    IContentDescription description = Platform.getContentTypeManager()
        .getDescriptionFor(new ByteArrayInputStream(content), name(), new QualifiedName[] { IContentDescription.CHARSET });
    String charset = description == null ? null : description.getCharset();
    return new String(content,
        charset != null && Charset.isSupported(charset) ? Charset.forName(charset) : StandardCharsets.UTF_8);
  }
}
