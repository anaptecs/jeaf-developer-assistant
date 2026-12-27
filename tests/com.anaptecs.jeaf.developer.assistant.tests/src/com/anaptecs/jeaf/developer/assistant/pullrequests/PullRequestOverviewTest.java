package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.resource.FontRegistry;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.UI;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Request;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Anchor;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Comment;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentKind;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CommentThread;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Commit;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Side;
import com.anaptecs.jeaf.live.markdown.MarkdownText;
import com.google.gson.JsonParser;

class PullRequestOverviewTest {
  private static final PullRequest PULL_REQUEST = PullRequestBranchTest.pullRequest(false);

  private static final Instant DATE = Instant.parse("2026-12-20T09:00:00Z");

  private static final Mergeability MERGEABLE = new Mergeability(MergeState.MERGEABLE, List.of());

  private final List<String> openedThreads = new ArrayList<>();

  private Shell shell;

  private PullRequestSession session;

  private PullRequestOverview overview;

  @BeforeEach
  void resetWidth( ) {
    UI.run(( ) -> PullRequestOverview.getSettings().put(PullRequestOverview.STATUS_WIDTH, (String) null));
  }

  @AfterEach
  void close( ) {
    UI.run(( ) -> {
      if (shell != null) {
        shell.dispose();
      }
    });
    resetWidth();
  }

  private void open( PullRequestLoader loader ) {
    UI.run(( ) -> {
      session = new PullRequestSession(PULL_REQUEST, loader, ( ) -> {
      });
      shell = new Shell(Display.getCurrent(), SWT.SHELL_TRIM);
      shell.setLayout(new FillLayout());
      overview = new PullRequestOverview(shell, session, openedThreads::add);
      setWidth(80);
      shell.open();
    });
  }

  /**
   * @param size Multiple of the font size.
   */
  private void setWidth( int size ) {
    shell.setSize(shell.computeTrim(0, 0, (int) (size * EclipseFonts.getSize()), 500).width, 500);
    shell.layout();
  }

  private void show( PullRequestDetails details ) {
    session.setDetails(new Loaded<>(details, null));
  }

  private static Comment comment( String id, CommentKind kind, boolean own, String text ) {
    return new Comment(id, kind, new User(own ? "jane" : "ben", ""), own, false, DATE, new RichText(text, ""));
  }

  private static CommentThread thread( Comment... comments ) {
    return new CommentThread("", null, false, List.of(comments));
  }

  private static PullRequestDetails details( String description, CommentThread... threads ) {
    return details(description, List.of(), MERGEABLE, List.of(), List.of(threads));
  }

  private static PullRequestDetails details( String description, List<Reviewer> reviewers, Mergeability mergeability,
      List<Check> checks, List<CommentThread> threads ) {
    return new PullRequestDetails(new RichText(description, ""), "abc", "", reviewers, null, mergeability, null, checks,
        Map.of(), threads, List.of(new Commit("ab12cd3", "Subject & <b>", new User("Jane Doe", ""), DATE, "https://example.org/1")),
        List.of(), false, List.of());
  }

  private <T extends Control> T first( Class<T> type ) {
    return TestControls.all(overview, type).get(0);
  }

  @Test
  void sections( ) {
    open(null);
    UI.run(( ) -> {
      show(details("Some **text**", List.of(new Reviewer(new User("R&D", ""), ReviewStatus.APPROVED)),
          new Mergeability(MergeState.BLOCKED, List.of("Reason")),
          List.of(new Check("build", CheckState.FAILED, "javascript:alert(1)", "build", DATE, false)),
          List.of(new CommentThread("T1", new Anchor("src/a/A.java", Side.NEW, 3, Side.NEW, 5, true), true,
              List.of(comment("1", CommentKind.LINE, false, "Why?"), comment("2", CommentKind.LINE, true, "Because"))),
              new CommentThread("T2", new Anchor("pom.xml", Side.NEW, 0, Side.NEW, 0, false), false,
                  List.of(comment("3", CommentKind.LINE, false, "Version"))),
              thread(comment("4", CommentKind.REVIEW, true, "Review")))));
      String date = Controls.DATE.format(DATE);
      assertEquals(List.of("Description", "Some **text**", "Comments", "4", //
          "A.java:3-5", "src/a (outdated)", "[Resolved]", "ben", date, "Why?", "jane", date, "Edit", "Delete", "Because", //
          "pom.xml", "", "ben", date, "Version", //
          // GitHub doesn't delete submitted reviews
          "jane", date, "Edit", "Review", //
          "Commits", "1", "ab12cd3", "Subject & <b>", "Jane Doe", date), TestControls.texts(first(DiscussionView.class)));
      assertEquals(List.of("Builds", "✗", "build", "Failed", "Merge", "✗", MergeState.BLOCKED.label, "•", "Reason", "Reviewers",
          "1", "✓", "R&D", ReviewStatus.APPROVED.label), TestControls.texts(first(StatusView.class)));
      // Only web addresses are links
      assertEquals(List.of(), TestControls.links(overview, "build"));

      TestControls.click(TestControls.links(overview, "A.java:3-5").get(0));
      assertEquals(List.of("T1"), openedThreads);
      show(details(""));
      assertEquals(List.of("Description", "No description", "Comments", "0", "Commits"),
          TestControls.texts(first(DiscussionView.class)).subList(0, 5));
    });
  }

  @Test
  void picturesNextToNames( ) {
    open(null);
    UI.run(( ) -> {
      show(details("", List.of(new Reviewer(new User("anna", ""), ReviewStatus.APPROVED)), MERGEABLE, List.of(),
          List.of(thread(comment("1", CommentKind.GENERAL, false, "Text")))));
      List<UserPicture> pictures = TestControls.all(overview, UserPicture.class);
      assertEquals(List.of("ben", "Jane Doe", "anna"), pictures.stream().map(picture -> picture.getUser().name()).toList());
      for (UserPicture picture : pictures) {
        Control[] row = picture.getParent().getChildren();
        Label name = (Label) row[List.of(row).indexOf(picture) + 1];
        assertEquals(picture.getUser().name(), name.getText());
        assertTrue(picture.getSize().x > 0);
        // On the same line
        assertEquals(name.getLocation().y + name.getSize().y / 2.0, picture.getLocation().y + picture.getSize().y / 2.0, 1);
      }
    });
  }

  @Test
  void reviewersByStatusAndName( ) {
    open(null);
    UI.run(( ) -> {
      show(details("", List.of(new Reviewer(new User("R6", ""), ReviewStatus.PENDING), new Reviewer(new User("r5", ""), ReviewStatus.PENDING),
          new Reviewer(new User("R4", ""), ReviewStatus.COMMENTED), new Reviewer(new User("R3", ""), ReviewStatus.CHANGES_REQUESTED),
          new Reviewer(new User("R2", ""), ReviewStatus.APPROVED), new Reviewer(new User("R1", ""), ReviewStatus.APPROVED)), MERGEABLE, List.of(), List.of()));
      assertEquals(List.of("R1", "R2", "R3", "R4", "r5", "R6"),
          TestControls.texts(overview).stream().filter(text -> text.matches("[Rr]\\d")).toList());
    });
  }

  @Test
  void onlyNewestBuildIsVisible( ) {
    open(null);
    UI.run(( ) -> {
      List<Check> checks = IntStream.range(0, 5).mapToObj(i -> new Check("B" + i, CheckState.SUCCESSFUL,
          "https://example.org", i > 2 ? "job" + i : "job0", DATE.minusSeconds(i), i == 4)).toList();
      show(details("", List.of(), MERGEABLE, checks, List.of()));
      assertEquals(List.of("B0"), builds());
      TestControls.toggle(TestControls.section(overview, "1 more"));
      assertEquals(List.of("B0", "B3"), builds());
      TestControls.toggle(TestControls.section(overview, "3 earlier builds"));
      assertEquals(List.of("B0", "B3", "B1", "B2", "B4"), builds());
      Control last = TestControls.links(overview, "B4").get(0);
      assertTrue(last.getSize().y > 0 && last.getParent().getSize().y >= last.getLocation().y + last.getSize().y);

      // Still visible after a refresh
      show(details("Changed", List.of(), MERGEABLE, new ArrayList<>(checks), List.of()));
      assertEquals(5, builds().size());
      show(details(""));
      assertTrue(TestControls.texts(overview).contains("No builds"));
    });
  }

  private List<String> builds( ) {
    return TestControls.texts(first(StatusView.class)).stream().filter(text -> text.matches("B\\d")).toList();
  }

  @Test
  void cancelEditing( ) {
    open(null);
    UI.run(( ) -> {
      show(details("", thread(comment("1", CommentKind.GENERAL, true, "Old **text**")),
          thread(comment("2", CommentKind.GENERAL, false, "Other"))));
      assertEquals(1, TestControls.links(overview, "Edit").size());
      MarkdownText field = edit();
      assertEquals("Old **text**", field.getMarkdown());
      assertEquals(List.of(), TestControls.links(overview, "Edit"));
      assertTrue(field.isFocusControl() || shell.getDisplay().getActiveShell() != shell);
      // Never empty
      field.replaceMarkdown(0, field.getMarkdown().length(), " ");
      assertFalse(TestControls.button(overview, "Save").getEnabled());
      TestControls.press(overview, "Cancel");
      assertTrue(field.isDisposed());
      assertTrue(TestControls.texts(overview).contains("Old **text**"));

      // Nothing is sent without a change
      edit();
      TestControls.press(overview, "Save");
      assertNull(field());
    });
  }

  /**
   * On Linux, the parents of a control get the focus while it is disposed.
   */
  @Test
  void focusWhileControlsAreDisposed( ) {
    open(null);
    UI.run(( ) -> {
      show(details("", thread(comment("1", CommentKind.GENERAL, true, "Text"))));
      edit();
      List<Boolean> focused = new ArrayList<>();
      TestControls.button(overview, "Save").addDisposeListener(event -> focused.add(overview.setFocus()));
      TestControls.press(overview, "Cancel");
      assertEquals(1, focused.size());
      assertNull(field());

      edit();
      TestControls.button(overview, "Save").addDisposeListener(event -> focused.add(overview.setFocus()));
      first(StatusView.class).addDisposeListener(event -> focused.add(overview.setFocus()));
      overview.dispose();
      assertEquals(3, focused.size());
    });
  }

  private MarkdownText edit( ) {
    TestControls.click(TestControls.links(overview, "Edit").get(0));
    return field();
  }

  /**
   * @return Field to change a comment or <code>null</code>.
   */
  private MarkdownText field( ) {
    return TestControls.all(overview, MarkdownText.class).stream().filter(MarkdownText::getEditable).findFirst().orElse(null);
  }

  @Test
  void fieldGrowsWithText( ) throws Exception {
    open(null);
    AtomicInteger height = new AtomicInteger();
    UI.run(( ) -> {
      show(details("", thread(comment("1", CommentKind.GENERAL, true, "Text"))));
      edit();
    });
    waitFor(( ) -> field().getSize().y > 0, "Field is not visible");
    UI.run(( ) -> {
      height.set(field().getSize().y);
      field().replaceMarkdown(0, 0, "Line\n\n".repeat(6));
    });
    waitFor(( ) -> field().getSize().y > height.get(), "Field has not grown");
    UI.run(( ) -> field().replaceMarkdown(0, 0, "Line\n\n".repeat(50)));
    waitFor(( ) -> field().getSize().y == (int) (25 * EclipseFonts.getSize()), "Height of the field is wrong");
  }

  @Test
  void changedTextIsKept( ) {
    open(null);
    UI.run(( ) -> {
      CommentThread first = thread(comment("1", CommentKind.GENERAL, true, "Text"));
      show(details("", first));
      MarkdownText field = edit();
      field.replaceMarkdown(0, 0, "New ");
      show(details("Changed", thread(comment("0", CommentKind.GENERAL, false, "Before")),
          thread(comment("1", CommentKind.GENERAL, true, "Changed on the server")),
          thread(comment("2", CommentKind.GENERAL, false, "After"))));
      assertSame(field, field());
      assertEquals("New Text", field.getMarkdown());
      assertEquals(List.of("Before", "New Text", "After"), TestControls.texts(first(DiscussionView.class)).stream()
          .filter(List.of("Before", "New Text", "After")::contains).toList());

      session.setDetails(new Loaded<>(null, "Not available"));
      show(details(""));
      assertSame(field, field());
      assertTrue(TestControls.texts(overview).contains("The comment was deleted in the meantime."));
      TestControls.press(overview, "Cancel");
      show(details("Next"));
      assertFalse(TestControls.texts(overview).contains("jane"));
    });
  }

  @Test
  void screenshot( ) throws Exception {
    AtomicReference<Response> answer = new AtomicReference<>(new Response(422, "{\"message\":\"Not allowed\"}"));
    try (FakeServer server = new FakeServer(request -> request.resource().startsWith("/user-attachments/") ? answer.get()
        : GitHubServerTest.upload(request))) {
      open(new PullRequestLoader(uri -> Optional.of(new ServerLogin("user", "token")), server.uri()));
      UI.run(( ) -> {
        show(details("", thread(comment("1", CommentKind.GENERAL, true, "Text"))));
        edit().insertPicture("PNG".getBytes());
        assertFalse(TestControls.button(overview, "Save").getEnabled());
      });
      waitFor(( ) -> TestControls.texts(overview).contains("Server answered with HTTP 422: Not allowed"), "Error is not shown");
      UI.run(( ) -> {
        assertEquals("Text", field().getMarkdown());
        assertTrue(TestControls.button(overview, "Save").getEnabled());
        answer.set(new Response(201, "{\"url\":\"https://example.org/1\"}"));
        field().insertPicture("PNG".getBytes());
      });
      waitFor(( ) -> field().getMarkdown().equals("![Screenshot](https://example.org/1)Text"), "Screenshot was not added");
      UI.run(( ) -> {
        assertFalse(TestControls.texts(overview).contains("Server answered with HTTP 422: Not allowed"));
        // The answer of the server is ignored
        field().insertPicture("PNG".getBytes());
        TestControls.press(overview, "Cancel");
      });
    }
  }

  @Test
  void saveComment( ) throws Exception {
    AtomicReference<String> error = new AtomicReference<>("Not allowed");
    AtomicReference<String> text = new AtomicReference<>("First");
    try (FakeServer server = new FakeServer(request -> {
      if (!request.body().contains("\"mutation(")) {
        return Response.ok(GitHubServerTest.DETAILS.replace("\"viewerDidAuthor\": false", "\"viewerDidAuthor\": true")
            .replace("\"body\": \"First\"", "\"body\": \"" + text.get() + "\""));
      }
      if (error.get() != null) {
        return Response.ok("{\"data\":{},\"errors\":[{\"message\":\"" + error.get() + "\"}]}");
      }
      text.set("Second");
      return Response.ok("{\"data\":{\"updateIssueComment\":{},\"deleteIssueComment\":{}}}");
    })) {
      open(new PullRequestLoader(uri -> Optional.of(new ServerLogin("user", "token")), server.uri()));
      UI.run(session::refresh);
      waitFor(( ) -> !TestControls.links(overview, "Edit").isEmpty(), "Comments are not shown");
      UI.run(( ) -> {
        edit().replaceMarkdown(0, 5, "Second");
        TestControls.press(overview, "Save");
        assertFalse(field().getEnabled());
      });
      // Text is not lost
      waitFor(( ) -> TestControls.texts(overview).contains("Not allowed"), "Error is not shown");
      UI.run(( ) -> {
        assertEquals("Second", field().getMarkdown());
        assertTrue(field().getEnabled());
        error.set(null);
        // Same as the button
        Event event = new Event();
        event.character = SWT.CR;
        event.keyCode = SWT.CR;
        event.stateMask = SWT.MOD1;
        field().notifyListeners(SWT.KeyDown, event);
      });
      waitFor(( ) -> field() == null && TestControls.texts(overview).contains("Second"), "Comment was not saved");
      assertEquals(2, inputs(server, "updateIssueComment").size());
      assertEquals("{\"id\":\"I1\",\"body\":\"Second\"}", inputs(server, "updateIssueComment").get(1));

      UI.runWithDialog(( ) -> TestControls.click(TestControls.links(overview, "Delete").get(0)),
          ( ) -> TestControls.press(deleteDialog(), IDialogConstants.CANCEL_LABEL));
      UI.runWithDialog(( ) -> TestControls.click(TestControls.links(overview, "Delete").get(0)),
          ( ) -> Stream.of("Delete", IDialogConstants.OK_LABEL).filter(name -> TestControls.all(deleteDialog(), Button.class)
              .stream().anyMatch(button -> name.equals(button.getText()))).findFirst()
              .ifPresent(name -> TestControls.press(deleteDialog(), name)));
      waitFor(( ) -> !inputs(server, "deleteIssueComment").isEmpty(), "Comment was not deleted");
      assertEquals(List.of("{\"id\":\"I1\"}"), inputs(server, "deleteIssueComment"));
      waitFor(( ) -> server.requests.size() == 7, "Details were not loaded again");
    }
  }

  private static Shell deleteDialog( ) {
    return Stream.of(Display.getCurrent().getShells()).filter(dialog -> "Delete Comment".equals(dialog.getText())).findFirst()
        .orElseThrow();
  }

  private static List<String> inputs( FakeServer server, String mutation ) {
    return server.requests.stream().map(Request::body).filter(body -> body.contains("\"mutation(") && body.contains(mutation + "("))
        .map(body -> JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("variables").get("input").toString()).toList();
  }

  @Test
  void columns( ) {
    open(null);
    UI.run(( ) -> {
      show(details("Text", List.of(new Reviewer(new User("anna", ""), ReviewStatus.APPROVED)), MERGEABLE, List.of(), List.of()));
      StatusView status = first(StatusView.class);
      DiscussionView discussion = first(DiscussionView.class);
      assertNotSame(ScrollArea.of(status), ScrollArea.of(discussion));
      assertEquals(2, TestControls.all(overview, ScrolledColumn.class).size());

      // Status is shown first if there is not enough space
      setWidth(50);
      assertEquals(1, TestControls.all(overview, ScrolledColumn.class).size());
      assertSame(ScrollArea.of(status), ScrollArea.of(discussion));
      assertTrue(status.getLocation().y + status.getSize().y < discussion.getLocation().y);
      assertEquals(status.getSize().x, discussion.getSize().x);
      setWidth(80);
      assertNotSame(ScrollArea.of(status), ScrollArea.of(discussion));
    });
  }

  @Test
  void widthOfStatus( ) {
    open(null);
    UI.run(( ) -> {
      show(details("Text", List.of(new Reviewer(new User("anna", ""), ReviewStatus.APPROVED)), MERGEABLE, List.of(), List.of()));
      int defaultWidth = statusWidth();
      drag(-50);
      assertEquals(defaultWidth + 50, statusWidth(), 1);
      // Also used for the next pull request
      Loaded<PullRequestDetails> details = session.details();
      session = new PullRequestSession(PULL_REQUEST, null, null);
      PullRequestOverview next = new PullRequestOverview(shell, session, id -> {
      });
      session.setDetails(details);
      overview.dispose();
      overview = next;
      shell.layout();
      assertEquals(defaultWidth + 50, statusWidth(), 1);
      Canvas divider = divider();
      divider.notifyListeners(SWT.MouseDoubleClick, new Event());
      assertEquals(defaultWidth, statusWidth());

      // Reviewers and the merge status are always shown on one line
      drag(10000);
      int minWidth = statusWidth();
      String longReason = "Very long reason. ".repeat(20).strip();
      String name = "somebody with a long name (department and location)";
      show(details("Text", List.of(new Reviewer(new User(name, ""), ReviewStatus.PENDING)),
          new Mergeability(MergeState.BLOCKED, List.of(longReason)),
          List.of(), List.of()));
      assertTrue(statusWidth() > minWidth, statusWidth() + " " + minWidth);
      for (String text : List.of(name, MergeState.BLOCKED.label, ReviewStatus.PENDING.label)) {
        Label label = label(text);
        assertEquals(label.computeSize(SWT.DEFAULT, SWT.DEFAULT), label.getSize());
        assertTrue(label.getParent().getSize().x >= label.getLocation().x + label.getSize().x, text);
      }
      // Reasons are wrapped
      Label reason = label(longReason);
      assertTrue(reason.getSize().y > label(name).getSize().y);
      assertTrue(reason.getParent().getSize().x >= reason.getLocation().x + reason.getSize().x);
    });
  }

  private Label label( String text ) {
    return TestControls.all(overview, Label.class).stream().filter(label -> text.equals(label.getText())).findFirst().orElseThrow();
  }

  private int statusWidth( ) {
    return ((ScrolledColumn) ScrollArea.of(first(StatusView.class))).getSize().x;
  }

  private Canvas divider( ) {
    return TestControls.all(overview, Canvas.class).stream().filter(canvas -> canvas.getToolTipText() != null
        && canvas.getToolTipText().startsWith("Drag")).findFirst().orElseThrow();
  }

  private void drag( int distance ) {
    Canvas divider = divider();
    Event event = new Event();
    event.button = 1;
    event.x = divider.getSize().x / 2;
    divider.notifyListeners(SWT.MouseDown, event);
    event = new Event();
    event.x = divider.getSize().x / 2 + distance;
    divider.notifyListeners(SWT.MouseMove, event);
    divider.notifyListeners(SWT.MouseUp, new Event());
  }

  @Test
  void scrollColumnsSeparately( ) {
    open(null);
    UI.run(( ) -> {
      List<Reviewer> reviewers = IntStream.range(0, 60).mapToObj(i -> new Reviewer(new User("R" + i, ""), ReviewStatus.PENDING)).toList();
      PullRequestDetails details = details("Line\n\n".repeat(60), reviewers, MERGEABLE, List.of(), List.of());
      show(details);
      ScrolledColumn main = (ScrolledColumn) ScrollArea.of(first(DiscussionView.class));
      ScrolledColumn side = (ScrolledColumn) ScrollArea.of(first(StatusView.class));
      // Keys also work in the texts
      Event event = new Event();
      event.keyCode = SWT.PAGE_DOWN;
      first(MarkdownText.class).notifyListeners(SWT.KeyDown, event);
      int position = main.getOrigin().y;
      assertTrue(position > 0);
      assertEquals(0, side.getOrigin().y);
      assertTrue(side.scroll(SWT.END, 0));
      assertEquals(side.getBody().getSize().y - side.getClientArea().height, side.getOrigin().y);
      assertFalse(side.scroll('a', 0));
      assertFalse(side.scroll(SWT.END, SWT.MOD1));
      // Kept after a refresh
      show(details.withMergeability(new Mergeability(MergeState.BLOCKED, List.of())));
      assertEquals(new Point(0, position), main.getOrigin());

      overview.setFocus();
      assertTrue(main.getBody().isFocusControl() || shell.getDisplay().getActiveShell() != shell);
    });
  }

  @Test
  void followFonts( ) throws Exception {
    FontRegistry fonts = JFaceResources.getFontRegistry();
    AtomicReference<FontData[]> font = new AtomicReference<>();
    open(null);
    AtomicInteger height = new AtomicInteger();
    try {
      UI.run(( ) -> {
        font.set(fonts.getFontData(JFaceResources.DIALOG_FONT));
        show(details("Text", List.of(new Reviewer(new User("anna", ""), ReviewStatus.APPROVED)), MERGEABLE,
            List.of(new Check("A", CheckState.SUCCESSFUL, "", "a", DATE, false), new Check("B", CheckState.SUCCESSFUL, "", "a", DATE, true)),
            List.of(thread(comment("1", CommentKind.GENERAL, true, "Text")))));
        edit();
        height.set(first(StatusView.class).getSize().y);
        fonts.put(JFaceResources.DIALOG_FONT, new FontData[] { new FontData(font.get()[0].getName(), 21, SWT.NORMAL) });
        List<Control> controls = TestControls.all(overview, Control.class);
        assertTrue(controls.size() > 30);
        for (Control control : controls) {
          String text = TestControls.texts(control).stream().findFirst().orElse("");
          // Commits have the font for code
          if (!text.isEmpty() && !(control instanceof Composite) && !text.equals("ab12cd3")) {
            assertEquals(21, control.getFont().getFontData()[0].getHeight(), text);
          }
        }
        assertEquals(21, TestControls.button(overview, "Save").getFont().getFontData()[0].getHeight());
        assertEquals(21, field().getFont().getFontData()[0].getHeight());
      });
      // The shell is too narrow for two columns now
      waitFor(( ) -> first(StatusView.class).getSize().y > height.get(), "Size was not changed");
      UI.run(( ) -> assertSame(ScrollArea.of(first(StatusView.class)), ScrollArea.of(first(DiscussionView.class))));
    }
    finally {
      UI.run(( ) -> fonts.put(JFaceResources.DIALOG_FONT, font.get()));
    }
  }

  /**
   * Themes replace the colors of controls.
   */
  @Test
  void followTheme( ) throws Exception {
    open(null);
    Color background = new Color(47, 47, 47);
    Color foreground = new Color(170, 170, 170);
    UI.run(( ) -> {
      show(details("Text", List.of(new Reviewer(new User("anna", ""), ReviewStatus.APPROVED)), MERGEABLE, List.of(),
          List.of(thread(comment("1", CommentKind.GENERAL, true, "Text")))));
      assertNotEquals(label("Description").getForeground(), label("1").getForeground());
      overview.getColorReference().setBackground(background);
      overview.getColorReference().setForeground(foreground);
      TestControls.all(overview, Label.class).forEach(label -> label.setForeground(foreground));
      overview.redraw();
      TestControls.all(overview, Control.class).forEach(Control::redraw);
    });
    waitFor(( ) -> background.equals(first(MarkdownText.class).getBackground())
        && background.equals(label("Description").getBackground()) && foreground.equals(label("Description").getForeground())
        && Controls.getMutedColor().equals(label("1").getForeground()), "Colors were not changed");
  }

  private static void waitFor( Callable<Boolean> condition, String message ) throws Exception {
    long end = System.currentTimeMillis() + 10000;
    while (!PlatformUI.getWorkbench().getDisplay().syncCall(condition::call)) {
      assertTrue(System.currentTimeMillis() < end, message);
      Thread.sleep(50);
    }
  }
}
