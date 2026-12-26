package com.anaptecs.jeaf.developer.assistant.markdown;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Event;
import org.eclipse.ui.ISharedImages;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.eclipse.ui.PlatformUI;

import com.anaptecs.jeaf.live.markdown.MarkdownText;
import com.anaptecs.jeaf.live.markdown.ToggleSourceAction;

/**
 * Context menu of Markdown texts that can be edited.
 */
public final class MarkdownContextMenu {
  private final MarkdownText text;

  private final Consumer<String> linkOpener;

  /**
   * Link for which the menu was opened or <code>null</code>.
   */
  private String link;

  /**
   * Actions for the misspelled word for which the menu was opened.
   */
  private List<IAction> spelling = List.of();

  /**
   * Adds the menu to a text that undoes its changes itself, for example in a dialog.
   */
  public static void install( MarkdownText text ) {
    new MarkdownContextMenu(text, text::openWebPage,
        ( ) -> create("&Undo", IWorkbenchCommandConstants.EDIT_UNDO, ISharedImages.IMG_TOOL_UNDO, text.canUndo(), text::undo),
        ( ) -> create("&Redo", IWorkbenchCommandConstants.EDIT_REDO, ISharedImages.IMG_TOOL_REDO, text.canRedo(), text::redo),
        null);
  }

  /**
   * @param undo Is called whenever the menu is opened, same for redo.
   * @param find <code>null</code> if the text can't be searched.
   */
  MarkdownContextMenu( MarkdownText text, Consumer<String> linkOpener, Supplier<IAction> undo, Supplier<IAction> redo,
      IAction find ) {
    this.text = text;
    this.linkOpener = linkOpener;
    IAction toggleSource = new ToggleSourceAction(text);
    // Shows the shortcut
    toggleSource.setActionDefinitionId(ToggleSourceAction.COMMAND);
    MenuManager menu = new MenuManager();
    menu.setRemoveAllWhenShown(true);
    menu.addMenuListener(manager -> {
      if (!spelling.isEmpty()) {
        spelling.forEach(manager::add);
        manager.add(new Separator());
      }
      if (link != null) {
        manager.add(createOpenLink(link));
        manager.add(new Separator());
      }
      boolean editable = text.getEditable();
      boolean selected = text.getSelectionCount() > 0;
      manager.add(undo.get());
      manager.add(redo.get());
      manager.add(new Separator());
      manager.add(create("Cu&t", IWorkbenchCommandConstants.EDIT_CUT, ISharedImages.IMG_TOOL_CUT, selected && editable,
          text::cut));
      manager.add(create("&Copy", IWorkbenchCommandConstants.EDIT_COPY, ISharedImages.IMG_TOOL_COPY, selected, text::copy));
      manager.add(create("&Paste", IWorkbenchCommandConstants.EDIT_PASTE, ISharedImages.IMG_TOOL_PASTE, editable, text::paste));
      manager.add(create("Select &All", IWorkbenchCommandConstants.EDIT_SELECT_ALL, null, true, text::selectAll));
      manager.add(new Separator());
      if (find != null) {
        manager.add(find);
        manager.add(new Separator());
      }
      manager.add(toggleSource);
    });
    text.addListener(SWT.MenuDetect, this::findWord);
    text.setMenu(menu.createContextMenu(text));
    text.addDisposeListener(event -> menu.dispose());
  }

  private void findWord( Event event ) {
    Point position = text.toControl(event.x, event.y);
    if (event.detail == SWT.MENU_KEYBOARD) {
      position = text.getLocationAtOffset(text.getCaretOffset());
      position.y += text.getLineHeight(text.getCaretOffset()) / 2;
    }
    link = text.linkAt(position.x, position.y);
    spelling = text.getSpellingActions(position.x, position.y);
    if (spelling.isEmpty() && event.detail == SWT.MENU_KEYBOARD) {
      // Cursor is behind the word
      spelling = text.getSpellingActions(position.x - 1, position.y);
    }
  }

  private IAction createOpenLink( String address ) {
    return new Action("&Open Link") {
      @Override
      public void run( ) {
        linkOpener.accept(address);
      }
    };
  }

  /**
   * @param image Image of Eclipse or <code>null</code>.
   */
  private static IAction create( String name, String command, String image, boolean enabled, Runnable task ) {
    IAction action = new Action(name) {
      @Override
      public void run( ) {
        task.run();
      }
    };
    action.setActionDefinitionId(command);
    action.setEnabled(enabled);
    if (image != null) {
      action.setImageDescriptor(PlatformUI.getWorkbench().getSharedImages().getImageDescriptor(image));
    }
    return action;
  }
}
