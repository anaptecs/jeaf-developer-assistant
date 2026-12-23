package com.anaptecs.jeaf.developer.assistant.appnap;

import java.io.IOException;

import org.eclipse.core.runtime.ILog;
import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.preference.BooleanFieldEditor;
import org.eclipse.jface.preference.FieldEditorPreferencePage;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;

/**
 * Settings of the JEAF Developer Assistant.
 */
public class SettingsPage extends FieldEditorPreferencePage implements IWorkbenchPreferencePage {
  public SettingsPage( ) {
    super(GRID);
    setPreferenceStore(AppNap.getSettings());
  }

  @Override
  public void init( IWorkbench workbench ) {
    // Nothing to do
  }

  @Override
  protected void createFieldEditors( ) {
    Composite parent = getFieldEditorParent();
    BooleanFieldEditor prevent =
        new BooleanFieldEditor(AppNap.PREVENT, "&Prevent App Nap while Eclipse is running (macOS only)", parent);
    prevent.setEnabled(AppNap.isSupported(), parent);
    addField(prevent);
  }

  @Override
  protected Control createContents( Composite parent ) {
    Control fields = super.createContents(parent);
    createNoteComposite(parent.getFont(), (Composite) fields, "App Nap:",
        "macOS slows down applications in the background. The Mac can still go to sleep.");
    Dialog.applyDialogFont(fields);
    return fields;
  }

  @Override
  public boolean performOk( ) {
    if (!super.performOk()) {
      return false;
    }
    try {
      AppNap.getSettings().save();
      AppNap.update();
      setErrorMessage(null);
      return true;
    }
    catch (IOException | RuntimeException | LinkageError e) {
      ILog.of(SettingsPage.class).error("Unable to apply the App Nap settings.", e);
      setErrorMessage("Unable to apply the App Nap settings: " + e.getMessage());
      return false;
    }
  }
}
