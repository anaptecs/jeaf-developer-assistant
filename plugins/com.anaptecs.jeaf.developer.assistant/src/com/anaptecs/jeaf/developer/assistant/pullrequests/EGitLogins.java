package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.runtime.ServiceCaller;
import org.eclipse.egit.core.credentials.CredentialsStore;
import org.eclipse.egit.core.credentials.UserPasswordCredentials;
import org.eclipse.equinox.security.storage.StorageException;
import org.eclipse.jgit.transport.URIish;

/**
 * Logins that EGit has stored in the secure storage of Eclipse.
 */
final class EGitLogins implements Logins {
  @Override
  public Optional<ServerLogin> find( URI server ) throws IOException {
    URIish uri;
    try {
      uri = new URIish(server.toString());
    }
    catch (URISyntaxException e) {
      throw new IOException(e.getMessage(), e);
    }
    AtomicReference<UserPasswordCredentials> credentials = new AtomicReference<>();
    AtomicReference<StorageException> error = new AtomicReference<>();
    boolean available = ServiceCaller.callOnce(EGitLogins.class, CredentialsStore.class, store -> {
      try {
        credentials.set(store.getCredentials(uri));
      }
      catch (StorageException e) {
        error.set(e);
      }
    });
    if (!available) {
      throw new IOException("Logins of EGit are not available.");
    }
    if (error.get() != null) {
      throw new IOException("Unable to read the login from the secure storage: " + error.get().getMessage(),
          error.get());
    }
    return Optional.ofNullable(credentials.get()).map(c -> new ServerLogin(c.getUser(), c.getPassword()));
  }
}
