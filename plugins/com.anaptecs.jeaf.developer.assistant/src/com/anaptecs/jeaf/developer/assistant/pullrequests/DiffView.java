package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Layout;

import com.anaptecs.jeaf.developer.assistant.pullrequests.UnifiedDiff.Row;
import com.anaptecs.jeaf.developer.assistant.pullrequests.UnifiedDiff.Type;

/**
 * Old and new version of a file in one column. Other controls can be placed below each row of the file. Rows that are far
 * away from changes are hidden until they are needed.
 */
final class DiffView extends StyledText implements ScrollArea {
  interface Listener {
    /**
     * The user wants to comment on rows.
     */
    void rowsSelected( Range rows );

    /**
     * The user wants to open a line in an editor.
     *
     * @param line Line of the new version.
     */
    void lineOpened( int line );

    /**
     * Styles of the code may have to be replaced.
     */
    void backgroundChanged( );
  }

  /**
   * @param end Last index.
   */
  record Range(int start, int end) {
    private boolean contains( int index ) {
      return index >= start && index <= end;
    }
  }

  /**
   * Line of the text.
   *
   * @param start Index of the first row.
   * @param end Index behind the last row, only hidden lines have several rows.
   */
  private record Line(int start, int end, boolean hidden) {
  }

  /**
   * Position for controls above the first row.
   */
  static final int TOP = -1;

  /**
   * Shorter gaps between changes are not hidden.
   */
  private static final int MIN_HIDDEN_ROWS = 4;

  private static final Color ADDED = new Color(46, 160, 67);

  private static final Color REMOVED = new Color(248, 81, 73);

  private static final Color SELECTED = new Color(210, 153, 34);

  private static final Color BLUE = new Color(31, 111, 235);

  private static final Color HIDDEN = new Color(56, 139, 253);

  private static final double MAX_BLOCK_WIDTH = 66;

  private final List<Row> rows;

  private final boolean everyRowSupported;

  private final Listener listener;

  private final List<Line> lines = new ArrayList<>();

  private final Gutter gutter;

  /**
   * Controls by the row above them.
   */
  private final Map<Integer, Composite> blocks = new HashMap<>();

  /**
   * Styles of each row with offsets in the row, empty if the code is not colored.
   */
  private List<List<StyleRange>> codeStyles = List.of();

  private boolean commentsSupported;

  /**
   * Rows with an unfinished comment.
   */
  private List<Range> selectedRows = List.of();

  /**
   * Difference that was shown last or <code>null</code>.
   */
  private Range currentDifference;

  /**
   * Line below the mouse or -1.
   */
  private int hoveredLine = -1;

  /**
   * Position of the text when the blocks were placed.
   */
  private int placedTop;

  private boolean disposing;

  /**
   * @param everyRowSupported <code>true</code> if the server accepts comments on all rows and not only close to changes.
   */
  DiffView( Composite parent, UnifiedDiff diff, boolean everyRowSupported, Listener listener ) {
    super(parent, SWT.V_SCROLL | SWT.WRAP | SWT.READ_ONLY);
    rows = diff.rows();
    this.everyRowSupported = everyRowSupported;
    this.listener = listener;
    ControlColors.follow(this);
    addListener(SWT.Dispose, event -> disposing = true);
    setCaret(null);
    setTabs(4);
    gutter = new Gutter();
    createLines();
    EclipseFonts.follow(this, JFaceResources.TEXT_FONT, font -> {
      setFont(font);
      gutter.updateWidth();
      requestLayout();
    });
    // After all blocks have their new font
    EclipseFonts.follow(this, JFaceResources.DIALOG_FONT, font -> getDisplay().asyncExec(( ) -> {
      if (!isDisposed()) {
        layout(true, true);
      }
    }));
    setLayout(new BlockLayout());
    addVerifyKeyListener(event -> event.doit = !scroll(event.keyCode, event.stateMask));
    getVerticalBar().addListener(SWT.Selection, event -> placeBlocks());
    // The text is also scrolled while it is selected with the mouse
    addCaretListener(event -> placeBlocks());
    addListener(SWT.Paint, event -> {
      if (placedTop != getTopPixel()) {
        getDisplay().asyncExec(this::placeBlocks);
      }
    });
    addListener(SWT.MouseMove, event -> setHoveredLine(getLineAt(event.y)));
    addListener(SWT.MouseExit, event -> setHoveredLine(-1));
    // Windows doesn't focus controls that contain other ones
    addListener(SWT.MouseDown, event -> setFocus());
    addListener(SWT.MouseUp, event -> {
      if (event.button == 1 && getSelectionCount() == 0) {
        expandHidden(getLineAt(event.y));
      }
    });
  }

  private void createLines( ) {
    int start = 0;
    while (start < rows.size()) {
      boolean near = rows.get(start).nearChange();
      int end = start;
      while (end < rows.size() && rows.get(end).nearChange() == near) {
        end++;
      }
      if (!near && end - start >= MIN_HIDDEN_ROWS) {
        lines.add(new Line(start, end, true));
      }
      else {
        lines.addAll(createLines(start, end));
      }
      start = end;
    }
    // There is always an empty line at the end, so that there is space for the last block
    setText(lines.stream().map(line -> getText(line) + "\n").collect(Collectors.joining()));
    updateStyles();
    updateBackgrounds();
  }

  private static List<Line> createLines( int start, int end ) {
    return IntStream.range(start, end).mapToObj(row -> new Line(row, row + 1, false)).toList();
  }

  private String getText( Line line ) {
    Row row = rows.get(line.start());
    return line.hidden() ? "⋯ " + (line.end() - line.start()) + " unchanged lines"
        // Would be a line break
        : row.text().replace('\r', '\u240d') + (row.newlineMissing() ? " (no line break at the end)" : "");
  }

  private void updateStyles( ) {
    setStyleRanges(getStyles(0, lines.size()));
  }

  private StyleRange[] getStyles( int firstLine, int endLine ) {
    return IntStream.range(firstLine, endLine).boxed().flatMap(this::getStyles).toArray(StyleRange[]::new);
  }

  private Stream<StyleRange> getStyles( int index ) {
    Line line = lines.get(index);
    int offset = getOffsetAtLine(index);
    if (line.hidden()) {
      return Stream.of(createMutedStyle(offset, getText(line).length(), SWT.NORMAL));
    }
    Row row = rows.get(line.start());
    Stream<StyleRange> styles = codeStyles.isEmpty() ? Stream.of() : codeStyles.get(line.start()).stream().map(style -> {
      StyleRange moved = (StyleRange) style.clone();
      moved.start += offset;
      return moved;
    });
    int length = row.text().length();
    return row.newlineMissing()
        ? Stream.concat(styles, Stream.of(createMutedStyle(offset + length, getText(line).length() - length, SWT.ITALIC)))
        : styles;
  }

  private static StyleRange createMutedStyle( int start, int length, int fontStyle ) {
    return new StyleRange(start, length, Controls.getMutedColor(), null, fontStyle);
  }

  /**
   * @param styles Styles of each row with offsets in the row.
   */
  void setCodeStyles( List<List<StyleRange>> styles ) {
    codeStyles = styles;
    updateStyles();
  }

  /**
   * @return <code>null</code> for the background of the control.
   */
  private Color getColor( Line line ) {
    Color background = getBackground();
    if (line.hidden()) {
      return ControlColors.mix(HIDDEN, background, 0.12);
    }
    if (Stream.concat(selectedRows.stream(), Stream.ofNullable(gutter.draggedRows)).anyMatch(range -> range.contains(line.start()))) {
      return ControlColors.mix(SELECTED, background, 0.3);
    }
    return switch (rows.get(line.start()).type()) {
      case ADDED -> ControlColors.mix(ADDED, background, 0.18);
      case REMOVED -> ControlColors.mix(REMOVED, background, 0.18);
      case UNCHANGED -> null;
    };
  }

  private void updateBackgrounds( ) {
    for (int i = 0; i < lines.size(); i++) {
      Color color = getColor(lines.get(i));
      Color old = getLineBackground(i);
      if (color == null ? old != null : !color.equals(old)) {
        setLineBackground(i, 1, color);
      }
    }
    gutter.redraw();
  }

  @Override
  public void setBackground( Color color ) {
    Color old = getBackground();
    super.setBackground(color);
    // Not while the control is created
    if (gutter != null && !old.equals(getBackground())) {
      updateBackgrounds();
      listener.backgroundChanged();
    }
  }

  /**
   * @param supported <code>true</code> if the user can comment on rows.
   */
  void setCommentsSupported( boolean supported ) {
    commentsSupported = supported;
    gutter.redraw();
  }

  void setSelectedRows( List<Range> selected ) {
    selectedRows = selected;
    updateBackgrounds();
  }

  private boolean isCommentSupported( Line line ) {
    return commentsSupported && !line.hidden() && (everyRowSupported || rows.get(line.start()).nearChange());
  }

  /* Hidden rows */

  /**
   * @return Index of the line that contains the row.
   */
  private int getLineOf( int row ) {
    int low = 0;
    int high = lines.size() - 1;
    while (low < high) {
      int middle = (low + high + 1) / 2;
      if (lines.get(middle).start() <= row) {
        low = middle;
      }
      else {
        high = middle - 1;
      }
    }
    return low;
  }

  /**
   * @param index Index of a line or -1.
   */
  private void expandHidden( int index ) {
    if (index < 0 || !lines.get(index).hidden()) {
      return;
    }
    Line hidden = lines.get(index);
    List<Line> expanded = createLines(hidden.start(), hidden.end());
    int offset = getOffsetAtLine(index);
    String text = expanded.stream().map(this::getText).collect(Collectors.joining("\n"));
    replaceTextRange(offset, getText(hidden).length(), text);
    lines.remove(index);
    lines.addAll(index, expanded);
    replaceStyleRanges(offset, text.length(), getStyles(index, index + expanded.size()));
    hoveredLine = -1;
    updateBackgrounds();
    layout();
  }

  /* Blocks */

  /**
   * @param row Index of the row above the block or {@link #TOP}.
   * @return Contains the controls below the row. The view has to be updated with a layout after they were changed.
   */
  Composite getBlock( int row ) {
    if (row != TOP) {
      expandHidden(getLineOf(row));
    }
    return blocks.computeIfAbsent(row, key -> Controls.composite(this, new ColumnLayout(0, 0.62)));
  }

  void removeEmptyBlocks( ) {
    Iterator<Map.Entry<Integer, Composite>> entries = blocks.entrySet().iterator();
    while (entries.hasNext()) {
      Map.Entry<Integer, Composite> entry = entries.next();
      if (entry.getValue().getChildren().length == 0) {
        setLineVerticalIndent(getLineBelow(entry.getKey()), 0);
        entry.getValue().dispose();
        entries.remove();
      }
    }
  }

  /**
   * @return Index of the line below a block, which reserves the space for it.
   */
  private int getLineBelow( int row ) {
    return row == TOP ? 0 : getLineOf(row) + 1;
  }

  private final class BlockLayout extends Layout {
    @Override
    protected Point computeSize( Composite composite, int widthHint, int heightHint, boolean flushCache ) {
      return new Point(widthHint == SWT.DEFAULT ? 0 : widthHint, heightHint == SWT.DEFAULT ? 0 : heightHint);
    }

    @Override
    protected boolean flushCache( Control control ) {
      return true;
    }

    @Override
    protected void layout( Composite composite, boolean flushCache ) {
      Rectangle area = getClientArea();
      double em = EclipseFonts.getSize();
      int width = Math.min(area.width - gutter.width - (int) em, (int) (MAX_BLOCK_WIDTH * em));
      // Not visible yet
      if (width <= 0) {
        return;
      }
      blocks.forEach(( row, block ) -> {
        int height = block.computeSize(width, SWT.DEFAULT, flushCache).y;
        block.setSize(width, height);
        setLineVerticalIndent(getLineBelow(row), height);
      });
      gutter.setBounds(0, 0, gutter.width, area.height);
      placeBlocks();
    }
  }

  private void placeBlocks( ) {
    if (isDisposed()) {
      return;
    }
    placedTop = getTopPixel();
    int height = getClientArea().height;
    int first = getLineIndex(0);
    int last = getLineIndex(height);
    blocks.forEach(( row, block ) -> {
      int line = getLineBelow(row);
      // The exact position of other lines is expensive
      int y = line < first ? -block.getSize().y : line > last ? height : getLinePixel(line);
      block.setLocation(gutter.width, y);
    });
    // The text moves all controls inside of it
    gutter.setLocation(0, 0);
    gutter.redraw();
  }

  @Override
  public void setTopPixel( int pixel ) {
    super.setTopPixel(pixel);
    placeBlocks();
  }

  @Override
  public void showControl( Control control ) {
    int height = getClientArea().height;
    int top = getTop(control);
    int bottom = top + control.getSize().y;
    if (top < 0 || control.getSize().y > height) {
      scrollBy(top);
    }
    else if (bottom > height) {
      scrollBy(bottom - height);
    }
  }

  /**
   * The layout is deferred while controls are changed, so that positions are not known before.
   */
  void runAfterLayout( Runnable task ) {
    getDisplay().asyncExec(( ) -> {
      if (!isDisposed()) {
        task.run();
      }
    });
  }

  void showInCenter( Control control ) {
    scrollBy(getTop(control) - Math.max(0, (getClientArea().height - control.getSize().y) / 2));
  }

  /**
   * @param control Part of a block.
   */
  private int getTop( Control control ) {
    int y = 0;
    Control current = control;
    while (current.getParent() != this) {
      y += current.getLocation().y;
      current = current.getParent();
    }
    for (Map.Entry<Integer, Composite> entry : blocks.entrySet()) {
      if (entry.getValue() == current) {
        return getLinePixel(getLineBelow(entry.getKey())) + y;
      }
    }
    throw new IllegalArgumentException(control.toString());
  }

  private void scrollBy( int pixels ) {
    setTopPixel(Math.max(0, getTopPixel() + pixels));
  }

  @Override
  public boolean scroll( int keyCode, int stateMask ) {
    int page = getClientArea().height * 9 / 10;
    OptionalInt top = ScrollArea.getPosition(keyCode, stateMask, getTopPixel(), 3 * getLineHeight(), page, Integer.MAX_VALUE);
    if (keyCode == SWT.END && top.isPresent()) {
      setTopIndex(getLineCount() - 1);
      placeBlocks();
    }
    else {
      top.ifPresent(this::setTopPixel);
    }
    return top.isPresent();
  }

  @Override
  public boolean setFocus( ) {
    // Not one of the blocks. Linux looks for a new focus while the controls are disposed.
    return !disposing && forceFocus();
  }

  /* Differences */

  private int getTextTop( int line ) {
    return getLinePixel(line) + getLineVerticalIndent(line);
  }

  private List<Range> getDifferences( ) {
    List<Range> differences = new ArrayList<>();
    int start = 0;
    while (start < rows.size()) {
      int end = start;
      while (end < rows.size() && rows.get(end).type() != Type.UNCHANGED) {
        end++;
      }
      if (end > start) {
        differences.add(new Range(start, end - 1));
      }
      start = end + 1;
    }
    return differences;
  }

  /**
   * Shows the next or previous difference.
   *
   * @param step 1 for the next and -1 for the previous difference.
   * @param fromEdge <code>true</code> to start with the first or last difference instead of the current position.
   * @return <code>false</code> if there are no further differences.
   */
  boolean showDifference( int step, boolean fromEdge ) {
    List<Range> differences = getDifferences();
    int height = getClientArea().height;
    int next;
    if (fromEdge) {
      next = step > 0 ? 0 : differences.size() - 1;
    }
    else if (currentDifference != null && getBottom(currentDifference) > 0 && getTop(currentDifference) < height) {
      next = differences.indexOf(currentDifference) + step;
    }
    else {
      int above = (int) differences.stream().filter(difference -> getTop(difference) < 0).count();
      next = step > 0 ? above : above - 1;
    }
    if (next < 0 || next >= differences.size()) {
      return false;
    }
    currentDifference = differences.get(next);
    int top = getTop(currentDifference);
    // Large differences start at the top
    int space = Math.max(Math.min(3 * getLineHeight(), height / 3), (height - (getBottom(currentDifference) - top)) / 2);
    scrollBy(top - space);
    gutter.redraw();
    return true;
  }

  private int getTop( Range difference ) {
    return getTextTop(getLineOf(difference.start()));
  }

  private int getBottom( Range difference ) {
    return getLinePixel(getLineOf(difference.end()) + 1);
  }

  /**
   * @return Rows of the difference that was shown last, empty at the beginning.
   */
  List<Row> getCurrentDifference( ) {
    return currentDifference == null ? List.of() : rows.subList(currentDifference.start(), currentDifference.end() + 1);
  }

  /* Mouse */

  /**
   * @return Index of the line or -1 if there is a block or no line.
   */
  private int getLineAt( int y ) {
    int line = getLineIndex(y);
    return line < lines.size() && y >= getTextTop(line) && y < getLinePixel(line + 1) ? line : -1;
  }

  private void setHoveredLine( int line ) {
    if (line != hoveredLine) {
      hoveredLine = line;
      setCursor(line >= 0 && lines.get(line).hidden() ? getDisplay().getSystemCursor(SWT.CURSOR_HAND) : null);
      gutter.redraw();
    }
  }

  /**
   * Column with the line numbers and the button to comment. It is a control of its own, so that the mouse doesn't select text.
   */
  private final class Gutter extends Canvas {
    private int width;

    private int digitWidth;

    /**
     * Right border of the old line numbers.
     */
    private int oldRight;

    private int newRight;

    /**
     * Rows that are being selected or <code>null</code>.
     */
    private Range draggedRows;

    private int firstDraggedRow;

    private Gutter( ) {
      super(DiffView.this, SWT.DOUBLE_BUFFERED | SWT.NO_FOCUS);
      ControlColors.follow(this);
      addListener(SWT.Paint, event -> paint(event.gc));
      addListener(SWT.MouseDown, this::mouseDown);
      addListener(SWT.MouseMove, this::mouseMove);
      addListener(SWT.MouseUp, event -> mouseUp());
      addListener(SWT.MouseExit, event -> setHoveredLine(-1));
    }

    private void updateWidth( ) {
      GC gc = new GC(this);
      gc.setFont(DiffView.this.getFont());
      digitWidth = gc.textExtent("0").x;
      gc.dispose();
      int digits = rows.stream().mapToInt(row -> Math.max(row.oldLine(), row.newLine())).max().stream()
          .map(line -> String.valueOf(line).length()).map(length -> Math.max(3, length)).findFirst().orElse(3);
      oldRight = (digits + 1) * digitWidth;
      newRight = oldRight + (digits + 1) * digitWidth;
      setLineSpacing(digitWidth / 3);
      width = newRight + 2 * digitWidth + DiffView.this.getLineHeight();
      setMargins(width, 0, digitWidth, 0);
    }

    private boolean isLineNumber( int x, int line ) {
      return line >= 0 && x > oldRight && x <= newRight + digitWidth / 2 && !lines.get(line).hidden()
          && rows.get(lines.get(line).start()).newLine() > 0;
    }

    private void mouseDown( Event event ) {
      DiffView.this.setFocus();
      int line = getLineAt(event.y);
      if (event.button != 1 || line < 0) {
        return;
      }
      if (lines.get(line).hidden()) {
        expandHidden(line);
      }
      else if (isLineNumber(event.x, line)) {
        listener.lineOpened(rows.get(lines.get(line).start()).newLine());
      }
      else if (event.x > newRight && isCommentSupported(lines.get(line))) {
        firstDraggedRow = lines.get(line).start();
        draggedRows = new Range(firstDraggedRow, firstDraggedRow);
        updateBackgrounds();
      }
    }

    private void mouseMove( Event event ) {
      int line = getLineAt(event.y);
      if (draggedRows != null) {
        if (line >= 0 && isCommentSupported(lines.get(line))) {
          int row = lines.get(line).start();
          draggedRows = new Range(Math.min(firstDraggedRow, row), Math.max(firstDraggedRow, row));
          updateBackgrounds();
        }
        return;
      }
      setHoveredLine(line);
      boolean number = isLineNumber(event.x, line);
      boolean comment = line >= 0 && event.x > newRight && isCommentSupported(lines.get(line));
      boolean hidden = line >= 0 && lines.get(line).hidden();
      setCursor(number || comment || hidden ? getDisplay().getSystemCursor(SWT.CURSOR_HAND) : null);
      String toolTip = number ? "Open the line in an editor" : comment ? "Comment on this line, drag to select several lines" : null;
      if (toolTip == null ? getToolTipText() != null : !toolTip.equals(getToolTipText())) {
        setToolTipText(toolTip);
      }
    }

    private void mouseUp( ) {
      if (draggedRows != null) {
        Range range = draggedRows;
        draggedRows = null;
        updateBackgrounds();
        listener.rowsSelected(range);
      }
    }

    private void paint( GC gc ) {
      gc.setFont(DiffView.this.getFont());
      int height = getSize().y;
      int last = Math.min(getLineIndex(height), lines.size() - 1);
      for (int i = getLineIndex(0); i <= last; i++) {
        int top = getTextTop(i);
        paint(gc, i, top, getLinePixel(i + 1) - top);
      }
    }

    private void paint( GC gc, int index, int top, int height ) {
      Line line = lines.get(index);
      Color color = getColor(line);
      if (color != null) {
        gc.setBackground(color);
        gc.fillRectangle(0, top, width, height);
      }
      if (line.hidden()) {
        return;
      }
      Row row = rows.get(line.start());
      gc.setForeground(Controls.getMutedColor());
      drawNumber(gc, row.oldLine(), oldRight, top);
      drawNumber(gc, row.newLine(), newRight, top);
      int size = DiffView.this.getLineHeight();
      int left = newRight + digitWidth;
      if (index == hoveredLine && isCommentSupported(line)) {
        gc.setAntialias(SWT.ON);
        gc.setBackground(BLUE);
        gc.fillRoundRectangle(left, top, size, size, digitWidth, digitWidth);
        gc.setForeground(getDisplay().getSystemColor(SWT.COLOR_WHITE));
        drawSign(gc, "+", left, size, top);
      }
      else if (row.type() != Type.UNCHANGED) {
        drawSign(gc, row.type() == Type.ADDED ? "+" : "−", left, size, top);
      }
      if (currentDifference != null && currentDifference.contains(line.start())) {
        gc.setBackground(BLUE);
        gc.fillRectangle(0, top, Math.max(2, digitWidth / 3), height);
      }
    }

    private void drawNumber( GC gc, int number, int right, int top ) {
      if (number > 0) {
        String text = String.valueOf(number);
        gc.drawText(text, right - gc.textExtent(text).x, top, SWT.DRAW_TRANSPARENT);
      }
    }

    private static void drawSign( GC gc, String sign, int left, int size, int top ) {
      gc.drawText(sign, left + (size - gc.textExtent(sign).x) / 2, top, SWT.DRAW_TRANSPARENT);
    }
  }
}
