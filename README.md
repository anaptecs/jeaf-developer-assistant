# JEAF Developer Assistant

Collection of tools that improve productivity when working with Eclipse.

- **Pull Requests:** view with the open pull requests of all projects in the workspace, from GitHub and Bitbucket Data Center.
  Tabs show the pull requests waiting for your review, the ones created by you and all of them.
  Pictures of the users are shown next to their names, each one is loaded only once.
  Double-click opens a pull request in Eclipse. The context menu also opens it in the browser and checks out its branch.
  The editor in Eclipse shows title, branches and the buttons to review and merge above its tabs. It shows description, merge status, reviewers, the latest build (other builds of the branch are collapsed), comments and commits on tab *Overview*. Drag the line between both columns to change their width, a double-click restores the default; both columns scroll separately. Click the file of a comment to open it on tab *Changes*. *Edit* and *Delete* change your own comments in place. Tab *Changes* shows the changed files in one column together with their comments. The code is colored if [TM4E](https://github.com/eclipse-tm4e/tm4e) and its language pack are installed.
  *+* in front of a line adds a comment, drag it to comment on several lines. Comments are sent immediately or collected and sent together with the review. They are shown formatted while they are typed. Type *@* to mention somebody. Click a picture to enlarge it.
  On GitHub, *Paste* uploads a screenshot into a comment. This needs write access to the repository. An uploaded screenshot can't be deleted, even if the comment is not saved.
  The buttons above the changes and *Navigate → Next / Previous* go to the next or previous difference, also in other files.
  *Submit Review* next to the title sends a comment, approves the pull request or requests changes. The buttons next to it withdraw the own review and merge the pull request.
  Open it with *Window → Show View → Other... → JEAF → Pull Requests*.
  The logins stored in EGit are used. For GitHub this has to be a token that is allowed to read pull requests. To review and merge them, it also needs write access to pull requests and contents.
- **Markdown Editor:** `.md` files are shown formatted while they are edited. The Markdown characters are only visible at the cursor.
  The context menu or *Cmd+-* / *Ctrl+-* switches to the source. The last choice is used for the next file.
  *Cmd+Click* / *Ctrl+Click* opens links to web pages, headings and other files of the repository. *Find/Replace* searches the complete Markdown, also the parts that are not visible.
- **Spell Check:** misspelled words are marked in the Markdown Editor and in comments while they are typed. The context menu suggests corrections and adds words to the dictionary. Code, links and names of users are not checked.
  It is the spell checker of Eclipse with its settings in *General → Editors → Text Editors → Spelling*, American English by default. If no user defined dictionary is set there, the first word that is added creates one in the workspace.
- **App Nap (macOS only):** App Nap is switched off while Eclipse is running, so that Eclipse is not throttled in the background.
  The Mac can still go to sleep when idle.
  It can be switched on and off in *Settings → JEAF Developer Assistant*.

## Live Markdown for Eclipse

Text control for Eclipse plug-ins that shows Markdown formatted. It is a plug-in of its own and doesn't need the JEAF Developer Assistant.

- **Three modes:** formatted text, live editing (the Markdown characters are only visible at the cursor) and source.
  *Cmd+-* / *Ctrl+-* or the button of `ToggleSourceAction` switches between live editing and source.
- **Supported:** headings, lists, task lists, tables, quotes, code, links, pictures, strikethrough and common HTML tags including sections that can be collapsed.
- **Large pictures:** a click enlarges a picture, *Esc* or another click closes it. `setPictureZoom` switches it off.
- **Pasting pictures:** `setPictureStore` receives a picture from the clipboard and returns its address.
- **Look:** follows the fonts and colors of Eclipse, also the dark theme.
- **Spell check:** misspelled words are marked if the Java tools of Eclipse are installed, as its spell checker is part of them. `getSpellingActions` returns the entries for the context menu.
- **Code:** is colored if [TM4E](https://github.com/eclipse-tm4e/tm4e) and its language pack are installed. `CodeColors` provides the same colors for source files.

```java
MarkdownText text = new MarkdownText(parent, SWT.V_SCROLL, MarkdownMode.LIVE);
text.setMarkdown("Some **bold** text");
```

## Build and Installation

- **Build:** `./mvnw clean verify`
- **Install:** *Help → Install New Software... → Add... → Local...*, select `site/target/repository`

## License

[Apache License 2.0](LICENSE)
