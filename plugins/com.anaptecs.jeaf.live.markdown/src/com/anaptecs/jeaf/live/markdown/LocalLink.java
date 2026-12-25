package com.anaptecs.jeaf.live.markdown;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * Links and pictures that refer to local files.
 */
final class LocalLink {
  /**
   * At least two letters, as one letter is a drive on Windows.
   */
  private static final Pattern SCHEME = Pattern.compile("[a-zA-Z][a-zA-Z0-9+.-]+:.*", Pattern.DOTALL);

  private LocalLink( ) {
  }

  /**
   * @param folder Folder of the text.
   * @param root Files outside of this folder are not supported. Links starting with a slash refer to it.
   * @return <code>null</code> if this is no link to a file below the root folder.
   */
  static Path resolve( String link, Path folder, Path root ) {
    String path = decode(link.replaceFirst("[?#].*", ""));
    if (folder == null || path.isEmpty() || SCHEME.matcher(link).matches()) {
      return null;
    }
    // Several slashes would be a server on Windows
    Path file = path.startsWith("/") ? root.resolve(path.replaceFirst("^/+", "")) : folder.resolve(path);
    return file.normalize().startsWith(root.normalize()) ? file.normalize() : null;
  }

  private static String decode( String path ) {
    try {
      return URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
    }
    catch (IllegalArgumentException e) {
      // The percent sign is part of the file name
      return path;
    }
  }
}
