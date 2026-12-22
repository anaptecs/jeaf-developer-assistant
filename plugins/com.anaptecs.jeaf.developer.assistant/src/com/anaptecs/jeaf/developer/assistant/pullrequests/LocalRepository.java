package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.File;
import java.io.IOException;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;

/**
 * Local clone of a remote repository.
 *
 * @param remote Name of the remote, e.g. origin
 */
record LocalRepository(File gitFolder, File workTree, String remote) {
  Repository open( ) throws IOException {
    return new FileRepositoryBuilder().setGitDir(gitFolder).build();
  }
}
