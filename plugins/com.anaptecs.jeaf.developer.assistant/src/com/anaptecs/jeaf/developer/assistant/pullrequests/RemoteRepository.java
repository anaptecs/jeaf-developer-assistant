package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.net.URI;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.jgit.transport.URIish;

/**
 * Repository on GitHub or Bitbucket Data Center.
 *
 * @param serverType Type of the server.
 * @param server Address of the server, e.g. https://github.com
 * @param owner Owner on GitHub, project key on Bitbucket.
 * @param name Name of the repository.
 */
record RemoteRepository(ServerType serverType, URI server, String owner, String name) {
  private static final String GITHUB_HOST = "github.com";

  private static final Pattern GITHUB_PATH = Pattern.compile("/?([^/]+)/([^/]+?)(?:\\.git)?/?");

  /**
   * Bitbucket may be installed with a context path in front of /scm.
   */
  private static final Pattern BITBUCKET_PATH = Pattern.compile("(/.*)?/scm/([^/]+)/([^/]+?)(?:\\.git)?/?");

  /**
   * @param remote Remote of a local repository.
   * @return Repository or empty if the remote is neither on GitHub nor on Bitbucket Data Center.
   */
  static Optional<RemoteRepository> of( URIish remote ) {
    if (remote.getHost() == null || remote.getPath() == null) {
      return Optional.empty();
    }
    if (GITHUB_HOST.equalsIgnoreCase(remote.getHost())) {
      Matcher path = GITHUB_PATH.matcher(remote.getPath());
      return path.matches()
          ? Optional.of(new RemoteRepository(ServerType.GITHUB, URI.create("https://" + GITHUB_HOST), path.group(1),
              path.group(2)))
          : Optional.empty();
    }
    // SSH remotes don't tell the address of the REST API
    Matcher path = BITBUCKET_PATH.matcher(remote.getPath());
    if (("https".equals(remote.getScheme()) || "http".equals(remote.getScheme())) && path.matches()) {
      String port = remote.getPort() > 0 ? ":" + remote.getPort() : "";
      String contextPath = path.group(1) != null ? path.group(1) : "";
      return Optional.of(new RemoteRepository(ServerType.BITBUCKET_DATA_CENTER,
          URI.create(remote.getScheme() + "://" + remote.getHost() + port + contextPath), path.group(2),
          path.group(3)));
    }
    return Optional.empty();
  }

  /**
   * @return Address to clone the repository, also with HTTPS if the local repository uses SSH.
   */
  String cloneURL( ) {
    return server + (serverType == ServerType.GITHUB ? "/" : "/scm/") + fullName() + ".git";
  }

  String fullName( ) {
    return owner + "/" + name;
  }
}
