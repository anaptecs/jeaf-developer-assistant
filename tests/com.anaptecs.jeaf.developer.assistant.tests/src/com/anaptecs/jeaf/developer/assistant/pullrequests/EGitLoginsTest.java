package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.ServiceCaller;
import org.eclipse.egit.core.credentials.CredentialsStore;
import org.eclipse.egit.core.credentials.UserPasswordCredentials;
import org.eclipse.jgit.transport.URIish;
import org.junit.jupiter.api.Test;

class EGitLoginsTest {
  @Test
  void loginOfServer( ) throws Exception {
    // Never write to the secure storage of the user
    assertTrue(Arrays.asList(Platform.getCommandLineArgs()).contains("-eclipse.keyring"));

    AtomicReference<Exception> error = new AtomicReference<>();
    // EGit stores the login when a repository is cloned
    URIish remote = new URIish("https://git.example.org/scm/team/jobs.git");
    assertTrue(ServiceCaller.callOnce(getClass(), CredentialsStore.class, store -> {
      try {
        store.putCredentials(remote, new UserPasswordCredentials("user", "secret"));
      }
      catch (Exception e) {
        error.set(e);
      }
    }));
    assertEquals(null, error.get());

    EGitLogins logins = new EGitLogins();
    assertEquals(Optional.of(new ServerLogin("user", "secret")), logins.find(URI.create("https://git.example.org")));
    assertEquals(Optional.empty(), logins.find(URI.create("https://other.example.org")));
  }

  @Test
  void passwordIsNotPartOfText( ) {
    assertEquals("ServerLogin[user=user]", new ServerLogin("user", "secret").toString());
  }
}
