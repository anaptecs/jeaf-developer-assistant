package com.anaptecs.jeaf.live.markdown;

/**
 * Is informed about each change of a Markdown text, except if the complete text is replaced with
 * {@link MarkdownText#setMarkdown(String)}.
 */
@FunctionalInterface
public interface MarkdownChangeListener {
  /**
   * Is called after the Markdown was changed, but before the change is visible. The Markdown must not be changed here.
   *
   * @param offset Position in the Markdown.
   * @param removedLength Number of characters that were removed.
   * @param inserted Text that was inserted with \n as line break.
   */
  void markdownChanged( int offset, int removedLength, String inserted );
}
