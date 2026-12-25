package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.UI;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Request;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;
import com.anaptecs.jeaf.live.markdown.MarkdownMode;
import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * Comment of a review.
 */
class ReviewDialogTest {
  private static final String COMMENT = "Some **bold** <b>text</b>";

  private static void open( ServerType serverType, Consumer<MarkdownText> test ) throws Exception {
    open(serverType, request -> Response.ok(GitHubServerTest.DETAILS), test);
  }

  /**
   * @param uploads Answers the requests for screenshots.
   */
  private static void open( ServerType serverType, Function<Request, Response> uploads, Consumer<MarkdownText> test )
    throws Exception {
    PullRequest pullRequest = new PullRequest(new RemoteRepository(serverType, URI.create("https://git.example.org"), "team", "jobs"),
        1, "Title", "jane", "feature/x", "main", "", "", Instant.EPOCH, false, false, "https://git.example.org/pr/1", false,
        false, Instant.EPOCH, "", PullRequestSummary.EMPTY);
    try (FakeServer server = new FakeServer(request -> request.body().contains("pullRequest(")
        ? Response.ok(GitHubServerTest.DETAILS) : uploads.apply(request))) {
      PullRequestDetails details = new GitHubServer(new JsonClient(), server.uri())
          .loadDetails(PullRequestBranchTest.pullRequest(false), new ServerLogin("user", "token"));
      UI.run(( ) -> {
        ReviewDialog dialog = new ReviewDialog(PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell(),
            new PullRequestSession(pullRequest, new PullRequestLoader(uri -> Optional.of(new ServerLogin("user", "token")),
                server.uri()), null), details, null, COMMENT);
        dialog.setBlockOnOpen(false);
        dialog.open();
        try {
          test.accept(findComment(dialog.getShell()));
        }
        finally {
          dialog.close();
        }
      });
    }
  }

  private static MarkdownText findComment( Control control ) {
    return control instanceof MarkdownText text ? text : control instanceof Composite composite
        ? Stream.of(composite.getChildren()).map(ReviewDialogTest::findComment).filter(text -> text != null).findFirst()
            .orElse(null)
        : null;
  }

  /**
   * @return <code>false</code> if the key was used by a shortcut of Eclipse.
   */
  private static boolean press( MarkdownText text, char key, int modifiers ) {
    Event event = new Event();
    event.character = key;
    event.keyCode = key;
    event.stateMask = modifiers;
    event.doit = true;
    text.notifyListeners(SWT.KeyDown, event);
    return event.doit;
  }

  private static boolean isBold( MarkdownText text, String word ) {
    StyleRange style = text.getStyleRangeAtOffset(text.getText().indexOf(word));
    return style != null && style.font != null && (style.font.getFontData()[0].getStyle() & SWT.BOLD) != 0;
  }

  @Test
  void formatsLikeServer( ) throws Exception {
    open(ServerType.GITHUB, comment -> {
      assertEquals("Some bold <b>text</b>", comment.getText());
      assertTrue(isBold(comment, "bold"));
      assertTrue(isBold(comment, "text"));
      assertFalse(isBold(comment, "Some"));
    });
    // Shows HTML as text
    open(ServerType.BITBUCKET_DATA_CENTER, comment -> {
      assertTrue(isBold(comment, "bold"));
      assertFalse(isBold(comment, "text"));
    });
  }

  @Test
  void shortcutShowsSource( ) throws Exception {
    open(ServerType.GITHUB, comment -> {
      comment.getShell().notifyListeners(SWT.Activate, new Event());
      comment.notifyListeners(SWT.FocusIn, new Event());
      assertFalse(press(comment, '-', SWT.MOD1));
      assertEquals(MarkdownMode.SOURCE, comment.getMode());
      assertFalse(press(comment, '-', SWT.MOD1));
      assertEquals(MarkdownMode.LIVE, comment.getMode());
      comment.notifyListeners(SWT.FocusOut, new Event());
    });
    // Independent of the last choice
    open(ServerType.GITHUB, MarkdownText::toggleSource);
    open(ServerType.GITHUB, comment -> assertEquals(MarkdownMode.LIVE, comment.getMode()));
  }

  @Test
  void shiftEnterDoesNotSubmit( ) throws Exception {
    open(ServerType.GITHUB, comment -> {
      Event event = new Event();
      event.detail = SWT.TRAVERSE_RETURN;
      event.stateMask = SWT.SHIFT;
      event.doit = true;
      comment.notifyListeners(SWT.Traverse, event);
      assertFalse(event.doit);
    });
  }

  @Test
  void contextMenu( ) throws Exception {
    open(ServerType.GITHUB, comment -> {
      assertEquals(List.of("(Undo)", "(Redo)", "(Cut)", "(Copy)", "Paste", "Select All", "Show Markdown Source"),
          openMenu(comment));
      comment.replaceMarkdown(0, 4, "One");
      assertTrue(openMenu(comment).containsAll(List.of("Undo", "(Redo)")));
      select(comment, "Undo");
      assertEquals(COMMENT, comment.getMarkdown());
      assertTrue(openMenu(comment).containsAll(List.of("(Undo)", "Redo")));
      select(comment, "Redo");
      assertEquals(COMMENT.replace("Some", "One"), comment.getMarkdown());
    });
  }

  @Test
  void screenshot( ) throws Exception {
    open(ServerType.GITHUB, GitHubServerTest::upload, comment -> {
      Button submit = TestControls.button(comment.getShell(), "Submit Review");
      comment.setMarkdownSelection(0, 4);
      comment.insertPicture("PNG".getBytes());
      assertEquals(COMMENT.replace("Some", "[Uploading picture 1...]"), comment.getMarkdown());
      assertFalse(submit.getEnabled());
      waitFor(( ) -> submit.getEnabled());
      assertEquals(COMMENT.replace("Some", "![Screenshot](https://example.org/1)"), comment.getMarkdown());
    });
    open(ServerType.BITBUCKET_DATA_CENTER, comment -> {
      String problem = "On Bitbucket, screenshots can only be added on the website.";
      comment.insertPicture("PNG".getBytes());
      waitFor(( ) -> TestControls.texts(comment.getShell()).contains(problem));
      assertEquals(COMMENT, comment.getMarkdown());
      assertTrue(TestControls.button(comment.getShell(), "Submit Review").getEnabled());
      Label label = TestControls.all(comment.getShell(), Label.class).stream()
          .filter(control -> problem.equals(control.getText())).findFirst().orElseThrow();
      waitFor(( ) -> label.getSize().y > 0 && label.getLocation().y >= comment.getLocation().y + comment.getSize().y);
      assertFalse(comment.canUndo());
    });
  }

  private static void waitFor( BooleanSupplier condition ) {
    long end = System.currentTimeMillis() + 20_000;
    while (!condition.getAsBoolean()) {
      assertTrue(System.currentTimeMillis() < end, "Timeout");
      Display.getCurrent().timerExec(50, ( ) -> {
      });
      if (!Display.getCurrent().readAndDispatch()) {
        Display.getCurrent().sleep();
      }
    }
  }

  /**
   * @return Entries without shortcuts, disabled ones in brackets.
   */
  private static List<String> openMenu( MarkdownText text ) {
    text.getMenu().notifyListeners(SWT.Show, new Event());
    return Stream.of(text.getMenu().getItems()).filter(item -> item.getStyle() != SWT.SEPARATOR)
        .map(item -> item.isEnabled() ? name(item) : "(" + name(item) + ")").toList();
  }

  private static void select( MarkdownText text, String entry ) {
    Stream.of(text.getMenu().getItems()).filter(item -> name(item).equals(entry)).findFirst().orElseThrow()
        .notifyListeners(SWT.Selection, new Event());
  }

  private static String name( MenuItem item ) {
    return item.getText().replace("&", "").replaceFirst("\t.*", "");
  }
}
