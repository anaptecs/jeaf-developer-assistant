# JEAF Developer Assistant

Collection of tools that improve productivity when working with Eclipse.

- **Pull Requests:** view with the open pull requests of all projects in the workspace, from GitHub and Bitbucket Data Center.
  Double-click opens a pull request in the browser. The context menu also shows its changes in the compare editor and checks out its branch.
  Open it with *Window → Show View → Other... → JEAF → Pull Requests*.
  The logins stored in EGit are used. For GitHub this has to be a token that is allowed to read pull requests.
- **App Nap (macOS only):** App Nap is switched off while Eclipse is running, so that Eclipse is not throttled in the background.
  The Mac can still go to sleep when idle.
  To disable it, uncheck *JEAF Developer Assistant* in *Settings → General → Startup and Shutdown* and restart Eclipse.

## Build and Installation

- **Build:** `mvn clean verify`
- **Install:** *Help → Install New Software... → Add... → Local...*, select `site/target/repository`
