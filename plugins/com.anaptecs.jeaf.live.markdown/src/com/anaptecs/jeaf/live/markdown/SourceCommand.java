package com.anaptecs.jeaf.live.markdown;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.swt.SWT;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.contexts.IContextActivation;
import org.eclipse.ui.contexts.IContextService;
import org.eclipse.ui.handlers.IHandlerActivation;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.ui.keys.IBindingService;

/**
 * Command that switches between live editing and source. It is available while a text that can be edited has the focus.
 */
final class SourceCommand {
  static final String ID = "com.anaptecs.jeaf.live.markdown.toggleSource";

  static final String CONTEXT = "com.anaptecs.jeaf.live.markdown.editing";

  private final MarkdownText text;

  private final IContextService contexts = PlatformUI.getWorkbench().getService(IContextService.class);

  private final IHandlerService handlers = PlatformUI.getWorkbench().getService(IHandlerService.class);

  private boolean focused;

  /**
   * <code>null</code> if there is none or it is not known yet.
   */
  private String shortcut;

  /**
   * <code>null</code> if the command is not available.
   */
  private IContextActivation context;

  private IHandlerActivation handler;

  SourceCommand( MarkdownText text ) {
    this.text = text;
    text.addListener(SWT.FocusIn, event -> setFocused(true));
    text.addListener(SWT.FocusOut, event -> setFocused(false));
    text.addDisposeListener(event -> {
      focused = false;
      update();
    });
  }

  private void setFocused( boolean newFocused ) {
    focused = newFocused;
    update();
    text.fireModeChanged();
  }

  /**
   * @return Shortcut for the user or <code>null</code>.
   */
  String getShortcut( ) {
    return shortcut;
  }

  /**
   * Has to be called after the mode was changed.
   */
  void update( ) {
    boolean available = focused && text.getMode() != MarkdownMode.DISPLAY;
    if (available && context == null) {
      context = contexts.activateContext(CONTEXT);
      handler = handlers.activateHandler(ID, new AbstractHandler() {
        @Override
        public Object execute( ExecutionEvent event ) {
          text.toggleSource();
          return null;
        }
      });
      // Is only available while the context is active, and may have been changed in the settings
      shortcut = PlatformUI.getWorkbench().getService(IBindingService.class).getBestActiveBindingFormattedFor(ID);
    }
    else if (!available && context != null) {
      contexts.deactivateContext(context);
      handlers.deactivateHandler(handler);
      context = null;
      handler = null;
    }
  }
}
