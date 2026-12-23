package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.StoredConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceRepositoriesTest {
  @TempDir
  Path folder;

  @BeforeAll
  static void measureFileSystemFirst( ) {
    PullRequestBranchTest.measureFileSystemFirst();
  }

  @Test
  void repositoriesOfProjects( ) throws Exception {
    createRepository("generator", "origin", "https://github.com/anaptecs/jeaf-generator.git");
    createRepository("jobs", "origin", "https://git.example.org/scm/team/jobs.git");
    createRepository("other", "origin", "https://user:secret@gitlab.com/group/project.git");
    createRepository("local", null, null);

    WorkspaceRepositories workspace = WorkspaceRepositories.find(List.of(project("generator"),
        // Modules of the same repository
        project("generator/module-a"), project("generator/module-b"), project("jobs"), project("other"),
        project("local"), project("without-git")));

    assertEquals(List.of("anaptecs/jeaf-generator", "team/jobs"),
        workspace.repositories().keySet().stream().map(RemoteRepository::fullName).toList());
    List<LocalRepository> clones = workspace.repositories().values().iterator().next();
    assertEquals(1, clones.size());
    assertEquals(project("generator").getCanonicalFile(), clones.get(0).workTree().getCanonicalFile());
    assertEquals("origin", clones.get(0).remote());
    assertEquals(Set.of("https://gitlab.com/group/project.git"), workspace.unsupportedRemotes());
  }

  private File project( String name ) {
    File project = folder.resolve(name).toFile();
    project.mkdirs();
    return project;
  }

  private void createRepository( String name, String remote, String url ) throws Exception {
    try (Git git = Git.init().setDirectory(project(name)).call()) {
      if (remote != null) {
        StoredConfig config = git.getRepository().getConfig();
        config.setString("remote", remote, "url", url);
        config.save();
      }
    }
  }
}
