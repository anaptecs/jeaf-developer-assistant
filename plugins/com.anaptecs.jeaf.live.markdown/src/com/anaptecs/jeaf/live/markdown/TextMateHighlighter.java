package com.anaptecs.jeaf.live.markdown;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.text.TextAttribute;
import org.eclipse.swt.SWT;
import org.eclipse.tm4e.core.grammar.IGrammar;
import org.eclipse.tm4e.core.grammar.IStateStack;
import org.eclipse.tm4e.core.grammar.IToken;
import org.eclipse.tm4e.core.grammar.ITokenizeLineResult;
import org.eclipse.tm4e.registry.IGrammarRegistryManager;
import org.eclipse.tm4e.registry.ITMScope;
import org.eclipse.tm4e.registry.TMEclipseRegistryPlugin;
import org.eclipse.tm4e.ui.TMUIPlugin;
import org.eclipse.tm4e.ui.themes.ITokenProvider;

/**
 * Uses the installed languages and the selected colors of TM4E.
 */
final class TextMateHighlighter implements Highlighter {
  /**
   * Number of code blocks that are kept.
   */
  private static final int CACHE_SIZE = 200;

  private static final int MAX_STYLES = 255;

  private static final Duration MAX_TIME_PER_LINE = Duration.ofMillis(100);

  /**
   * TM4E doesn't know the names that are common in Markdown.
   */
  private static final Map<String, Language> LANGUAGES = new LinkedHashMap<>();

  static {
    add("source.batchfile", "Batch", "bat", "batch", "cmd");
    add("source.c", "C", "c", "h");
    add("source.cs", "C#", "csharp", "cs", "c#");
    add("source.cpp", "C++", "cpp", "c++", "hpp");
    add("source.css", "CSS", "css");
    add("source.diff", "Diff", "diff", "patch");
    add("source.dockerfile", "Dockerfile", "dockerfile", "docker");
    add("source.go", "Go", "go", "golang");
    add("source.groovy", "Groovy", "groovy", "gradle");
    add("text.html.derivative", "HTML", "html", "htm");
    add("source.ini", "INI, Properties", "ini", "properties", "toml");
    add("source.java", "Java", "java");
    add("source.js", "JavaScript", "javascript", "js");
    add("source.json", "JSON", "json");
    add("source.makefile", "Makefile", "makefile", "make");
    add("text.html.markdown", "Markdown", "markdown", "md");
    add("source.php", "PHP", "php");
    add("source.powershell", "PowerShell", "powershell", "ps1");
    add("source.python", "Python", "python", "py");
    add("source.ruby", "Ruby", "ruby", "rb");
    add("source.rust", "Rust", "rust", "rs");
    add("source.shell", "Shell", "shell", "sh", "bash", "zsh");
    add("source.sql", "SQL", "sql");
    add("source.swift", "Swift", "swift");
    add("source.ts", "TypeScript", "typescript", "ts");
    add("text.xml", "XML", "xml", "xsd", "wsdl");
    add("source.yaml", "YAML", "yaml", "yml");
  }

  private final boolean dark;

  /**
   * Installed languages with their scopes.
   */
  private final Map<String, Language> languages = new LinkedHashMap<>(LANGUAGES);

  private final List<Style> styles = new ArrayList<>();

  private final Map<String, List<List<Token>>> cache = new LinkedHashMap<>(16, 0.75f, true) {
    private static final long serialVersionUID = 1L;

    @Override
    protected boolean removeEldestEntry( Map.Entry<String, List<List<Token>>> eldest ) {
      return size() > CACHE_SIZE;
    }
  };

  TextMateHighlighter( boolean dark ) {
    this.dark = dark;
    Set<String> installed = Arrays.stream(TMEclipseRegistryPlugin.getGrammarRegistryManager().getDefinitions())
        .map(definition -> definition.getScope().getName()).collect(Collectors.toSet());
    languages.keySet().retainAll(installed);
  }

  private static void add( String scope, String label, String... names ) {
    LANGUAGES.put(scope, new Language(label, List.of(names)));
  }

  @Override
  public List<Language> getLanguages( ) {
    return List.copyOf(languages.values());
  }

  @Override
  public Language findLanguage( String name ) {
    String scope = findScope(name);
    return scope == null ? null : languages.get(scope);
  }

  private String findScope( String name ) {
    String lowerCaseName = name.toLowerCase(Locale.ROOT);
    return languages.entrySet().stream().filter(entry -> entry.getValue().names().contains(lowerCaseName))
        .map(Map.Entry::getKey).findFirst().orElse(null);
  }

  @Override
  public Style getStyle( int number ) {
    return styles.get(number - 1);
  }

  @Override
  public List<List<Token>> highlight( String language, List<String> lines ) {
    String scope = findScope(language);
    if (scope == null) {
      return List.of();
    }
    return cache.computeIfAbsent(scope + '\n' + String.join("\n", lines), key -> tokenize(scope, lines));
  }

  @Override
  public List<List<Token>> highlightFile( String fileName, List<String> lines ) {
    IGrammarRegistryManager grammars = TMEclipseRegistryPlugin.getGrammarRegistryManager();
    IGrammar grammar = grammars.getGrammarFor(Platform.getContentTypeManager().findContentTypesFor(fileName));
    if (grammar == null) {
      grammar = grammars.getGrammarForFileExtension(fileName.substring(fileName.lastIndexOf('.') + 1));
    }
    return grammar == null ? List.of() : tokenize(grammar, grammar.getScopeName(), lines);
  }

  private List<List<Token>> tokenize( String scope, List<String> lines ) {
    IGrammar grammar = TMEclipseRegistryPlugin.getGrammarRegistryManager().getGrammarForScope(ITMScope.parse(scope));
    return grammar == null ? List.of() : tokenize(grammar, scope, lines);
  }

  private List<List<Token>> tokenize( IGrammar grammar, String scope, List<String> lines ) {
    ITokenProvider colors = TMUIPlugin.getThemeManager().getThemeForScope(scope, dark);
    List<List<Token>> result = new ArrayList<>();
    IStateStack state = null;
    for (String line : lines) {
      ITokenizeLineResult<IToken[]> tokenized = grammar.tokenizeLine(line, state, MAX_TIME_PER_LINE);
      state = tokenized.getRuleStack();
      List<Token> tokens = new ArrayList<>();
      for (IToken token : tokenized.getTokens()) {
        int style = findStyle(token.getScopes(), colors);
        if (style > 0 && token.getStartIndex() < line.length()) {
          tokens.add(new Token(token.getStartIndex(), Math.min(token.getEndIndex(), line.length()), style));
        }
      }
      result.add(tokens);
    }
    return result;
  }

  /**
   * The innermost scope with a color decides.
   *
   * @return 0 if the token looks like normal text.
   */
  private int findStyle( List<String> scopes, ITokenProvider colors ) {
    // The outermost scope is the language
    for (int i = scopes.size() - 1; i > 0; i--) {
      if (colors.getToken(scopes.get(i)).getData() instanceof TextAttribute attribute
          && (attribute.getForeground() != null || attribute.getStyle() != SWT.NORMAL)) {
        return numberOf(new Style(attribute.getForeground(),
            ((attribute.getStyle() & SWT.BOLD) != 0 ? TextAttributes.BOLD : 0)
                | ((attribute.getStyle() & SWT.ITALIC) != 0 ? TextAttributes.ITALIC : 0)));
      }
    }
    return 0;
  }

  private int numberOf( Style style ) {
    if (!styles.contains(style) && styles.size() < MAX_STYLES) {
      styles.add(style);
    }
    return styles.indexOf(style) + 1;
  }
}
