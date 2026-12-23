package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.BranchConfig;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests with a repository that takes the role of the server and a clone of it.
 */
class PullRequestBranchTest {
  private static final String BRANCH = "feature/x";

  /**
   * No login is needed as the server is a local folder.
   */
  private static final Logins NO_LOGINS = server -> Optional.empty();

  @TempDir
  Path folder;

  private Git server;

  private Git clone;

  private LocalRepository local;

  /**
   * Otherwise JGit writes to the repositories in the background, while they are deleted.
   */
  @BeforeAll
  static void measureFileSystemFirst( ) {
    FS.FileStoreAttributes.setBackground(false);
  }

  @BeforeEach
  void createRepositories( ) throws Exception {
    server = Git.init().setInitialBranch("main").setDirectory(folder.resolve("server").toFile()).call();
    commit(server, "src/a/Changed.java", "old");
    commit(server, "src/a/Deleted.java", "deleted");
    commit(server, "src/b/Before.java", "class Moved {\n  // Content that is long enough to detect the new name\n}\n");
    clone = Git.cloneRepository().setURI(folder.resolve("server").toUri().toString())
        .setDirectory(folder.resolve("clone").toFile()).call();
    local = new LocalRepository(clone.getRepository().getDirectory(), clone.getRepository().getWorkTree(), "origin");

    server.checkout().setCreateBranch(true).setName(BRANCH).call();
    commit(server, "src/a/Changed.java", "new");
    commit(server, "Added.txt", "added");
  }

  @AfterEach
  void close( ) {
    server.close();
    clone.close();
  }

  @Test
  void newBranch( ) throws Exception {
    assertEquals(Optional.empty(), checkOut(false));
    assertEquals(BRANCH, clone.getRepository().getBranch());
    assertEquals("new", read(clone, "src/a/Changed.java"));
    assertEquals("refs/remotes/origin/" + BRANCH,
        new BranchConfig(clone.getRepository().getConfig(), BRANCH).getTrackingBranch());
  }

  @Test
  void existingBranchIsUpdated( ) throws Exception {
    checkOut(false);
    clone.checkout().setName("main").call();
    commit(server, "src/a/Changed.java", "newer");
    assertEquals(Optional.empty(), checkOut(false));
    assertEquals("newer", read(clone, "src/a/Changed.java"));

    // Branch is already checked out
    commit(server, "src/a/Changed.java", "newest");
    assertEquals(Optional.empty(), checkOut(false));
    assertEquals("newest", read(clone, "src/a/Changed.java"));
    assertTrue(clone.status().call().isClean());
  }

  @Test
  void ownCommitsAreKept( ) throws Exception {
    checkOut(false);
    RevCommit ownCommit = commit(clone, "Own.txt", "own");
    // Only ahead of the server
    assertEquals(Optional.empty(), checkOut(false));

    commit(server, "src/a/Changed.java", "newer");
    clone.checkout().setName("main").call();
    assertTrue(checkOut(false).get().startsWith("The local branch was not updated"));
    assertEquals(BRANCH, clone.getRepository().getBranch());
    assertEquals(ownCommit, head(clone));
  }

  @Test
  void localChangesAreKept( ) throws Exception {
    write(clone, "src/a/Changed.java", "local change");
    ObjectId head = head(clone);
    CheckoutConflictException error = assertThrows(CheckoutConflictException.class, ( ) -> checkOut(false));
    assertEquals(List.of("src/a/Changed.java"), error.getConflictingPaths());
    assertUnchanged("main", head, "local change");

    // Existing branch that is behind the server
    clone.checkout().addPath("src/a/Changed.java").call();
    checkOut(false);
    ObjectId branchHead = head(clone);
    clone.checkout().setName("main").call();
    commit(server, "src/a/Changed.java", "newer");
    write(clone, "src/a/Changed.java", "local change");
    assertThrows(CheckoutConflictException.class, ( ) -> checkOut(false));
    assertUnchanged("main", head, "local change");
    assertEquals(branchHead, clone.getRepository().resolve(BRANCH));

    // Branch is already checked out
    clone.checkout().addPath("src/a/Changed.java").call();
    clone.checkout().setName(BRANCH).call();
    write(clone, "src/a/Changed.java", "local change");
    error = assertThrows(CheckoutConflictException.class, ( ) -> checkOut(false));
    assertEquals(List.of("src/a/Changed.java"), error.getConflictingPaths());
    assertUnchanged(BRANCH, branchHead, "local change");
  }

  @Test
  void otherLocalChangesDontMatter( ) throws Exception {
    write(clone, "src/b/Before.java", "local change");
    checkOut(false);
    assertEquals(BRANCH, clone.getRepository().getBranch());
    assertEquals("local change", read(clone, "src/b/Before.java"));
  }

  @Test
  void branchOfFork( ) throws Exception {
    RefUpdate update = server.getRepository().updateRef("refs/pull/7/head");
    update.setNewObjectId(head(server));
    update.update();
    server.checkout().setName("main").call();
    server.branchDelete().setForce(true).setBranchNames(BRANCH).call();

    assertEquals(Optional.empty(), checkOut(true));
    assertEquals("pull-requests/7", clone.getRepository().getBranch());
    assertEquals("new", read(clone, "src/a/Changed.java"));
  }

  @Test
  void deletedBranch( ) throws Exception {
    server.checkout().setName("main").call();
    server.branchDelete().setForce(true).setBranchNames(BRANCH).call();
    GitAPIException error = assertThrows(GitAPIException.class, ( ) -> checkOut(false));
    assertTrue(error.getMessage().contains("refs/heads/" + BRANCH), error.getMessage());
  }

  @Test
  void missingLogin( ) throws Exception {
    clone.remoteSetUrl().setRemoteName("origin")
        .setRemoteUri(new URIish("https://github.com/anaptecs/a.git")).call();
    assertEquals("No login stored in EGit for https://github.com.",
        assertThrows(IOException.class, ( ) -> checkOut(false)).getMessage());
  }

  @Test
  void changes( ) throws Exception {
    Files.move(file(server, "src/b/Before.java"), file(server, "src/b/After.java"));
    Files.delete(file(server, "src/a/Deleted.java"));
    server.add().addFilepattern(".").call();
    server.add().setUpdate(true).addFilepattern(".").call();
    server.commit().setMessage("Move and delete").setAuthor("Test", "test@example.org")
        .setCommitter("Test", "test@example.org").setSign(false).call();
    // Not part of the pull request
    server.checkout().setName("main").call();
    commit(server, "src/a/Other.java", "other");

    PullRequestBranch branch = new PullRequestBranch(pullRequest(false), local);
    branch.fetch(NO_LOGINS);
    List<ChangedFile> files = branch.changes();

    assertEquals(List.of("added Added.txt", " src/a/Changed.java", "deleted src/a/Deleted.java", "moved src/b/After.java"),
        files.stream().map(file -> file.kind() + " " + file.path()).toList());
    assertEquals(List.of("Added.txt", "src/a/Changed.java", "src/a/Deleted.java", "src/b/Before.java"),
        files.stream().map(ChangedFile::previousPath).toList());
    assertEquals(List.of("", "src/a"), files.subList(0, 2).stream().map(ChangedFile::folder).toList());
    assertEquals("Changed.java", files.get(1).name());
    assertEquals(List.of("ADDED added"), rows(files.get(0)));
    assertEquals(List.of("REMOVED old", "ADDED new"), rows(files.get(1)));
    assertEquals(List.of("REMOVED deleted"), rows(files.get(2)));
    assertEquals("The content is unchanged.", files.get(3).createDiff().message());
    assertEquals(server.getRepository().resolve(BRANCH).name(), branch.headCommit());

    // Work tree was not changed
    assertEquals("main", clone.getRepository().getBranch());
    assertFalse(Files.exists(file(clone, "Added.txt")));
  }

  @Test
  void fetched( ) throws Exception {
    PullRequestBranch branch = new PullRequestBranch(pullRequest(false), local);
    String source = head(server).name();
    String target = clone.getRepository().resolve("origin/main").name();
    assertFalse(branch.isFetched(source, target));
    branch.fetch(NO_LOGINS);
    assertTrue(branch.isFetched(source, target));
    assertFalse(branch.isFetched(target, target));
    assertFalse(branch.isFetched(source, source));
    // Unknown
    assertFalse(branch.isFetched(source, ""));
  }

  private Optional<String> checkOut( boolean fromFork ) throws Exception {
    PullRequestBranch branch = new PullRequestBranch(pullRequest(fromFork), local);
    branch.fetch(NO_LOGINS);
    return branch.checkOut();
  }

  private void assertUnchanged( String branch, ObjectId head, String content ) throws Exception {
    assertEquals(branch, clone.getRepository().getBranch());
    assertEquals(head, head(clone));
    assertEquals(content, read(clone, "src/a/Changed.java"));
  }

  static PullRequest pullRequest( boolean fromFork ) {
    return pullRequest(fromFork, "", "");
  }

  static PullRequest pullRequest( boolean fromFork, String sourceCommit, String targetCommit ) {
    return new PullRequest(
        new RemoteRepository(ServerType.GITHUB, URI.create("https://github.com"), "anaptecs", "a"), 7, "Title", "jane",
        BRANCH, "main", sourceCommit, targetCommit, Instant.EPOCH, false, fromFork, "https://github.com/anaptecs/a/pull/7", false, false,
        Instant.EPOCH, "", PullRequestSummary.EMPTY);
  }

  private static ObjectId head( Git git ) throws Exception {
    return git.getRepository().resolve("HEAD").toObjectId();
  }

  static RevCommit commit( Git git, String path, String content ) throws Exception {
    write(git, path, content);
    git.add().addFilepattern(path).call();
    return git.commit().setMessage("Change " + path).setAuthor("Test", "test@example.org")
        .setCommitter("Test", "test@example.org").setSign(false).call();
  }

  private static Path file( Git git, String path ) {
    return git.getRepository().getWorkTree().toPath().resolve(path);
  }

  static void write( Git git, String path, String content ) throws Exception {
    Files.createDirectories(file(git, path).getParent());
    Files.writeString(file(git, path), content);
  }

  private static String read( Git git, String path ) throws Exception {
    return Files.readString(file(git, path));
  }

  private static List<String> rows( ChangedFile file ) throws IOException {
    return file.createDiff().rows().stream().map(row -> row.type() + " " + row.text()).toList();
  }

  @Test
  void contents( ) throws Exception {
    Files.write(file(server, "Binary.bin"), new byte[] { 1, 0, 2 });
    // Encoding of properties files is ISO 8859-1
    Files.write(file(server, "Text.properties"), "a=\u00fc\n".getBytes(StandardCharsets.ISO_8859_1));
    server.add().addFilepattern(".").call();
    commit(server, "Text.java", "// \u00fc\n");
    PullRequestBranch branch = new PullRequestBranch(pullRequest(false), local);
    branch.fetch(NO_LOGINS);
    Map<String, ChangedFile> files =
        branch.changes().stream().collect(Collectors.toMap(ChangedFile::path, file -> file));
    assertEquals(UnifiedDiff.BINARY, files.get("Binary.bin").createDiff());
    assertEquals(List.of("ADDED a=\u00fc"), rows(files.get("Text.properties")));
    assertEquals(List.of("ADDED // \u00fc"), rows(files.get("Text.java")));
  }
}
