package com.anaptecs.jeaf.developer.assistant.markdown;

import org.eclipse.jface.text.BadLocationException;
import org.eclipse.jface.text.DocumentRewriteSession;
import org.eclipse.jface.text.DocumentRewriteSessionType;
import org.eclipse.jface.text.FindReplaceDocumentAdapter;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.IDocumentExtension4;
import org.eclipse.jface.text.IFindReplaceTarget;
import org.eclipse.jface.text.IFindReplaceTargetExtension;
import org.eclipse.jface.text.IFindReplaceTargetExtension3;
import org.eclipse.jface.text.IRegion;
import org.eclipse.jface.text.Position;
import org.eclipse.jface.text.Region;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;

import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Connects <i>Find/Replace</i> of Eclipse with the Markdown. The complete text of the file is searched, no matter which part
 * of it is visible.
 */
final class MarkdownFindTarget implements IFindReplaceTarget, IFindReplaceTargetExtension, IFindReplaceTargetExtension3 {
  private final MarkdownText text;

  private final MarkdownDocument connection;

  private final IDocument document;

  private final FindReplaceDocumentAdapter adapter;

  /**
   * <code>null</code> to search in the complete text.
   */
  private Position scope;

  /**
   * Is only used while everything is replaced, as the text is updated afterwards.
   */
  private DocumentRewriteSession replaceAll;

  private Point replaceAllSelection;

  MarkdownFindTarget( MarkdownText text, MarkdownDocument connection ) {
    this.text = text;
    this.connection = connection;
    document = connection.getDocument();
    adapter = new FindReplaceDocumentAdapter(document);
  }

  @Override
  public boolean canPerformFind( ) {
    return true;
  }

  @Override
  public boolean isEditable( ) {
    return text.getEditable();
  }

  @Override
  public Point getSelection( ) {
    return replaceAll == null ? connection.getSelection() : new Point(replaceAllSelection.x, replaceAllSelection.y);
  }

  @Override
  public String getSelectionText( ) {
    Point selection = getSelection();
    return document.get().substring(selection.x, selection.x + selection.y);
  }

  @Override
  public void setSelection( int offset, int length ) {
    if (replaceAll == null) {
      connection.select(new Region(offset, length));
    }
    else {
      replaceAllSelection = new Point(offset, length);
    }
  }

  @Override
  public int findAndSelect( int offset, String findString, boolean searchForward, boolean caseSensitive, boolean wholeWord ) {
    return findAndSelect(offset, findString, searchForward, caseSensitive, wholeWord, false);
  }

  @Override
  public int findAndSelect( int offset, String findString, boolean searchForward, boolean caseSensitive, boolean wholeWord,
      boolean regExSearch ) {
    int start = offset;
    if (scope != null) {
      int scopeEnd = scope.getOffset() + scope.getLength();
      if (searchForward) {
        start = Math.max(offset, scope.getOffset());
      }
      else if (offset < 0 || offset > scopeEnd) {
        start = scopeEnd;
      }
    }
    try {
      IRegion match = adapter.find(start, findString, searchForward, caseSensitive, wholeWord, regExSearch);
      if (match == null || scope != null && (match.getOffset() < scope.getOffset()
          || match.getOffset() + match.getLength() > scope.getOffset() + scope.getLength())) {
        return -1;
      }
      setSelection(match.getOffset(), match.getLength());
      return match.getOffset();
    }
    catch (BadLocationException e) {
      // The last match was at the end of the text
      return -1;
    }
  }

  @Override
  public void replaceSelection( String replacement ) {
    replaceSelection(replacement, false);
  }

  @Override
  public void replaceSelection( String replacement, boolean regExReplace ) {
    try {
      IRegion region = adapter.replace(replacement, regExReplace);
      setSelection(region.getOffset(), region.getLength());
    }
    catch (BadLocationException e) {
      throw new IllegalStateException(e);
    }
  }

  @Override
  public void setReplaceAllMode( boolean active ) {
    IDocumentExtension4 extension = (IDocumentExtension4) document;
    if (active) {
      replaceAllSelection = getSelection();
      connection.getUndoManager().beginCompoundChange();
      replaceAll = extension.startRewriteSession(DocumentRewriteSessionType.SEQUENTIAL);
    }
    else if (replaceAll != null) {
      extension.stopRewriteSession(replaceAll);
      connection.getUndoManager().endCompoundChange();
      replaceAll = null;
      setSelection(replaceAllSelection.x, replaceAllSelection.y);
    }
  }

  @Override
  public void beginSession( ) {
    setScope(null);
  }

  @Override
  public void endSession( ) {
    setScope(null);
  }

  @Override
  public IRegion getScope( ) {
    return scope == null ? null : new Region(scope.getOffset(), scope.getLength());
  }

  @Override
  public void setScope( IRegion region ) {
    // The document adapts the position to changes
    if (scope != null) {
      document.removePosition(scope);
    }
    scope = region == null ? null : new Position(region.getOffset(), region.getLength());
    if (scope != null) {
      try {
        document.addPosition(scope);
      }
      catch (BadLocationException e) {
        throw new IllegalArgumentException(e);
      }
    }
  }

  @Override
  public void setScopeHighlightColor( Color color ) {
    // The scope is not highlighted
  }

  @Override
  public Point getLineSelection( ) {
    Point selection = getSelection();
    try {
      int first = document.getLineOffset(document.getLineOfOffset(selection.x));
      // The last line is not selected if only its beginning is reached
      int last = document.getLineOfOffset(Math.max(selection.x, selection.x + selection.y - 1));
      return new Point(first, document.getLineOffset(last) + document.getLineLength(last) - first);
    }
    catch (BadLocationException e) {
      throw new IllegalStateException(e);
    }
  }
}
