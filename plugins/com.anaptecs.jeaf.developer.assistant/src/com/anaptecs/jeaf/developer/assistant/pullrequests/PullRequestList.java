package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.layout.TableColumnLayout;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnViewerToolTipSupport;
import org.eclipse.jface.viewers.ColumnWeightData;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Table;

/**
 * Tab with a list of pull requests.
 */
final class PullRequestList {
  private static final int EMPTY_MARGIN = 12;

  private final String title;

  private final Predicate<PullRequest> filter;

  private final CTabItem tab;

  private final TableViewer viewer;

  private final PullRequestLabelProvider labelProvider;

  /**
   * <code>false</code> until pull requests were loaded for the first time.
   */
  private boolean loaded;

  /**
   * @param filter Pull requests that belong to the list.
   * @param emptyMessage Shown if there are no pull requests.
   */
  PullRequestList( CTabFolder tabs, String title, Predicate<PullRequest> filter, String emptyMessage,
      AuthorPictures pictures ) {
    this.title = title;
    this.filter = filter;
    Composite parent = new Composite(tabs, SWT.NONE);
    TableColumnLayout layout = new TableColumnLayout();
    parent.setLayout(layout);
    viewer = new TableViewer(parent, SWT.FULL_SELECTION | SWT.V_SCROLL);
    viewer.setContentProvider(ArrayContentProvider.getInstance());
    Table table = viewer.getTable();
    labelProvider = new PullRequestLabelProvider(table, pictures);
    TableViewerColumn column = new TableViewerColumn(viewer, SWT.NONE);
    column.setLabelProvider(labelProvider);
    layout.setColumnData(column.getColumn(), new ColumnWeightData(1));
    ColumnViewerToolTipSupport.enableFor(viewer);
    table.addListener(SWT.Paint, event -> {
      if (loaded && table.getItemCount() == 0) {
        event.gc.drawText(emptyMessage, EMPTY_MARGIN, EMPTY_MARGIN, SWT.DRAW_TRANSPARENT);
      }
    });
    // Status is aligned on the right
    table.addListener(SWT.Resize, event -> table.redraw());

    tab = new CTabItem(tabs, SWT.NONE);
    tab.setText(title);
    tab.setControl(parent);
  }

  void addOpenListener( Consumer<PullRequest> listener ) {
    viewer.addDoubleClickListener(event -> listener.accept(selectedPullRequest()));
  }

  /**
   * @param menu Menu that is created again whenever it is opened.
   */
  void setMenu( MenuManager menu ) {
    viewer.getControl().setMenu(menu.createContextMenu(viewer.getControl()));
  }

  PullRequest selectedPullRequest( ) {
    return (PullRequest) viewer.getStructuredSelection().getFirstElement();
  }

  void show( List<PullRequest> allPullRequests ) {
    List<PullRequest> pullRequests = allPullRequests.stream().filter(filter).toList();
    loaded = true;
    labelProvider.setPullRequests(pullRequests);
    viewer.setInput(pullRequests);
    viewer.getTable().redraw();
    tab.setText(title + " (" + pullRequests.size() + ")");
  }

  void redraw( ) {
    viewer.getTable().redraw();
  }

  void setFocus( ) {
    viewer.getControl().setFocus();
  }
}
