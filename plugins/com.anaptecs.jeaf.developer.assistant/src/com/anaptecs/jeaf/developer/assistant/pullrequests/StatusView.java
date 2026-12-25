package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.forms.events.IExpansionListener;
import org.eclipse.ui.forms.widgets.ExpandableComposite;

import com.anaptecs.jeaf.developer.assistant.pullrequests.ColumnLayout.Item;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Check;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.CheckState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.MergeState;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Mergeability;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.ReviewStatus;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestDetails.Reviewer;
import com.anaptecs.jeaf.developer.assistant.pullrequests.PullRequestSummary.Builds;

/**
 * Builds, merge status and reviewers.
 */
final class StatusView extends Composite {
  private static final Item ROWS = new Item(0.46, 0);

  private final PullRequestSession session;

  private final Composite builds;

  private final Composite merge;

  private final Composite reviewers;

  /**
   * Details that are currently shown or <code>null</code>.
   */
  private PullRequestDetails shown;

  StatusView( Composite parent, PullRequestSession session ) {
    super(parent, SWT.NONE);
    OverviewColors.follow(this);
    this.session = session;
    setLayout(new ColumnLayout(0, 0));
    addListener(SWT.MouseDown, event -> ScrolledColumn.of(this).setFocus());
    builds = OverviewControls.composite(this, new ColumnLayout(0, 0));
    merge = OverviewControls.composite(this, new ColumnLayout(0, 0));
    merge.setLayoutData(new Item(1.85, 0));
    reviewers = OverviewControls.composite(this, new ColumnLayout(0, 0));
    reviewers.setLayoutData(new Item(1.85, 0));
  }

  /**
   * @return Width without wrapped lines. Names of builds and reasons may be wrapped.
   */
  int getMinWidth( ) {
    int width = reviewers.computeSize(SWT.DEFAULT, SWT.DEFAULT, false).x;
    // Title, line, status and reasons
    if (merge.getChildren().length > 2) {
      width = Math.max(width, merge.getChildren()[2].computeSize(SWT.DEFAULT, SWT.DEFAULT, false).x);
    }
    return width;
  }

  /**
   * Parts without changes are kept, so that for example expanded builds stay visible.
   */
  void update( PullRequestDetails details ) {
    if (shown == null || !shown.checks().equals(details.checks()) || !shown.unloadedBuilds().equals(details.unloadedBuilds())) {
      OverviewControls.clear(builds);
      OverviewControls.title(builds, "Builds", -1);
      addBuilds(details);
    }
    if (shown == null || !shown.mergeability().equals(details.mergeability())) {
      OverviewControls.clear(merge);
      OverviewControls.title(merge, "Merge", -1);
      addMergeability(details.mergeability());
    }
    if (shown == null || !shown.reviewers().equals(details.reviewers())) {
      OverviewControls.clear(reviewers);
      OverviewControls.title(reviewers, "Reviewers", details.reviewers().size());
      addReviewers(details.reviewers());
    }
    shown = details;
  }

  /**
   * Shows the newest build, the other ones are collapsed.
   */
  private void addBuilds( PullRequestDetails details ) {
    SortedChecks checks = SortedChecks.create(details.checks());
    List<Check> latest = checks.latest();
    Map<String, Builds> unloaded = details.unloadedBuilds();
    if (latest.isEmpty() && unloaded.isEmpty()) {
      OverviewControls.muted(builds, "No builds", SWT.NONE).setLayoutData(ROWS);
      return;
    }
    if (!latest.isEmpty()) {
      addChecks(builds, latest.subList(0, 1)).setLayoutData(ROWS);
      if (latest.size() > 1) {
        addCollapsed((latest.size() - 1) + " more", content -> addChecks(content, latest.subList(1, latest.size())));
      }
    }
    if (!unloaded.isEmpty()) {
      addUnloadedBuilds(checks.earlier(), unloaded);
    }
    else if (!checks.earlier().isEmpty()) {
      addCollapsed(earlierBuildsTitle(checks.earlier().size()), content -> addChecks(content, checks.earlier()));
    }
  }

  private static String earlierBuildsTitle( int count ) {
    return count + (count == 1 ? " earlier build" : " earlier builds");
  }

  private void addUnloadedBuilds( List<Check> earlier, Map<String, Builds> unloaded ) {
    int count = earlier.size() + unloaded.values().stream().mapToInt(Builds::count).sum();
    ExpandableComposite section =
        addCollapsed(earlierBuildsTitle(count), content -> OverviewControls.muted(content, "Loading...", SWT.NONE));
    Composite content = (Composite) section.getClient();
    boolean[] requested = new boolean[1];
    section.addExpansionListener(IExpansionListener.expansionStateChangedAdapter(event -> {
      if (event.getState() && !requested[0]) {
        requested[0] = true;
        session.loadBuilds(unloaded.keySet(), loaded -> {
          if (section.isDisposed()) {
            return;
          }
          OverviewControls.clear(content);
          if (loaded.error() != null) {
            // They are requested again when the section is expanded the next time
            requested[0] = false;
            OverviewControls.label(content, "Unable to load the builds: " + loaded.error(), SWT.WRAP);
          }
          else {
            List<Check> all = new ArrayList<>(earlier);
            all.addAll(loaded.value());
            all.sort(Check.NEWEST_FIRST);
            section.setText(earlierBuildsTitle(all.size()));
            addChecks(content, all);
          }
          content.getChildren()[0].requestLayout();
        });
      }
    }));
  }

  private ExpandableComposite addCollapsed( String title, Consumer<Composite> contentCreator ) {
    ExpandableComposite section = new ExpandableComposite(builds, SWT.NONE, ExpandableComposite.TWISTIE);
    section.setText(title);
    section.setLayoutData(new Item(0.31, 0));
    // Triangle
    OverviewColors.follow(section);
    for (Control label : section.getChildren()) {
      OverviewColors.follow(label, OverviewControls::getMutedColor);
    }
    EclipseFonts.follow(section, JFaceResources.DIALOG_FONT, section::setFont);
    Composite content = OverviewControls.composite(section, new ColumnLayout(0, 0.31));
    contentCreator.accept(content);
    section.setClient(content);
    // Otherwise its links would get the focus
    content.setVisible(false);
    section.addExpansionListener(IExpansionListener.expansionStateChangedAdapter(event -> section.requestLayout()));
    return section;
  }

  private static Composite addChecks( Composite parent, List<Check> checks ) {
    Composite table = OverviewControls.table(parent, 3);
    for (Check check : checks) {
      OverviewControls.symbol(table, check.state() == CheckState.SUCCESSFUL, check.state() == CheckState.FAILED);
      OverviewControls.webLink(table, check.name(), check.url(), SWT.WRAP);
      OverviewControls.label(table, check.state().label, SWT.NONE);
    }
    return table;
  }

  private void addMergeability( Mergeability mergeability ) {
    MergeState state = mergeability.state();
    Composite status = OverviewControls.table(merge, 2);
    status.setLayoutData(ROWS);
    OverviewControls.symbol(status, state == MergeState.MERGEABLE || state == MergeState.MERGED,
        state != MergeState.UNKNOWN && state != MergeState.CHECKING);
    OverviewControls.label(status, state.label, SWT.NONE);
    if (!mergeability.reasons().isEmpty()) {
      Composite reasons = OverviewControls.table(merge, 2);
      reasons.setLayoutData(new Item(0.31, 1.23));
      for (String reason : mergeability.reasons()) {
        OverviewControls.label(reasons, "•", SWT.NONE);
        OverviewControls.label(reasons, reason, SWT.WRAP);
      }
    }
  }

  private void addReviewers( List<Reviewer> unsorted ) {
    Composite table = OverviewControls.table(reviewers, 3);
    table.setLayoutData(ROWS);
    unsorted.stream().sorted(Comparator.comparing(Reviewer::status).thenComparing(Reviewer::name, Collator.getInstance()))
        .forEach(reviewer -> {
          ReviewStatus status = reviewer.status();
          OverviewControls.symbol(table, status == ReviewStatus.APPROVED, status == ReviewStatus.CHANGES_REQUESTED);
          OverviewControls.label(table, reviewer.name(), SWT.NONE);
          OverviewControls.label(table, status.label, SWT.NONE);
        });
  }
}
