package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import org.eclipse.jface.resource.FontDescriptor;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.resource.LocalResourceManager;
import org.eclipse.jface.viewers.OwnerDrawLabelProvider;
import org.eclipse.jface.viewers.ViewerCell;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;

import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Builds;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Label;

/**
 * Draws a pull request with two lines: title with labels, below repository, number, author and age. The status is on
 * the right.
 */
final class PullRequestLabelProvider extends OwnerDrawLabelProvider {
  private static final int MARGIN = 8;

  private static final int GAP = 12;

  private static final int LINE_GAP = 3;

  private static final int LABEL_PADDING = 6;

  private static final int MIN_TITLE_CHARACTERS = 28;

  private static final RGB GOOD = new RGB(0x2d, 0xa4, 0x4e);

  private static final RGB BAD = new RGB(0xe5, 0x53, 0x4b);

  private static final RGB OPEN = new RGB(0xbf, 0x87, 0x00);

  private static final RGB PLACEHOLDER = new RGB(0x8c, 0x95, 0x9f);

  record Status(String text, RGB color) {
  }

  /**
   * Columns on the right in the order in which they are dropped if there is not enough space.
   */
  private static final List<Function<PullRequest, Status>> STATUS_COLUMNS = List.of(PullRequestLabelProvider::review,
      PullRequestLabelProvider::comments, PullRequestLabelProvider::builds);

  private final Table table;

  private final AuthorPictures pictures;

  private final LocalResourceManager resources;

  private FontData[] tableFont;

  private Font titleFont;

  private Font smallFont;

  private List<PullRequest> pullRequests = List.of();

  /**
   * Widths of the status columns or <code>null</code> if they have to be calculated again.
   */
  private List<Integer> statusWidths;

  PullRequestLabelProvider( Table table, AuthorPictures pictures ) {
    this.table = table;
    this.pictures = pictures;
    resources = new LocalResourceManager(JFaceResources.getResources(), table);
  }

  /**
   * Eclipse sets the font of the table after the view was created and whenever the setting is changed.
   */
  private void updateFonts( ) {
    FontData[] current = table.getFont().getFontData();
    if (!Arrays.equals(current, tableFont)) {
      tableFont = current;
      FontDescriptor font = FontDescriptor.createFrom(current);
      titleFont = resources.create(font.setStyle(SWT.BOLD));
      smallFont = resources.create(font.increaseHeight(-1));
      statusWidths = null;
    }
  }

  /**
   * @param newPullRequests All entries of the list, so that columns have the same width in all of them.
   */
  void setPullRequests( List<PullRequest> newPullRequests ) {
    pullRequests = newPullRequests;
    statusWidths = null;
  }

  /**
   * Text is not visible, but it is used by screen readers and to find entries by typing.
   */
  @Override
  public void update( ViewerCell cell ) {
    super.update(cell);
    cell.setText(((PullRequest) cell.getElement()).title());
  }

  @Override
  protected void measure( Event event, Object element ) {
    updateFonts();
    event.gc.setFont(titleFont);
    int height = event.gc.getFontMetrics().getHeight();
    event.gc.setFont(smallFont);
    height += event.gc.getFontMetrics().getHeight() + LINE_GAP;
    event.height = Math.max(height, AuthorPictures.SIZE) + 2 * MARGIN;
    event.width = table.getClientArea().width;
  }

  @Override
  protected void erase( Event event, Object element ) {
    if (isSelected(event)) {
      event.gc.setBackground(table.getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION));
      event.gc.fillRectangle(event.getBounds());
    }
    // Everything is drawn here
    event.detail &= ~(SWT.SELECTED | SWT.FOREGROUND | SWT.HOT);
  }

  private boolean isSelected( Event event ) {
    return table.isSelected(table.indexOf((TableItem) event.item));
  }

  @Override
  protected void paint( Event event, Object element ) {
    updateFonts();
    PullRequest pullRequest = (PullRequest) element;
    GC gc = event.gc;
    gc.setAntialias(SWT.ON);
    boolean selected = isSelected(event);
    Color background = selected ? table.getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION) : table.getBackground();
    Color foreground =
        selected ? table.getDisplay().getSystemColor(SWT.COLOR_LIST_SELECTION_TEXT) : table.getForeground();
    Color muted = selected ? foreground : mix(foreground, background, 0.65);
    Rectangle bounds = ((TableItem) event.item).getBounds(0);
    int right = table.getClientArea().width - MARGIN;

    gc.setForeground(mix(foreground, background, 0.15));
    gc.drawLine(MARGIN, bounds.y + bounds.height - 1, right, bounds.y + bounds.height - 1);
    paintPicture(gc, pullRequest, MARGIN, bounds.y + (bounds.height - AuthorPictures.SIZE) / 2);

    int left = MARGIN + AuthorPictures.SIZE + GAP;
    gc.setFont(table.getFont());
    int titleEnd = paintStatus(gc, pullRequest, left, right, bounds, selected ? foreground : null, muted);

    gc.setFont(titleFont);
    gc.setForeground(foreground);
    int titleY = bounds.y + MARGIN;
    String title = shorten(gc, pullRequest.title(), titleEnd - left);
    gc.drawText(title, left, titleY, SWT.DRAW_TRANSPARENT);
    int labelX = left + gc.textExtent(title).x + GAP / 2;
    int titleHeight = gc.getFontMetrics().getHeight();
    gc.setFont(smallFont);
    paintLabels(gc, pullRequest, labelX, titleEnd, titleY + titleHeight / 2, foreground, background);

    gc.setForeground(muted);
    gc.drawText(shorten(gc, description(pullRequest), titleEnd - left), left, titleY + titleHeight + LINE_GAP,
        SWT.DRAW_TRANSPARENT);
  }

  private void paintPicture( GC gc, PullRequest pullRequest, int x, int y ) {
    Image picture = pictures.get(pullRequest);
    if (picture != null) {
      gc.drawImage(picture, x, y);
      return;
    }
    gc.setBackground(new Color(PLACEHOLDER));
    gc.fillOval(x, y, AuthorPictures.SIZE, AuthorPictures.SIZE);
    if (!pullRequest.author().isEmpty()) {
      gc.setFont(titleFont);
      gc.setForeground(new Color(255, 255, 255));
      paintCentered(gc, pullRequest.author().substring(0, 1).toUpperCase(), x + AuthorPictures.SIZE / 2,
          y + AuthorPictures.SIZE / 2);
    }
  }

  private static void paintCentered( GC gc, String text, int centerX, int centerY ) {
    var size = gc.textExtent(text);
    gc.drawText(text, centerX - size.x / 2, centerY - size.y / 2, SWT.DRAW_TRANSPARENT);
  }

  /**
   * @param selectedColor Color of selected entries or <code>null</code>.
   * @return End of the space for the title.
   */
  private int paintStatus( GC gc, PullRequest pullRequest, int left, int right, Rectangle bounds, Color selectedColor,
      Color muted ) {
    List<Function<PullRequest, Status>> columns = new ArrayList<>(STATUS_COLUMNS);
    if (statusWidths == null) {
      statusWidths = columns.stream().map(column -> width(gc, column)).toList();
    }
    List<Integer> widths = new ArrayList<>(statusWidths);
    double minTitleWidth = MIN_TITLE_CHARACTERS * gc.getFontMetrics().getAverageCharacterWidth();
    while (!columns.isEmpty()
        && right - widths.stream().mapToInt(Integer::intValue).sum() - left < minTitleWidth) {
      columns.remove(0);
      widths.remove(0);
    }
    int titleEnd = right - widths.stream().mapToInt(Integer::intValue).sum();
    int x = titleEnd;
    for (int i = 0; i < columns.size(); i++) {
      Status status = columns.get(i).apply(pullRequest);
      if (status != null) {
        gc.setForeground(selectedColor != null ? selectedColor : status.color() == null ? muted
            : new Color(status.color()));
        gc.drawText(status.text(), x + GAP, bounds.y + (bounds.height - gc.textExtent(status.text()).y) / 2,
            SWT.DRAW_TRANSPARENT);
      }
      x += widths.get(i);
    }
    return titleEnd;
  }

  /**
   * @return Width including the gap, 0 if no pull request has this status.
   */
  private int width( GC gc, Function<PullRequest, Status> column ) {
    int width = 0;
    for (PullRequest pullRequest : pullRequests) {
      Status status = column.apply(pullRequest);
      if (status != null) {
        width = Math.max(width, gc.textExtent(status.text()).x + GAP);
      }
    }
    return width;
  }

  private static Status review( PullRequest pullRequest ) {
    PullRequestSummary summary = pullRequest.summary();
    return !summary.changesRequestedBy().isEmpty() ? new Status("Changes requested", BAD)
        : !summary.approvedBy().isEmpty() ? new Status("Approved", GOOD) : null;
  }

  private static Status comments( PullRequest pullRequest ) {
    int comments = pullRequest.summary().comments();
    return comments == 0 ? null : new Status(comments + (comments == 1 ? " comment" : " comments"), null);
  }

  static Status builds( PullRequest pullRequest ) {
    Builds builds = pullRequest.summary().builds();
    if (builds == null) {
      return null;
    }
    if (builds.count() == 0) {
      return new Status("No builds", null);
    }
    String text = builds.count() + (builds.count() == 1 ? " build" : " builds");
    return switch (builds.latest()) {
      case SUCCESSFUL -> new Status("✓ " + text, GOOD);
      case FAILED -> new Status("✗ " + text, BAD);
      default -> new Status("● " + text, OPEN);
    };
  }

  /**
   * Labels are left out if there is not enough space.
   */
  private static void paintLabels( GC gc, PullRequest pullRequest, int start, int end, int centerY, Color foreground,
      Color background ) {
    int x = start;
    int height = gc.getFontMetrics().getHeight() + 2;
    List<Label> labels = new ArrayList<>(pullRequest.summary().labels());
    if (pullRequest.draft()) {
      labels.add(0, new Label("Draft", ""));
    }
    for (Label label : labels) {
      int width = gc.textExtent(label.name()).x + 2 * LABEL_PADDING;
      if (x + width > end) {
        return;
      }
      if (label.color().isEmpty()) {
        gc.setForeground(mix(foreground, background, 0.65));
        gc.drawRoundRectangle(x, centerY - height / 2, width - 1, height - 1, height, height);
      }
      else {
        Color color = new Color(rgb(label.color()));
        gc.setBackground(color);
        gc.fillRoundRectangle(x, centerY - height / 2, width, height, height, height);
        gc.setForeground(isBright(color) ? new Color(0, 0, 0) : new Color(255, 255, 255));
      }
      paintCentered(gc, label.name(), x + width / 2, centerY);
      x += width + LABEL_PADDING;
    }
  }

  private static RGB rgb( String hexadecimal ) {
    int value = Integer.parseInt(hexadecimal, 16);
    return new RGB(value >> 16 & 0xFF, value >> 8 & 0xFF, value & 0xFF);
  }

  private static boolean isBright( Color color ) {
    return 0.299 * color.getRed() + 0.587 * color.getGreen() + 0.114 * color.getBlue() > 150;
  }

  /**
   * @param share Share of the first color.
   */
  private static Color mix( Color first, Color second, double share ) {
    return new Color((int) (first.getRed() * share + second.getRed() * (1 - share)),
        (int) (first.getGreen() * share + second.getGreen() * (1 - share)),
        (int) (first.getBlue() * share + second.getBlue() * (1 - share)));
  }

  private static String shorten( GC gc, String text, int width ) {
    if (gc.textExtent(text).x <= width) {
      return text;
    }
    int low = 0;
    int high = text.length();
    while (low < high) {
      int middle = (low + high + 1) / 2;
      if (gc.textExtent(text.substring(0, middle) + "…").x <= width) {
        low = middle;
      }
      else {
        high = middle - 1;
      }
    }
    return text.substring(0, low) + "…";
  }

  static String description( PullRequest pullRequest ) {
    return pullRequest.repository().fullName() + " #" + pullRequest.number()
        + (pullRequest.author().isEmpty() ? "" : " · " + pullRequest.author()) + " · "
        + Age.format(pullRequest.created(), Instant.now(), ZoneId.systemDefault());
  }

  @Override
  public String getToolTipText( Object element ) {
    PullRequest pullRequest = (PullRequest) element;
    PullRequestSummary summary = pullRequest.summary();
    Builds builds = summary.builds();
    List<String> lines = new ArrayList<>();
    lines.add(pullRequest.title());
    lines.add(pullRequest.sourceBranch() + " → " + pullRequest.targetBranch());
    lines.add("Updated " + Age.format(pullRequest.updated(), Instant.now(), ZoneId.systemDefault()));
    if (!summary.approvedBy().isEmpty()) {
      lines.add("Approved by " + String.join(", ", summary.approvedBy()));
    }
    if (!summary.changesRequestedBy().isEmpty()) {
      lines.add("Changes requested by " + String.join(", ", summary.changesRequestedBy()));
    }
    if (builds != null) {
      lines.add(builds.count() == 0 ? "No builds"
          : "Builds: " + builds.count() + ", latest " + builds.latest().label.toLowerCase());
    }
    return String.join("\n", lines);
  }
}
