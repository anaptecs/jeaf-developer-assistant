package com.anaptecs.jeaf.developer.assistant.pullrequests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.stream.Stream;

import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.resource.FontRegistry;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.UI;
import com.anaptecs.jeaf.developer.assistant.appnap.SettingsPage;
import com.anaptecs.jeaf.developer.assistant.pullrequests.FakeServer.Response;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.BranchDeletion;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MergeMethod;
import com.anaptecs.jeaf.developer.assistant.pullrequests.MergeOptions.MessageType;
import com.anaptecs.jeaf.live.markdown.MarkdownText;

/**
 * All texts must have the dialog font of the Eclipse settings.
 */
class FontsTest {
  private static final PullRequest PULL_REQUEST = PullRequestBranchTest.pullRequest(false);

  private static final int SIZE = 21;

  private FontData[] dialogFont;

  @BeforeEach
  void useLargeFont( ) {
    UI.run(( ) -> {
      FontRegistry fonts = JFaceResources.getFontRegistry();
      dialogFont = fonts.getFontData(JFaceResources.DIALOG_FONT);
      fonts.put(JFaceResources.DIALOG_FONT, new FontData[] { new FontData(dialogFont[0].getName(), SIZE, SWT.NORMAL) });
    });
  }

  @AfterEach
  void restoreFont( ) {
    UI.run(( ) -> JFaceResources.getFontRegistry().put(JFaceResources.DIALOG_FONT, dialogFont));
  }

  @Test
  void reviewDialog( ) throws Exception {
    try (FakeServer server = new FakeServer(request -> Response.ok(GitHubServerTest.DETAILS))) {
      PullRequestDetails details = new GitHubServer(new JsonClient(), server.uri()).loadDetails(PULL_REQUEST,
          new ServerLogin("user", "token"));
      UI.run(( ) -> check(new ReviewDialog(shell(), PULL_REQUEST, details,
          new PeopleSearch(new PullRequestSession(PULL_REQUEST, null, null)), "Obstacle", "")));
    }
  }

  @Test
  void mergeDialog( ) {
    MergeMethod squash = new MergeMethod("SQUASH", "Squash and merge", MessageType.COMPLETE, "Title (#7)");
    UI.run(( ) -> check(new MergeDialog(shell(), PULL_REQUEST, new MergeOptions(List.of(squash), BranchDeletion.OPTIONAL),
        List.of())));
  }

  @Test
  void settingsPage( ) {
    UI.run(( ) -> {
      Shell shell = new Shell();
      SettingsPage page = new SettingsPage();
      try {
        page.createControl(shell);
        assertEquals(List.of(), textsWithOtherSize(page.getControl()));
      }
      finally {
        page.dispose();
        shell.dispose();
      }
    });
  }

  @Test
  void message( ) {
    UI.run(( ) -> {
      Shell shell = new Shell();
      try {
        PageBrowser page = new PageBrowser(shell, text -> {
        });
        page.showMessage("Message");
        assertEquals(List.of(), textsWithOtherSize(page));
      }
      finally {
        shell.dispose();
      }
    });
  }

  private static void check( Dialog dialog ) {
    dialog.setBlockOnOpen(false);
    dialog.open();
    try {
      // The title has its own font setting
      assertEquals(List.of("#" + PULL_REQUEST.number() + " " + PULL_REQUEST.title()),
          textsWithOtherSize(dialog.getShell()));
    }
    finally {
      dialog.close();
    }
  }

  private static List<String> textsWithOtherSize( Control root ) {
    return controls(root).filter(control -> !text(control).isEmpty())
        .filter(control -> control.getFont().getFontData()[0].getHeight() != SIZE).map(FontsTest::text).toList();
  }

  private static Stream<Control> controls( Control control ) {
    return Stream.concat(Stream.of(control), control instanceof Composite composite
        ? Stream.of(composite.getChildren()).flatMap(FontsTest::controls) : Stream.empty());
  }

  /**
   * @return Empty for controls without text.
   */
  private static String text( Control control ) {
    return control instanceof Label label ? label.getText() : control instanceof Button button ? button.getText()
        : control instanceof Link link ? link.getText()
            : control instanceof Text || control instanceof Combo || control instanceof MarkdownText
                ? control.getClass().getSimpleName() + " field" : "";
  }

  private static Shell shell( ) {
    return PlatformUI.getWorkbench().getActiveWorkbenchWindow().getShell();
  }
}
