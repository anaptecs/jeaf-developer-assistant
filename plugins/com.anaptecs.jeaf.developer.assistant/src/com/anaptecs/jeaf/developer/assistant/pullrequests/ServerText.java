package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.net.URI;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;

import com.anaptecs.jeaf.live.markdown.MarkdownMode;
import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Displays a description or a comment as on the server.
 */
final class ServerText {
  private final PullRequestSession session;

  private final MarkdownText control;

  /**
   * <code>null</code> until it is set.
   */
  private RichText text;

  /**
   * @param parent Part of a {@link ScrolledColumn}.
   */
  ServerText( Composite parent, PullRequestSession session ) {
    this.session = session;
    control = new MarkdownText(parent, SWT.NONE, MarkdownMode.DISPLAY);
    control.setMargins(OverviewControls.LABEL_MARGIN, 0, OverviewControls.LABEL_MARGIN, 0);
    OverviewColors.follow(control);
    // Bitbucket shows HTML as text
    control.setHtmlSupported(session.isGitHub());
    control.setLinkHandler(this::openLink);
    control.addVerifyKeyListener(event -> {
      if (ScrolledColumn.of(control).scroll(event.keyCode, event.stateMask)) {
        event.doit = false;
      }
    });
  }

  MarkdownText getControl( ) {
    return control;
  }

  void show( RichText newText ) {
    // The addresses may be different each time, because some of them are only valid for a short time
    control.setPictureResolver(newText::pictureAddress);
    if (text == null || !text.markdown().equals(newText.markdown())) {
      control.setTextLinks(newText.references());
      control.setMarkdown(newText.markdown());
    }
    text = newText;
  }

  private void openLink( String link ) {
    String address = link;
    try {
      address = URI.create(session.pullRequest().webURL()).resolve(link).toString();
    }
    catch (IllegalArgumentException e) {
      // The error is shown when the link is opened
    }
    WebLinks.open(address, control.getShell());
  }
}
