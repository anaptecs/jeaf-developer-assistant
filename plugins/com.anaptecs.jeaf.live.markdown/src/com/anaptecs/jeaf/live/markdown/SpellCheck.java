package com.anaptecs.jeaf.live.markdown;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jdt.ui.text.java.IJavaCompletionProposal;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.dialogs.ErrorDialog;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.source.ISourceViewer;
import org.eclipse.jface.text.source.TextInvocationContext;
import org.eclipse.ui.editors.text.EditorsUI;
import org.eclipse.ui.texteditor.spelling.ISpellingProblemCollector;
import org.eclipse.ui.texteditor.spelling.SpellingContext;
import org.eclipse.ui.texteditor.spelling.SpellingProblem;
import org.osgi.framework.FrameworkUtil;
import org.osgi.service.prefs.BackingStoreException;

/**
 * Finds misspelled words with the spell checker of Eclipse. It is part of the Java tools and uses the settings in General →
 * Editors → Text Editors → Spelling.
 */
final class SpellCheck {
  private static final String JAVA_TOOLS = "org.eclipse.jdt.ui";

  /**
   * Setting of Eclipse with the file for words that are added.
   */
  static final String USER_DICTIONARY = "spelling_user_dictionary";

  private static final boolean SUPPORTED = Platform.getBundle(JAVA_TOOLS) != null;

  private static final int DELAY_MILLIS = 500;

  private static final int MAX_SUGGESTIONS = 8;

  /**
   * Relevance that Eclipse uses for the entry that adds a word to the dictionary.
   */
  private static final int ADD_WORD = Integer.MIN_VALUE;

  /**
   * Characters that can be part of a word, for example of <code>*Mark*down</code> or <code>file_name</code>.
   */
  private static final String CONNECTORS = "*_~`\\";

  static final class Misspelling {
    private final SpellingProblem problem;

    /**
     * Text to which the position of the problem refers.
     */
    private final String checkedText;

    /**
     * Current position in the Markdown.
     */
    private int start;

    private int end;

    private Misspelling( SpellingProblem problem, String checkedText ) {
      this.problem = problem;
      this.checkedText = checkedText;
      start = problem.getOffset();
      end = start + problem.getLength();
    }
  }

  private final MarkdownText text;

  private final Job job = Job.createSystem("Check spelling", this::run);

  private volatile ParsedMarkdown pending;

  private List<Misspelling> misspellings = List.of();

  SpellCheck( MarkdownText text ) {
    this.text = text;
    text.addDisposeListener(event -> job.cancel());
  }

  /**
   * Checks the text after a short delay.
   */
  void start( ParsedMarkdown markdown ) {
    if (SUPPORTED) {
      pending = markdown;
      job.cancel();
      job.schedule(DELAY_MILLIS);
    }
  }

  /**
   * Removes the results.
   */
  void clear( ) {
    job.cancel();
    misspellings = List.of();
  }

  private IStatus run( IProgressMonitor monitor ) {
    ParsedMarkdown markdown = pending;
    String plainText = markdown.getPlainText();
    List<Misspelling> found = new ArrayList<>();
    EditorsUI.getSpellingService().check(new Document(plainText), new SpellingContext(), new ISpellingProblemCollector() {
      @Override
      public void accept( SpellingProblem problem ) {
        Misspelling word = new Misspelling(problem, plainText);
        if (!isConnected(markdown.getSource(), word.start - 1, -1) && !isConnected(markdown.getSource(), word.end, 1)) {
          found.add(word);
        }
      }

      @Override
      public void beginCollecting( ) {
        // Nothing to prepare
      }

      @Override
      public void endCollecting( ) {
        // Is done below
      }
    }, monitor);
    if (monitor.isCanceled()) {
      return Status.CANCEL_STATUS;
    }
    text.spellingChecked(markdown, found);
    return Status.OK_STATUS;
  }

  /**
   * @return <code>true</code> if a word continues at this position.
   */
  private static boolean isConnected( String source, int offset, int step ) {
    int position = offset;
    while (position >= 0 && position < source.length() && CONNECTORS.indexOf(source.charAt(position)) >= 0) {
      position += step;
    }
    return position >= 0 && position < source.length() && Character.isLetterOrDigit(source.charAt(position));
  }

  /**
   * @return <code>false</code> if the same words are misspelled as before.
   */
  boolean setMisspellings( List<Misspelling> found ) {
    BitSet before = getRanges();
    misspellings = found;
    return !before.equals(getRanges());
  }

  /**
   * Has to be called for each change of the Markdown. Words that are changed have to be checked again.
   */
  void textChanges( int start, int end, int inserted ) {
    if (misspellings.isEmpty()) {
      return;
    }
    List<Misspelling> remaining = new ArrayList<>();
    for (Misspelling word : misspellings) {
      if (word.start > end) {
        word.start += inserted - (end - start);
        word.end += inserted - (end - start);
        remaining.add(word);
      }
      else if (word.end < start) {
        remaining.add(word);
      }
    }
    misspellings = remaining;
  }

  /**
   * @return Offsets in the Markdown.
   */
  BitSet getRanges( ) {
    BitSet ranges = new BitSet();
    misspellings.forEach(word -> ranges.set(word.start, word.end));
    return ranges;
  }

  /**
   * @param offset Position in the Markdown.
   * @return Actions for the misspelled word at this position, empty if there is none.
   */
  List<IAction> createActions( int offset ) {
    List<IAction> actions = new ArrayList<>();
    for (Misspelling word : misspellings) {
      if (offset >= word.start && offset < word.end) {
        List<IJavaCompletionProposal> proposals = getProposals(word);
        proposals.stream().filter(proposal -> proposal.getRelevance() > ADD_WORD + 1).map(proposal -> getCorrection(word, proposal))
            .limit(MAX_SUGGESTIONS).forEach(correction -> actions.add(createAction(correction, ( ) -> correct(word, correction))));
        proposals.stream().filter(proposal -> proposal.getRelevance() == ADD_WORD).findFirst()
            .ifPresent(proposal -> actions.add(createAction("Add to Dictionary", ( ) -> addToDictionary(proposal))));
      }
    }
    return actions;
  }

  /**
   * @return The best one first.
   */
  private List<IJavaCompletionProposal> getProposals( Misspelling word ) {
    // Eclipse needs the window for its question about the dictionary
    ISourceViewer viewer = (ISourceViewer) Proxy.newProxyInstance(SpellCheck.class.getClassLoader(),
        new Class<?>[] { ISourceViewer.class }, ( proxy, method, arguments ) -> method.getName().equals("getTextWidget") ? text : null);
    return Arrays.stream(word.problem.getProposals(new TextInvocationContext(viewer, word.start, word.end - word.start)))
        .filter(IJavaCompletionProposal.class::isInstance).map(IJavaCompletionProposal.class::cast)
        .sorted(Comparator.comparingInt(IJavaCompletionProposal::getRelevance).reversed()
            .thenComparing(IJavaCompletionProposal::getDisplayString))
        .toList();
  }

  private static String getCorrection( Misspelling word, IJavaCompletionProposal proposal ) {
    IDocument document = new Document(word.checkedText);
    proposal.apply(document);
    int start = word.problem.getOffset();
    int length = word.problem.getLength() + document.getLength() - word.checkedText.length();
    return document.get().substring(start, start + length);
  }

  private void correct( Misspelling word, String correction ) {
    // The text may have been changed while the menu was open
    if (misspellings.contains(word)) {
      text.replaceMarkdown(word.start, word.end - word.start, correction);
    }
  }

  private void addToDictionary( IJavaCompletionProposal proposal ) {
    try {
      createDictionary();
      proposal.apply(null);
      text.checkSpelling();
    }
    catch (IOException | BackingStoreException e) {
      IStatus status = new Status(IStatus.ERROR, SpellCheck.class, e.toString(), e);
      ILog.of(SpellCheck.class).log(status);
      ErrorDialog.openError(text.getShell(), "Add to Dictionary", "Unable to create the dictionary.", status);
    }
  }

  /**
   * Without a file for new words, Eclipse would ask for an existing one.
   */
  private static void createDictionary( ) throws IOException, BackingStoreException {
    if (Platform.getPreferencesService().getString(JAVA_TOOLS, USER_DICTIONARY, "", null).isBlank()) {
      Path file = Platform.getStateLocation(FrameworkUtil.getBundle(SpellCheck.class)).append("dictionary.txt").toPath();
      if (!Files.exists(file)) {
        Files.createFile(file);
      }
      IEclipsePreferences settings = InstanceScope.INSTANCE.getNode(JAVA_TOOLS);
      settings.put(USER_DICTIONARY, file.toString());
      settings.flush();
    }
  }

  private static IAction createAction( String name, Runnable task ) {
    return new Action(name) {
      @Override
      public void run( ) {
        task.run();
      }
    };
  }
}
