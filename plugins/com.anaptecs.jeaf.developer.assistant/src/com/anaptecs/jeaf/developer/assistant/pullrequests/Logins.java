package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.io.IOException;
import java.net.URI;
import java.util.Optional;

interface Logins {
  Optional<ServerLogin> find( URI server ) throws IOException;
}
