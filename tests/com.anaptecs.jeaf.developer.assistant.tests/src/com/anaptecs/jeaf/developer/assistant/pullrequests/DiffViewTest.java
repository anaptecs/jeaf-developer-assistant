package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.forms.widgets.Twistie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.UI;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentKind;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.anaptecs.jeaf.live.markdown.MarkdownText;

class DiffViewTest {
  private static final PullRequest PULL_REQUEST = PullRequestBranchTest.pullRequest(false);

  /**
   * Provides the colors.
   */
  private static final class Host extends Composite implements ControlColors.Source {
    private final Text reference = new Text(this, SWT.NONE);

    private Host( Composite parent ) {
      super(parent, SWT.NONE);
    }

    @Override
    public Control getColorReference( ) {
      return reference;
    }
  }

  private final List<String> results = new ArrayList<>();

  private Shell shell;

  private Host host;

  private PullRequestSession session;

  @BeforeEach
  void open( ) {
    UI.run(( ) -> {
      shell = new Shell();
      shell.setLayout(new FillLayout());
      host = new Host(shell);
      shell.setSize(800, 500);
      shell.open();
      session = new PullRequestSession(PULL_REQUEST, null, null);
    });
  }

  @AfterEach
  void close( ) {
    UI.run(shell::dispose);
  }

  static CommentThread thread( String id, int startLine, int line, boolean outdated, boolean resolved ) {
    return thread(id, "New.java", Side.NEW, startLine, line, outdated, resolved);
  }

  private static CommentThread thread( String id, String path, Side side, int startLine, int line, boolean outdated,
      boolean resolved ) {
    return new CommentThread(id, new Anchor(path, side, startLine, side, line, outdated), resolved,
        List.of(new Comment(id, CommentKind.LINE, new User("jane", ""), false, false, Instant.EPOCH, new RichText("Text of " + id, ""))));
  }

  /**
   * @param session Is changed so that the user can comment.
   */
  static FileChanges fileChanges( Composite parent, PullRequestSession session, String oldContent, String newContent ) {
    session.setDetails(new Loaded<>(new PullRequestDetails(RichText.EMPTY, PULL_REQUEST.sourceCommit(), "", List.of(), null,
        new Mergeability(MergeState.MERGEABLE, List.of()), null, List.of(), Map.of(), List.of(), List.of(), List.of(), true,
        List.of()), null));
    ChangedFile file = new ChangedFile(null, new DiffEntry() {
      {
        oldPath = "Old.java";
        newPath = "New.java";
        changeType = ChangeType.RENAME;
      }
    });
    FileChanges changes = new FileChanges(parent, file, UnifiedDiff.create(oldContent, newContent), session, ( changed, error ) -> {
    });
    changes.getView().setSize(700, 400);
    return changes;
  }

  private DiffView view( String oldContent, String newContent, boolean everyRow ) {
    DiffView view = new DiffView(host, UnifiedDiff.create(oldContent, newContent), everyRow, new DiffView.Listener() {
      @Override
      public void rowsSelected( DiffView.Range rows ) {
        results.add(rows.start() + "-" + rows.end());
      }

      @Override
      public void lineOpened( int line ) {
        results.add("open " + line);
      }

      @Override
      public void backgroundChanged( ) {
        results.add("background");
      }
    });
    view.setSize(700, 400);
    view.setCommentsSupported(true);
    results.clear();
    return view;
  }

  /**
   * The layout is deferred until the next event.
   */
  private static void layout( DiffView view ) {
    view.layout(true, true);
    while (view.getDisplay().readAndDispatch()) {
      // Continue with the next event
    }
  }

  private static List<String> lines( DiffView view ) {
    return view.getText().lines().toList();
  }

  @Test
  void unchangedLines( ) {
    UI.run(( ) -> {
      String oldContent = UnifiedDiffTest.lines(20);
      DiffView view = view(oldContent, oldContent.replace("line 10\n", ""), false);
      assertEquals(9, lines(view).size());
      assertEquals("⋯ 6 unchanged lines", lines(view).get(0));
      assertEquals("⋯ 7 unchanged lines", lines(view).get(8));
      // Between hidden lines
      Composite block = view.getBlock(9);
      Controls.label(block, "Text", SWT.NONE);
      layout(view);
      assertTrue(block.getSize().y > 0);
      assertEquals(view.getLinePixel(5), block.getLocation().y);
      assertEquals(block.getSize().y, view.getLineVerticalIndent(5));

      view.notifyListeners(SWT.MouseUp, TestControls.mouseEvent(view, 200, 0));
      layout(view);
      assertEquals(14, lines(view).size());
      assertEquals("line 1", lines(view).get(0));
      assertNull(view.getLineBackground(0));
      assertEquals(view.getLinePixel(10), block.getLocation().y);
      assertEquals(block.getSize().y, view.getLineVerticalIndent(10));
      assertEquals(0, view.getLineVerticalIndent(5));

      // Line of a comment is always visible
      view.getBlock(18);
      assertEquals(oldContent, view.getText());

      // Too short to be hidden
      assertFalse(view(oldContent, oldContent.replace("line 7\n", ""), false).getText().contains("⋯ 3"));
    });
  }

  @Test
  void specialCharacters( ) {
    UI.run(( ) -> {
      DiffView view = view("a\n", "b\rc\r\nd", true);
      assertEquals(List.of("a", "b\u240dc", "d (no line break at the end)"), lines(view));
      StyleRange[] styles = view.getStyleRanges();
      assertEquals(1, styles.length);
      assertEquals(27, styles[0].length);
      assertEquals(List.of("Binary file"), TestControls.texts(
          new FileChanges(host, file(), UnifiedDiff.BINARY, session, ( changed, error ) -> {
          }).getView()));
    });
  }

  private static ChangedFile file( ) {
    return new ChangedFile(null, new DiffEntry() {
      {
        oldPath = "a.bin";
        newPath = "a.bin";
        changeType = ChangeType.MODIFY;
      }
    });
  }

  @Test
  void codeStyles( ) {
    UI.run(( ) -> {
      String oldContent = UnifiedDiffTest.lines(20);
      DiffView view = view(oldContent, oldContent.replace("line 10\n", ""), false);
      StyleRange style = new StyleRange(5, 1, shell.getDisplay().getSystemColor(SWT.COLOR_RED), null);
      view.setCodeStyles(Stream.generate(( ) -> List.of(style)).limit(20).toList());
      assertEquals(style.foreground, view.getStyleRangeAtOffset(view.getOffsetAtLine(4) + 5).foreground);
      // Also after hidden lines are expanded
      view.getBlock(0);
      assertEquals(style.foreground, view.getStyleRangeAtOffset(view.getOffsetAtLine(2) + 5).foreground);
      assertEquals(style.foreground, view.getStyleRangeAtOffset(view.getOffsetAtLine(9) + 5).foreground);
    });
  }

  @Test
  void selectLines( ) {
    UI.run(( ) -> {
      String oldContent = UnifiedDiffTest.lines(20);
      DiffView view = view(oldContent, oldContent.replace("line 10\n", "line x\n"), false);
      // Removed and added line, in both directions
      TestControls.gutter(view, 4, 5);
      TestControls.gutter(view, 5, 4);
      TestControls.gutter(view, 1, 1);
      assertEquals(List.of("9-10", "9-10", "6-6"), results);
      results.clear();
      view.setSelectedRows(List.of(new DiffView.Range(9, 10)));
      assertEquals(view.getLineBackground(4), view.getLineBackground(5));
      view.setSelectedRows(List.of());
      assertNotEquals(view.getLineBackground(4), view.getLineBackground(5));

      // GitHub only accepts comments close to changes
      view.getBlock(0);
      TestControls.gutter(view, 0, 0);
      assertEquals(List.of(), results);
      view.setCommentsSupported(false);
      TestControls.gutter(view, 9, 9);
      assertEquals(List.of(), results);
      view = view(oldContent, oldContent.replace("line 10\n", "line x\n"), true);
      view.getBlock(0);
      TestControls.gutter(view, 0, 0);
      assertEquals(List.of("0-0"), results);
    });
  }

  @Test
  void openLine( ) {
    UI.run(( ) -> {
      DiffView view = view("a\nb\n", "b\nc\n", true);
      Control gutter = view.getChildren()[0];
      int number = view.getLeftMargin() / 2;
      for (int line = 0; line < 3; line++) {
        gutter.notifyListeners(SWT.MouseDown, TestControls.mouseEvent(view, number, line));
      }
      // The first line was removed
      assertEquals(List.of("open 1", "open 2"), results);
    });
  }

  @Test
  void scroll( ) {
    UI.run(( ) -> {
      DiffView view = view("", UnifiedDiffTest.lines(3000), true);
      List<Composite> blocks = new ArrayList<>();
      for (int row : new int[] { DiffView.TOP, 10, 1000, 2999 }) {
        blocks.add(view.getBlock(row));
        Controls.label(view.getBlock(row), "Text", SWT.NONE);
      }
      layout(view);
      int[] linesBelow = { 0, 11, 1001, 3000 };
      Control gutter = view.getChildren()[0];
      for (int i = 0; i < blocks.size(); i++) {
        view.showInCenter(blocks.get(i).getChildren()[0]);
        assertEquals(view.getLinePixel(linesBelow[i]), blocks.get(i).getLocation().y);
        assertTrue(blocks.get(i).getLocation().y >= 0 && blocks.get(i).getLocation().y < view.getClientArea().height);
        assertEquals(0, gutter.getLocation().y);
      }
      // Others are outside of the visible area
      assertTrue(blocks.get(0).getLocation().y + blocks.get(0).getSize().y <= 0);
      assertTrue(view.scroll(SWT.HOME, SWT.NONE));
      assertEquals(0, view.getTopPixel());
      assertEquals(0, blocks.get(0).getLocation().y);
      assertTrue(blocks.get(3).getLocation().y >= view.getClientArea().height);
      assertTrue(view.scroll(SWT.END, SWT.NONE));
      assertTrue(view.getTopPixel() > 0);
      assertFalse(view.scroll('a', SWT.NONE));
    });
  }

  @Test
  void threads( ) {
    UI.run(( ) -> {
      FileChanges changes = fileChanges(host, session, "a\nb\n", "a\nB\n");
      DiffView view = changes.getView();
      changes.update(List.of(thread("old", "Old.java", Side.OLD, 2, 2, false, false), thread("range", 1, 2, false, false),
          thread("outdated", 1, 2, true, false), thread("missing", 9, 9, false, false), thread("file", 0, 0, false, false),
          thread("resolved", 1, 1, false, true), thread("other", "Other.java", Side.NEW, 1, 1, false, false),
          new CommentThread("general", null, false, List.of())));
      String date = Controls.DATE.format(Instant.EPOCH);
      assertEquals(List.of("Lines 1-2 (outdated)", "jane", date, "Text of outdated", "Reply", "Resolve", //
          "jane", date, "Text of missing", "Reply", "Resolve", "jane", date, "Text of file", "Reply", "Resolve"),
          TestControls.texts(view.getBlock(DiffView.TOP)));
      assertEquals(List.of("[Resolved]", "jane, 1 comment"), TestControls.texts(view.getBlock(0)));
      assertEquals(List.of("jane", date, "Text of old", "Reply", "Resolve"), TestControls.texts(view.getBlock(1)));
      assertEquals(List.of("Lines 1-2", "jane", date, "Text of range", "Reply", "Resolve"), TestControls.texts(view.getBlock(2)));

      Twistie toggle = TestControls.all(view, Twistie.class).get(0);
      TestControls.click(toggle);
      assertEquals(List.of("[Resolved]", "jane, 1 comment", "jane", date, "Text of resolved", "Reply", "Reopen"),
          TestControls.texts(view.getBlock(0)));

      Badge badge = TestControls.all(view, Badge.class).get(0);
      badge.notifyListeners(SWT.MouseUp, new Event());
      assertFalse(toggle.isExpanded());
      badge.notifyListeners(SWT.MouseUp, new Event());

      // Still expanded after an update, others are moved or removed
      changes.update(List.of(thread("resolved", 1, 1, false, true), thread("range", 1, 2, true, false)));
      assertEquals(List.of("Lines 1-2 (outdated)", "jane", date, "Text of range", "Reply", "Resolve"),
          TestControls.texts(view.getBlock(DiffView.TOP)));
      assertEquals(7, TestControls.texts(view.getBlock(0)).size());
      assertEquals(2, TestControls.all(view, LineThreadView.class).size());
      changes.update(List.of(thread("resolved", 1, 1, false, false)));
      assertEquals(List.of("jane", date, "Text of resolved", "Reply", "Resolve"), TestControls.texts(view));
      // No space for blocks that don't exist any more
      layout(view);
      assertEquals(List.of(0, 0), List.of(view.getLineVerticalIndent(0), view.getLineVerticalIndent(3)));
    });
  }

  @Test
  void showThread( ) {
    UI.run(( ) -> {
      FileChanges changes = fileChanges(host, session, "", UnifiedDiffTest.lines(200));
      DiffView view = changes.getView();
      changes.update(List.of(thread("first", 3, 3, false, true), thread("last", 190, 190, false, true)));
      for (String id : List.of("last", "first")) {
        changes.showThread(id);
        layout(view);
        Composite block = view.getBlock("last".equals(id) ? 189 : 2);
        // Expanded and completely visible
        assertTrue(TestControls.texts(block).contains("Text of " + id));
        assertTrue(block.getLocation().y >= 0 && block.getLocation().y + block.getSize().y <= view.getClientArea().height,
            block.getBounds().toString());
      }
    });
  }

  @Test
  void draft( ) {
    UI.run(( ) -> {
      FileChanges changes = fileChanges(host, session, "a\n", "b\n");
      for (boolean draft : new boolean[] { true, false }) {
        changes.update(List.of(new CommentThread("T", new Anchor("New.java", Side.NEW, 1, Side.NEW, 1, false), false,
            List.of(new Comment("C", CommentKind.LINE, new User("jane", ""), true, draft, Instant.EPOCH, new RichText("Text", ""))))));
        // Nothing to resolve as long as others don't see the comment
        assertEquals(draft ? List.of("jane", Controls.DATE.format(Instant.EPOCH), "[Not sent yet]", "Edit", "Delete", "Text", "Reply")
            : List.of("jane", Controls.DATE.format(Instant.EPOCH), "Edit", "Delete", "Text", "Reply", "Resolve"),
            TestControls.texts(changes.getView()));
      }
    });
  }

  @Test
  void unsentTexts( ) {
    UI.run(( ) -> {
      FileChanges changes = fileChanges(host, session, "a\nb\n", "a\nB\n");
      DiffView view = changes.getView();
      changes.update(List.of(thread("T", 1, 1, false, false)));
      layout(view);
      TestControls.click(TestControls.links(view, "Reply").get(0));
      layout(view);
      assertFalse(changes.hasUnsentText());
      MarkdownText field = editors(view).get(0);
      field.replaceMarkdown(0, 0, "Reply");
      assertTrue(changes.hasUnsentText());

      // The conversation was deleted
      changes.update(List.of());
      assertEquals("Reply", editors(view).get(0).getMarkdown());
      assertTrue(TestControls.texts(view).contains("The conversation was deleted in the meantime."));
      TestControls.press(view, "Cancel");
      changes.update(List.of());
      assertEquals(List.of(), TestControls.texts(view));

      // Text is kept if the first line is changed
      TestControls.gutter(view, 2, 2);
      editors(view).get(0).replaceMarkdown(0, 0, "New");
      TestControls.gutter(view, 1, 2);
      assertEquals(List.of("New"), editors(view).stream().map(MarkdownText::getMarkdown).toList());
      assertEquals(view.getLineBackground(1), view.getLineBackground(2));
      TestControls.press(view, "Cancel");
      assertNotEquals(view.getLineBackground(1), view.getLineBackground(2));
      assertFalse(changes.hasUnsentText());
    });
  }

  private static List<MarkdownText> editors( Control root ) {
    return TestControls.all(root, MarkdownText.class).stream().filter(MarkdownText::getEditable).toList();
  }
}
