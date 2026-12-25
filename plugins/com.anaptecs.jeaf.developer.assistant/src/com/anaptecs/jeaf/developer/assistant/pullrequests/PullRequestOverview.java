package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.function.Consumer;

import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.util.IPropertyChangeListener;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Layout;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.PlatformUI;
import org.osgi.framework.FrameworkUtil;

/**
 * Details of a pull request. The columns with the discussion and the status are scrolled separately. If there is not enough
 * space, there is only one column that starts with the status. Lengths are multiples of the font size.
 */
final class PullRequestOverview extends Composite {
  /**
   * Setting with the width of the column with the status, missing until it is changed by the user.
   */
  static final String STATUS_WIDTH = "statusWidth";

  /**
   * Required for two columns.
   */
  private static final int TWO_COLUMNS = 54;

  private static final int MIN_WIDTH = 9;

  private static final double DEFAULT_STATUS_WIDTH = 21.5;

  private static final double MARGIN = 1.54;

  private static final Color GRAY = new Color(128, 128, 128);

  private static final int LINE_ALPHA = 89;

  private final PullRequestSession session;

  private final StackLayout stack = new StackLayout();

  /**
   * Shown while there are no details.
   */
  private final Text message;

  private final Composite columns;

  private final ScrolledColumn main;

  private final Canvas divider;

  private final ScrolledColumn side;

  private final DiscussionView discussion;

  private final StatusView status;

  private Loaded<PullRequestDetails> shownDetails;

  /**
   * @param threadOpener Receives the ID of the conversation that should be shown on tab Changes.
   */
  PullRequestOverview( Composite parent, PullRequestSession session, Consumer<String> threadOpener ) {
    super(parent, SWT.NONE);
    this.session = session;
    setLayout(stack);
    message = new Text(this, SWT.MULTI | SWT.READ_ONLY | SWT.WRAP);
    EclipseFonts.follow(message, JFaceResources.DIALOG_FONT, message::setFont);
    columns = OverviewControls.composite(this, null);
    main = new ScrolledColumn(columns, MARGIN);
    divider = createDivider();
    side = new ScrolledColumn(columns, MARGIN);
    discussion = new DiscussionView(main.getBody(), session, threadOpener);
    status = new StatusView(side.getBody(), session);
    columns.setLayout(new ColumnsLayout());
    IPropertyChangeListener fontListener = event -> {
      if (JFaceResources.DIALOG_FONT.equals(event.getProperty()) || JFaceResources.TEXT_FONT.equals(event.getProperty())) {
        // After all controls have their new font
        getDisplay().asyncExec(this::updateLayout);
      }
    };
    JFaceResources.getFontRegistry().addListener(fontListener);
    addDisposeListener(event -> JFaceResources.getFontRegistry().removeListener(fontListener));
    session.addListener(this::updateDetails);
    updateDetails();
  }

  /**
   * @return Overview that contains the control.
   */
  static PullRequestOverview of( Control control ) {
    Composite parent = control.getParent();
    while (!(parent instanceof PullRequestOverview)) {
      parent = parent.getParent();
    }
    return (PullRequestOverview) parent;
  }

  /**
   * @return Control with the colors of the current theme.
   */
  Control getColorReference( ) {
    return message;
  }

  private void updateLayout( ) {
    if (!isDisposed()) {
      columns.layout(true, true);
      main.updateContent();
      side.updateContent();
    }
  }

  private void updateDetails( ) {
    Loaded<PullRequestDetails> details = session.details();
    if (details == shownDetails) {
      return;
    }
    shownDetails = details;
    if (details.isLoading()) {
      showMessage("Loading details...");
    }
    else if (details.error() != null) {
      showMessage("Unable to load the details: " + details.error());
    }
    else {
      setRedraw(false);
      try {
        discussion.update(details.value());
        status.update(details.value());
        setTopControl(columns);
        updateLayout();
      }
      finally {
        setRedraw(true);
      }
    }
  }

  private void showMessage( String text ) {
    message.setText(text);
    setTopControl(message);
  }

  private void setTopControl( Control control ) {
    // Otherwise the tabs would get the focus as soon as the other control is hidden
    control.setVisible(true);
    stack.topControl = control;
    layout();
  }

  /**
   * @return Settings that are kept after a restart.
   */
  static IDialogSettings getSettings( ) {
    return PlatformUI.getDialogSettingsProvider(FrameworkUtil.getBundle(PullRequestOverview.class)).getDialogSettings();
  }

  /**
   * @return 0 for the default.
   */
  private static int getStatusWidth( ) {
    return getSettings().get(STATUS_WIDTH) != null ? getSettings().getInt(STATUS_WIDTH) : 0;
  }

  private Canvas createDivider( ) {
    Canvas canvas = new Canvas(columns, SWT.NO_FOCUS | SWT.DOUBLE_BUFFERED);
    OverviewColors.follow(canvas);
    canvas.setCursor(getDisplay().getSystemCursor(SWT.CURSOR_SIZEWE));
    canvas.setToolTipText("Drag to change the width, double-click for the default");
    canvas.addPaintListener(event -> paintDivider(event.gc));
    boolean[] dragged = new boolean[1];
    canvas.addListener(SWT.MouseDown, event -> dragged[0] = event.button == 1);
    canvas.addListener(SWT.MouseUp, event -> dragged[0] = false);
    canvas.addListener(SWT.MouseMove, event -> {
      if (dragged[0]) {
        moveDivider(event);
      }
    });
    canvas.addListener(SWT.MouseDoubleClick, event -> {
      dragged[0] = false;
      getSettings().put(STATUS_WIDTH, 0);
      columns.layout();
    });
    return canvas;
  }

  private void moveDivider( Event event ) {
    int width = columns.getClientArea().width;
    int min = (int) (MIN_WIDTH * EclipseFonts.getSize());
    int x = divider.getLocation().x + event.x;
    getSettings().put(STATUS_WIDTH, Math.max(min, Math.min(width - x, width - min)));
    columns.layout();
    // Otherwise the texts follow late
    columns.update();
  }

  private void paintDivider( GC gc ) {
    gc.setAlpha(LINE_ALPHA);
    gc.setForeground(GRAY);
    int x = divider.getSize().x / 2;
    gc.drawLine(x, 0, x, divider.getSize().y);
  }

  private final class ColumnsLayout extends Layout {
    @Override
    protected Point computeSize( Composite composite, int widthHint, int heightHint, boolean flushCache ) {
      return new Point(widthHint == SWT.DEFAULT ? 0 : widthHint, heightHint == SWT.DEFAULT ? 0 : heightHint);
    }

    @Override
    protected void layout( Composite composite, boolean flushCache ) {
      Rectangle area = composite.getClientArea();
      if (area.width == 0) {
        return;
      }
      double em = EclipseFonts.getSize();
      boolean twoColumns = area.width >= TWO_COLUMNS * em;
      setTwoColumns(twoColumns);
      if (!twoColumns) {
        main.setBounds(area);
        return;
      }
      int dividerWidth = Math.max(5, (int) (0.5 * em));
      int right = dividerWidth - dividerWidth / 2;
      // At least as wide as the lines of the reviewers and the merge status
      int required = right + status.getMinWidth() + (int) Math.ceil(2 * MARGIN * em) + side.getVerticalBar().getSize().x;
      int saved = getStatusWidth();
      int width = Math.max(required, saved > 0 ? saved : (int) (DEFAULT_STATUS_WIDTH * em));
      int x = area.width - width;
      main.setBounds(0, 0, Math.max(0, x - dividerWidth / 2), area.height);
      divider.setBounds(x - dividerWidth / 2, 0, dividerWidth, area.height);
      side.setBounds(x + right, 0, width - right, area.height);
    }

    private void setTwoColumns( boolean twoColumns ) {
      Composite parent = twoColumns ? side.getBody() : main.getBody();
      if (status.getParent() != parent) {
        status.setParent(parent);
        status.moveAbove(null);
        discussion.setLayoutData(new ColumnLayout.Item(twoColumns ? 0 : 1.85, 0));
        divider.setVisible(twoColumns);
        side.setVisible(twoColumns);
        main.updateContent();
        side.updateContent();
      }
    }
  }

  @Override
  public boolean setFocus( ) {
    if (stack.topControl == message) {
      return message.setFocus();
    }
    CommentView edited = discussion.getEditedComment();
    return edited != null ? edited.setFocus() : main.setFocus();
  }
}
