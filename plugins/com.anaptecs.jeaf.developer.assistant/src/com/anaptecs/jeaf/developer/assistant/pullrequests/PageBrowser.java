package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Consumer;
import java.util.function.Function;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.util.IPropertyChangeListener;
import org.eclipse.swt.SWT;
import org.eclipse.swt.SWTError;
import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.browser.LocationListener;
import org.eclipse.swt.browser.ProgressListener;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Text;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestPage.Theme;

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
   * Own pages that are not loaded yet.
   */
  private int loading;

  /**
   * <code>true</code> if the browser gets the focus as soon as its page is loaded, before that it doesn't accept it.
   */
  private boolean focusRequested;

  /**
   * @param scriptListener Receives addresses opened by scripts of the page, <code>null</code> if scripts are not
   *        needed.
   */
  PageBrowser( Composite parent, Consumer<String> scriptListener ) {
    super(parent, SWT.NONE);
    setLayout(layout);
    message = new Text(this, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP);
    EclipseFonts.follow(message, JFaceResources.DIALOG_FONT, message::setFont);
    browser = createBrowser(scriptListener);
    IPropertyChangeListener fontListener = event -> updateFonts();
    JFaceResources.getFontRegistry().addListener(fontListener);
    addDisposeListener(event -> JFaceResources.getFontRegistry().removeListener(fontListener));
  }

  private Browser createBrowser( Consumer<String> scriptListener ) {
    Browser newBrowser;
    try {
      // Older Eclipse releases use Internet Explorer on Windows by default, which can't show the pages
      newBrowser = new Browser(this, Platform.OS.isWindows() ? SWT.EDGE : SWT.NONE);
    }
    catch (SWTError e) {
      // e.g. WebKit (Linux) or WebView2 (Windows) is not installed
      browserError = e.getMessage();
      return null;
    }
    newBrowser.setJavascriptEnabled(scriptListener != null);
    newBrowser.addLocationListener(LocationListener.changingAdapter(event -> {
      if (event.location.startsWith("about:") || isOwnPage(event.location)) {
        loading = Math.max(0, loading - 1);
        return;
      }
      event.doit = false;
      if (scriptListener != null && event.location.startsWith(PageScript.SCHEME)) {
        scriptListener.accept(event.location);
      }
      else {
        WebLinks.open(event.location, getShell());
      }
    }));
    newBrowser.addProgressListener(ProgressListener.completedAdapter(event -> {
      // Another control may be used in the meantime
      if (focusRequested && layout.topControl == newBrowser && getDisplay().getFocusControl() == null) {
        focusRequested = !newBrowser.setFocus();
      }
    }));
    return newBrowser;
  }

  /**
   * Older Eclipse releases report own pages as data address with Edge. Links to such addresses are not opened.
   */
  private boolean isOwnPage( String location ) {
    return Platform.OS.isWindows() && loading > 0 && location.startsWith("data:text/html");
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
   * @param page Creates the page with the current colors and fonts.
   */
  void showPage( Function<Theme, String> page ) {
    if (browser == null) {
      showMessage("Unable to show the page: " + browserError);
      return;
    }
    int newContent = ++content;
    setTopControl(browser);
    // The theme sets the colors of new controls before the next event is processed
    getDisplay().asyncExec(( ) -> {
      if (!browser.isDisposed() && content == newContent) {
        loading++;
        browser.setText(page.apply(getTheme()), false);
      }
    });
  }

  /**
   * The page is not created again, because it may contain unfinished comments.
   */
  private void updateFonts( ) {
    if (browser != null && browser.getJavascriptEnabled()) {
      Theme theme = getTheme();
      browser.execute("(style => { style.fontSize = '" + theme.fontSize() + "'; style.setProperty('--code-size', '"
          + theme.codeSize() + "'); style.setProperty('--code-family', '" + theme.codeFamily()
          + "'); })(document.documentElement.style)");
    }
  }

  private Theme getTheme( ) {
    FontData codeFont = JFaceResources.getTextFont().getFontData()[0];
    return new Theme(css(browser.getBackground()), css(browser.getForeground()),
        css(JFaceColors.getHyperlinkText(getDisplay())), css(JFaceResources.getDialogFont().getFontData()[0]),
        css(codeFont), "\"" + codeFont.getName().replaceAll("[\"'\\\\<>]", "") + "\", ui-monospace, monospace");
  }

  /**
   * A point is one pixel on macOS, but 4/3 pixels in CSS.
   */
  private static String css( FontData font ) {
    return font.getHeight() + (Platform.OS.isMac() ? "px" : "pt");
  }

  private void setTopControl( Control control ) {
    boolean focus = layout.topControl != null && layout.topControl != control && layout.topControl.isFocusControl();
    layout.topControl = control;
    layout();
    if (focus) {
      setFocus();
    }
  }

  private static String css( Color color ) {
    return String.format("#%02x%02x%02x", color.getRed(), color.getGreen(), color.getBlue());
  }

  @Override
  public boolean setFocus( ) {
    boolean focused = layout.topControl.setFocus();
    focusRequested = !focused && layout.topControl == browser;
    // Otherwise the focus would be moved on to the tabs, which draw a frame around the title
    return focused || focusRequested;
  }
}
