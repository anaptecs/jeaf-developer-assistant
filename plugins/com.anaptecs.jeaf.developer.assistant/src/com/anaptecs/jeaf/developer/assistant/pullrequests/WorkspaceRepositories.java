package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.transport.URIish;

/**
 * Remote repositories of projects.
 *
 * @param repositories Repositories on GitHub and Bitbucket Data Center with their local clones.
 * @param unsupportedRemotes Remotes on other servers.
 */
record WorkspaceRepositories(Map<RemoteRepository, List<LocalRepository>> repositories,
    Set<String> unsupportedRemotes) {
  static final WorkspaceRepositories EMPTY = new WorkspaceRepositories(Map.of(), Set.of());

  /**
   * @param projectFolders Folders of the projects. Projects of the same Git repository are only considered once.
   */
  static WorkspaceRepositories find( Collection<File> projectFolders ) throws IOException {
    Set<File> gitFolders = new LinkedHashSet<>();
    for (File projectFolder : projectFolders) {
      File gitFolder = new FileRepositoryBuilder().findGitDir(projectFolder).getGitDir();
      if (gitFolder != null) {
        gitFolders.add(gitFolder);
      }
    }

    WorkspaceRepositories workspace = new WorkspaceRepositories(new LinkedHashMap<>(), new LinkedHashSet<>());
    for (File gitFolder : gitFolders) {
      workspace.add(gitFolder);
    }
    return workspace;
  }

  private void add( File gitFolder ) throws IOException {
    try (Repository repository = new FileRepositoryBuilder().setGitDir(gitFolder).build()) {
      for (RemoteConfig remote : RemoteConfig.getAllRemoteConfigs(repository.getConfig())) {
        for (URIish uri : remote.getURIs()) {
          Optional<RemoteRepository> remoteRepository = RemoteRepository.of(uri);
          if (remoteRepository.isPresent()) {
            List<LocalRepository> clones =
                repositories.computeIfAbsent(remoteRepository.get(), key -> new ArrayList<>());
            // Several remotes of a clone may refer to the same repository
            if (clones.stream().noneMatch(clone -> clone.gitFolder().equals(gitFolder))) {
              clones.add(new LocalRepository(gitFolder, repository.getWorkTree(), remote.getName()));
            }
          }
          else {
            // Without a login that may be part of the URL
            unsupportedRemotes.add(uri.setUser(null).setPass(null).toString());
          }
        }
      }
    }
    catch (URISyntaxException e) {
      throw new IOException("Invalid remote in " + gitFolder + ": " + e.getMessage(), e);
    }
  }
}
