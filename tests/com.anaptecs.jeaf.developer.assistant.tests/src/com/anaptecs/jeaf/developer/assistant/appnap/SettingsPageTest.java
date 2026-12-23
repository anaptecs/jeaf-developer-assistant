package com.anaptecs.jeaf.developer.assistant.appnap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.preference.IPreferenceNode;
import org.eclipse.jface.preference.IPreferencePage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.anaptecs.jeaf.developer.assistant.UI;

class SettingsPageTest {
  @BeforeEach
  @AfterEach
  void useDefault( ) {
    AppNap.getSettings().setToDefault(AppNap.PREVENT);
    AppNap.update();
  }

  @Test
  void preventAppNap( ) {
    boolean mac = Platform.OS.isMac();
    UI.run(( ) -> {
      assertEquals(mac, AppNap.isPrevented());
      change(true, false);
      assertFalse(AppNap.isPrevented());
      // Same result as after a restart of Eclipse
      new AppNapStartup().earlyStartup();
      assertFalse(AppNap.isPrevented());
      change(false, true);
      assertEquals(mac, AppNap.isPrevented());
    });
  }

  private static void change( boolean expected, boolean prevent ) {
    IPreferenceNode node = PlatformUI.getWorkbench().getPreferenceManager()
        .find("com.anaptecs.jeaf.developer.assistant.settings");
    node.createPage();
    IPreferencePage page = node.getPage();
    Shell shell = new Shell();
    try {
      page.createControl(shell);
      Button button = findCheckbox((Composite) page.getControl());
      assertEquals(Platform.OS.isMac(), button.isEnabled());
      assertEquals(expected, button.getSelection());
      button.setSelection(prevent);
      assertTrue(page.performOk());
      assertEquals(prevent, AppNap.getSettings().getBoolean(AppNap.PREVENT));
    }
    finally {
      node.disposeResources();
      shell.dispose();
    }
  }

  private static Button findCheckbox( Composite parent ) {
    for (Control child : parent.getChildren()) {
      if (child instanceof Button button && (button.getStyle() & SWT.CHECK) != 0) {
        return button;
      }
      if (child instanceof Composite composite) {
        Button button = findCheckbox(composite);
        if (button != null) {
          return button;
        }
      }
    }
    return null;
  }
}
