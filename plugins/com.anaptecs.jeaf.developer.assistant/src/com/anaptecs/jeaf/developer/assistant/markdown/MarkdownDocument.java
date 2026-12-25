package com.anaptecs.jeaf.developer.assistant.markdown;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.DocumentEvent;
import org.eclipse.jface.text.DocumentRewriteSessionEvent;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentExtension4;
import org.eclipse.jface.text.IDocumentListener;
import org.eclipse.jface.text.IDocumentRewriteSessionListener;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.Region;
import org.eclipse.jface.text.TextUtilities;
import org.eclipse.swt.graphics.Point;
import org.eclipse.text.undo.DocumentUndoEvent;
import org.eclipse.text.undo.DocumentUndoManagerRegistry;
import org.eclipse.text.undo.IDocumentUndoListener;
import org.eclipse.text.undo.IDocumentUndoManager;

import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Keeps a Markdown text and the document of the file the same. The document is shared with other editors of the file, and
 * keeps the line breaks of the file. The Markdown text always uses \n.
 */
final class MarkdownDocument implements IDocumentListener, IDocumentRewriteSessionListener, IDocumentUndoListener {
  private final MarkdownText text;

  private final IDocument document;

  private final IDocumentUndoManager undoManager;

  /**
   * Current change comes from the Markdown text.
   */
  private boolean sending;

  /**
   * Current change comes from the document.
   */
  private boolean receiving;

  MarkdownDocument( MarkdownText text, IDocument document ) {
    this.text = text;
    this.document = document;
    text.setMarkdown(document.get());
    DocumentUndoManagerRegistry.connect(document);
    undoManager = DocumentUndoManagerRegistry.getDocumentUndoManager(document);
    undoManager.connect(this);
    undoManager.addDocumentUndoListener(this);
    document.addDocumentListener(this);
    ((IDocumentExtension4) document).addDocumentRewriteSessionListener(this);
  }

  void dispose( ) {
    ((IDocumentExtension4) document).removeDocumentRewriteSessionListener(this);
    document.removeDocumentListener(this);
    undoManager.removeDocumentUndoListener(this);
    undoManager.disconnect(this);
    DocumentUndoManagerRegistry.disconnect(document);
  }

  IDocument getDocument( ) {
    return document;
  }

  IDocumentUndoManager getUndoManager( ) {
    return undoManager;
  }

  /**
   * Has to be called after the user changed the Markdown text.
   */
  void send( int offset, int removedLength, String inserted ) {
    if (receiving) {
      return;
    }
    sending = true;
    try {
      int start = toDocument(offset);
      document.replace(start, toDocument(offset + removedLength) - start,
          inserted.replace("\n", TextUtilities.getDefaultLineDelimiter(document)));
    }
    catch (BadLocationException e) {
      throw new IllegalStateException(e);
    }
    finally {
      sending = false;
    }
  }

  @Override
  public void documentAboutToBeChanged( DocumentEvent event ) {
    // The change is handled afterwards
  }

  @Override
  public void documentChanged( DocumentEvent event ) {
    if (!sending && ((IDocumentExtension4) document).getActiveRewriteSession() == null) {
      receive();
    }
  }

  @Override
  public void documentRewriteSessionChanged( DocumentRewriteSessionEvent event ) {
    if (event.getChangeType() == DocumentRewriteSessionEvent.SESSION_STOP) {
      receive();
    }
  }

  /**
   * Only replaces the part that is different, so that the cursor stays where it is even if the file was loaded again.
   */
  private void receive( ) {
    String oldText = text.getMarkdown();
    String newText = document.get().replace("\r\n", "\n").replace('\r', '\n');
    int limit = Math.min(oldText.length(), newText.length());
    int start = 0;
    while (start < limit && oldText.charAt(start) == newText.charAt(start)) {
      start++;
    }
    int end = 0;
    while (end < limit - start && oldText.charAt(oldText.length() - end - 1) == newText.charAt(newText.length() - end - 1)) {
      end++;
    }
    if (start + end < Math.max(oldText.length(), newText.length())) {
      receiving = true;
      try {
        text.replaceMarkdown(start, oldText.length() - end - start, newText.substring(start, newText.length() - end));
      }
      finally {
        receiving = false;
      }
    }
  }

  @Override
  public void documentUndoNotification( DocumentUndoEvent event ) {
    if ((event.getEventType() & (DocumentUndoEvent.UNDONE | DocumentUndoEvent.REDONE)) != 0) {
      select(new Region(event.getOffset() + (event.getText() == null ? 0 : event.getText().length()), 0));
    }
  }

  // Selection with offsets in the document

  Point getSelection( ) {
    Point selection = text.getMarkdownSelection();
    int start = toDocument(selection.x);
    return new Point(start, toDocument(selection.x + selection.y) - start);
  }

  void select( IRegion region ) {
    int start = toMarkdown(region.getOffset());
    text.setMarkdownSelection(start, toMarkdown(region.getOffset() + region.getLength()) - start);
  }

  private int toDocument( int markdownOffset ) {
    String content = document.get();
    int offset = 0;
    for (int i = 0; i < markdownOffset; i++) {
      offset += content.startsWith("\r\n", offset) ? 2 : 1;
    }
    return offset;
  }

  private int toMarkdown( int documentOffset ) {
    String content = document.get();
    int result = 0;
    for (int offset = content.startsWith("\r\n") ? 2 : 1; offset <= documentOffset;) {
      result++;
      offset += content.startsWith("\r\n", offset) ? 2 : 1;
    }
    return result;
  }
}
