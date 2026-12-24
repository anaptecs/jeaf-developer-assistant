package com.anaptecs.jeaf.developer.assistant.pullrequests;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.ui.PlatformUI;

/**
 * Finds users who can be mentioned in comments.
 */
final class PeopleSearch {
  /**
   * Is called in the UI thread, once for the people of the pull request and once more for all users.
   */
  interface Listener {
    /**
     * @param message Shown below the people, may be empty.
     */
    void show( List<Person> people, String message );
  }

  /**
   * Avoids a request for every typed letter.
   */
  private static final int DELAY_MILLIS = 250;

  private final PullRequestSession session;

  /**
   * Last search or <code>null</code>.
   */
  private Job job;

  PeopleSearch( PullRequestSession session ) {
    this.session = session;
  }

  /**
   * Shows the people of the pull request and adds other users as soon as the server has answered.
   */
  void find( String query, Listener listener ) {
    cancel();
    PullRequestDetails details = session.details().value();
    Map<String, Person> people = new LinkedHashMap<>();
    if (details != null) {
      details.people().stream().filter(person -> person.matches(query))
          .forEach(person -> people.put(person.login(), person));
    }
    listener.show(List.copyOf(people.values()), query.isEmpty() ? "" : "Searching...");
    if (query.isEmpty()) {
      return;
    }
    job = Job.create("Searching people", monitor -> {
      Loaded<List<Person>> found = Loaded.of(( ) -> session.findPeople(query));
      PlatformUI.getWorkbench().getDisplay().asyncExec(( ) -> {
        if (monitor.isCanceled()) {
          return;
        }
        if (found.error() == null) {
          found.value().forEach(person -> people.put(person.login(), person));
        }
        listener.show(List.copyOf(people.values()), found.error() == null ? "" : "Unable to search: " + found.error());
      });
      return Status.OK_STATUS;
    });
    job.setSystem(true);
    job.schedule(DELAY_MILLIS);
  }

  /**
   * The listener is not called any more.
   */
  void cancel( ) {
    if (job != null) {
      job.cancel();
      job = null;
    }
  }
}
