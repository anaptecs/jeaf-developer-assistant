package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.util.Optional;

import org.eclipse.jgit.transport.URIish;
import org.junit.jupiter.api.Test;

class RemoteRepositoryTest {
  private static final RemoteRepository GITHUB =
      new RemoteRepository(ServerType.GITHUB, URI.create("https://github.com"), "anaptecs", "jeaf-generator");

  @Test
  void gitHub( ) throws Exception {
    assertEquals(Optional.of(GITHUB), parse("https://github.com/anaptecs/jeaf-generator.git"));
    assertEquals(Optional.of(GITHUB), parse("https://github.com/anaptecs/jeaf-generator"));
    assertEquals(Optional.of(GITHUB), parse("https://user@github.com/anaptecs/jeaf-generator.git"));
    assertEquals(Optional.of(GITHUB), parse("git@github.com:anaptecs/jeaf-generator.git"));
    assertEquals(Optional.of(GITHUB), parse("ssh://git@github.com/anaptecs/jeaf-generator.git"));
    assertEquals("jeaf-generator.io", parse("https://github.com/anaptecs/jeaf-generator.io.git").get().name());
  }

  @Test
  void bitbucket( ) throws Exception {
    assertEquals(Optional.of(bitbucket("https://git.example.org", "team")),
        parse("https://git.example.org/scm/team/jobs.git"));
    assertEquals(Optional.of(bitbucket("https://git.example.org:8443/bitbucket", "team")),
        parse("https://user@git.example.org:8443/bitbucket/scm/team/jobs.git"));
    assertEquals(Optional.of(bitbucket("https://git.example.org", "~user")),
        parse("https://git.example.org/scm/~user/jobs.git"));
  }

  @Test
  void cloneURLs( ) throws Exception {
    assertEquals("https://github.com/anaptecs/jeaf-generator.git",
        parse("git@github.com:anaptecs/jeaf-generator.git").get().cloneURL());
    assertEquals("https://git.example.org:8443/bitbucket/scm/team/jobs.git",
        parse("https://user@git.example.org:8443/bitbucket/scm/team/jobs.git").get().cloneURL());
  }

  @Test
  void unsupported( ) throws Exception {
    assertEquals(Optional.empty(), parse("https://gitlab.com/group/project.git"));
    assertEquals(Optional.empty(), parse("ssh://git@git.example.org:7999/team/jobs.git"));
    assertEquals(Optional.empty(), parse("/Users/test/repositories/project.git"));
  }

  private static RemoteRepository bitbucket( String server, String project ) {
    return new RemoteRepository(ServerType.BITBUCKET_DATA_CENTER, URI.create(server), project, "jobs");
  }

  private static Optional<RemoteRepository> parse( String remote ) throws Exception {
    return RemoteRepository.of(new URIish(remote));
  }
}
