package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.util.Optional;

interface Logins {
  Optional<ServerLogin> find( URI server ) throws IOException;

  default ServerLogin get( URI server ) throws IOException {
    return find(server).orElseThrow(( ) -> new IOException("No login stored in EGit for " + server + "."));
  }
}
