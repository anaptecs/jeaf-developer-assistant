package com.anaptecs.jeaf.live.markdown;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.jface.action.ToolBarManager;
import org.eclipse.jface.bindings.Binding;
import org.eclipse.jface.bindings.keys.KeySequence;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.contexts.IContextActivation;
import org.eclipse.ui.contexts.IContextService;
import org.eclipse.ui.handlers.IHandlerService;
import org.eclipse.ui.keys.IBindingService;
import org.junit.jupiter.api.Test;

class ToggleSourceTest {
  private static final String TEXT_EDITOR = "org.eclipse.ui.textEditorScope";

  private static final String ZOOM_OUT = "org.eclipse.ui.edit.text.zoomOut";

  private static <T> T service( Class<T> type ) {
    return PlatformUI.getWorkbench().getService(type);
  }

  /**
   * @return Command that is executed with the shortcut or <code>null</code>.
   */
  private static String findCommand( ) throws Exception {
    Binding binding = service(IBindingService.class).getPerfectMatch(KeySequence.getInstance("M1+-"));
    return binding == null ? null : binding.getParameterizedCommand().getId();
  }

  @Test
  void hasPriorityOverZoomInTextEditors( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      // The window with the focus is not known in the tests
      text.notifyListeners(SWT.FocusOut, new Event());
      IContextActivation editor = service(IContextService.class).activateContext(TEXT_EDITOR);
      try {
        assertEquals(ZOOM_OUT, findCommand());
        text.notifyListeners(SWT.FocusIn, new Event());
        assertEquals(SourceCommand.ID, findCommand());
        text.notifyListeners(SWT.FocusOut, new Event());
        assertEquals(ZOOM_OUT, findCommand());
      }
      finally {
        service(IContextService.class).deactivateContext(editor);
      }
    });
  }

  @Test
  void switchesBetweenLiveEditingAndSource( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      text.setMarkdown("Some **bold** text");
      text.setSourceCaret(15);
      text.notifyListeners(SWT.FocusIn, new Event());
      IHandlerService handlers = service(IHandlerService.class);
      handlers.executeCommand(SourceCommand.ID, null);
      assertEquals(MarkdownMode.SOURCE, text.getMode());
      assertEquals("Some **bold** text", text.getText());
      assertEquals(15, text.getSourceCaret());
      handlers.executeCommand(SourceCommand.ID, null);
      assertEquals(MarkdownMode.LIVE, text.getMode());
      assertEquals("Some bold text", text.getText());
      assertEquals(15, text.getSourceCaret());
    });
  }

  @Test
  void isNotAvailableForDisplay( ) {
    UI.run(MarkdownMode.DISPLAY, text -> {
      text.notifyListeners(SWT.FocusIn, new Event());
      IContextService contexts = service(IContextService.class);
      assertFalse(contexts.getActiveContextIds().contains(SourceCommand.CONTEXT));
      text.setMode(MarkdownMode.LIVE);
      assertTrue(contexts.getActiveContextIds().contains(SourceCommand.CONTEXT));
      text.setMode(MarkdownMode.DISPLAY);
      assertFalse(contexts.getActiveContextIds().contains(SourceCommand.CONTEXT));
      text.toggleSource();
      assertEquals(MarkdownMode.DISPLAY, text.getMode());
      text.setMode(MarkdownMode.SOURCE);
      text.dispose();
      assertFalse(contexts.getActiveContextIds().contains(SourceCommand.CONTEXT));
    });
  }

  @Test
  void buttonShowsMode( ) {
    UI.run(MarkdownMode.LIVE, text -> {
      ToolBarManager manager = new ToolBarManager(SWT.FLAT);
      manager.add(new ToggleSourceAction(text));
      ToolBar toolBar = manager.createControl(text.getParent());
      ToolItem button = toolBar.getItem(0);
      assertNotNull(button.getImage());
      assertFalse(button.getSelection());
      text.notifyListeners(SWT.FocusIn, new Event());
      String shortcut = KeySequence.getInstance("M1+-").format();
      assertEquals("Show Markdown Source (" + shortcut + ")", button.getToolTipText());
      button.setSelection(true);
      button.notifyListeners(SWT.Selection, new Event());
      assertEquals(MarkdownMode.SOURCE, text.getMode());
      assertTrue(button.getSelection());
      text.toggleSource();
      assertFalse(button.getSelection());
      text.setMode(MarkdownMode.DISPLAY);
      assertFalse(button.getEnabled());
    });
  }
}
