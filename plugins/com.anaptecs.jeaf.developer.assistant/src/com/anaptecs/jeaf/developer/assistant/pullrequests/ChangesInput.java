package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.eclipse.compare.CompareConfiguration;
import org.eclipse.compare.CompareEditorInput;
import org.eclipse.compare.CompareUI;
import org.eclipse.compare.ITypedElement;
import org.eclipse.compare.structuremergeviewer.DiffNode;
import org.eclipse.compare.structuremergeviewer.Differencer;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffEntry.ChangeType;
import org.eclipse.swt.graphics.Image;

/**
 * Changed files of a pull request for the compare editor. Like on GitHub and Bitbucket, the old version is on the left
 * and the new version on the right.
 */
final class ChangesInput extends CompareEditorInput {
  private final DiffNode changes;

  ChangesInput( PullRequest pullRequest, LocalRepository local, List<DiffEntry> entries ) {
    super(createConfiguration(pullRequest));
    setTitle("#" + pullRequest.number() + " " + pullRequest.title());
    changes = createTree(local, entries);
  }

  private static CompareConfiguration createConfiguration( PullRequest pullRequest ) {
    CompareConfiguration configuration = new CompareConfiguration();
    configuration.setLeftEditable(false);
    configuration.setRightEditable(false);
    configuration.setLeftLabel(pullRequest.targetBranch());
    configuration.setRightLabel(pullRequest.sourceBranch());
    return configuration;
  }

  /**
   * @return Root with one node per folder that contains changed files.
   */
  static DiffNode createTree( LocalRepository local, List<DiffEntry> entries ) {
    DiffNode root = new DiffNode(Differencer.NO_CHANGE);
    Map<String, DiffNode> folders = new TreeMap<>();
    // Sorted folders first, then their files
    entries.forEach(entry -> folders.put(folder(path(entry)), null));
    folders.replaceAll(( name, node ) -> name.isEmpty() ? root
        : new DiffNode(root, Differencer.CHANGE, null, new Folder(name), new Folder(name)));
    for (DiffEntry entry : entries) {
      ITypedElement left = entry.getChangeType() == ChangeType.ADD ? null
          : new ChangedFile(local, entry.getOldPath(), entry.getOldMode(), entry.getOldId().toObjectId());
      ITypedElement right = entry.getChangeType() == ChangeType.DELETE ? null
          : new ChangedFile(local, entry.getNewPath(), entry.getNewMode(), entry.getNewId().toObjectId());
      int kind = left == null ? Differencer.ADDITION : right == null ? Differencer.DELETION : Differencer.CHANGE;
      new DiffNode(folders.get(folder(path(entry))), kind, null, left, right);
    }
    return root;
  }

  private static String path( DiffEntry entry ) {
    return entry.getChangeType() == ChangeType.DELETE ? entry.getOldPath() : entry.getNewPath();
  }

  private static String folder( String path ) {
    int end = path.lastIndexOf('/');
    return end >= 0 ? path.substring(0, end) : "";
  }

  @Override
  protected Object prepareInput( IProgressMonitor monitor ) {
    // Eclipse reports that there are no differences
    return changes.hasChildren() ? changes : null;
  }

  private record Folder(String name) implements ITypedElement {
    @Override
    public String getName( ) {
      return name;
    }

    @Override
    public String getType( ) {
      return ITypedElement.FOLDER_TYPE;
    }

    @Override
    public Image getImage( ) {
      return CompareUI.getImage(ITypedElement.FOLDER_TYPE);
    }
  }
}
