package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.browser.LocationListener;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Text;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.Colors;

/**
 * Shows generated pages or a message. Links are opened in the browser of the user.
 */
final class PageBrowser extends Composite {
  private final StackLayout layout = new StackLayout();

  private final Text message;

  /**
   * <code>null</code> if there is no browser.
   */
  private final Browser browser;

  private String browserError;

  /**
   * Counts pages and messages, so that outdated pages are not shown.
   */
  private int content;

  /**
   * @param scriptListener Receives addresses opened by scripts of the page, <code>null</code> if scripts are not
   *        needed.
   */
  PageBrowser( Composite parent, Consumer<String> scriptListener ) {
    super(parent, SWT.NONE);
    setLayout(layout);
    message = new Text(this, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP);
    browser = createBrowser(scriptListener);
  }

  private Browser createBrowser( Consumer<String> scriptListener ) {
    Browser newBrowser;
    try {
      newBrowser = new Browser(this, SWT.NONE);
    }
    catch (SWTError e) {
      // e.g. WebKit is not installed on Linux
      browserError = e.getMessage();
      return null;
    }
    newBrowser.setJavascriptEnabled(scriptListener != null);
    newBrowser.addLocationListener(LocationListener.changingAdapter(event -> {
      if (event.location.startsWith("about:")) {
        return;
      }
      event.doit = false;
      if (scriptListener != null && event.location.startsWith(DiffPage.SCRIPT_SCHEME)) {
        scriptListener.accept(event.location);
      }
      else {
        WebLinks.open(event.location, getShell());
      }
    }));
    return newBrowser;
  }

  /**
   * @return Browser or <code>null</code> if it is not available.
   */
  Browser getBrowser( ) {
    return browser;
  }

  void showMessage( String text ) {
    content++;
    message.setText(text);
    setTopControl(message);
  }

  /**
   * @param page Creates the page with the colors of the current theme.
   */
  void showPage( Function<Colors, String> page ) {
    if (browser == null) {
      showMessage("Unable to show the page: " + browserError);
      return;
    }
    int newContent = ++content;
    setTopControl(browser);
    // The theme sets the colors of new controls before the next event is processed
    getDisplay().asyncExec(( ) -> {
      if (!browser.isDisposed() && content == newContent) {
        browser.setText(page.apply(new Colors(css(browser.getBackground()), css(browser.getForeground()),
            css(JFaceColors.getHyperlinkText(getDisplay())))), false);
      }
    });
  }

  private void setTopControl( Control control ) {
    layout.topControl = control;
    layout();
  }

  private static String css( Color color ) {
    return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
  }

  @Override
  public boolean setFocus( ) {
    return layout.topControl.setFocus();
  }
}
