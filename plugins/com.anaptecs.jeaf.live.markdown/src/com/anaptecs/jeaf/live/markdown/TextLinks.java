package com.anaptecs.jeaf.live.markdown;

import java.util.Comparator;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Words that are shown as links, for example names of users.
 */
final class TextLinks {
  static final TextLinks NONE = new TextLinks(Map.of());

  interface Listener {
    void found( int start, int end, String target );
  }

  private final Map<String, String> links;

  /**
   * <code>null</code> if there are no links.
   */
  private final Pattern words;

  /**
   * @param links Addresses of the words.
   */
  TextLinks( Map<String, String> links ) {
    this.links = Map.copyOf(links);
    // The longest word is preferred
    words = links.isEmpty() ? null : Pattern.compile(links.keySet().stream().sorted(Comparator.comparing(String::length).reversed())
        .map(Pattern::quote).collect(Collectors.joining("|", "(?<![\\p{L}\\p{N}_/.-])(?:", ")(?![\\p{L}\\p{N}_-])")));
  }

  void find( String source, int start, int end, Listener listener ) {
    if (words != null) {
      Matcher matcher = words.matcher(source).region(start, end).useTransparentBounds(true);
      while (matcher.find()) {
        listener.found(matcher.start(), matcher.end(), links.get(matcher.group()));
      }
    }
  }
}
