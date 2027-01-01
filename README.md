<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/brand/atunko-lockup-dark.svg">
  <img src="docs/brand/atunko-lockup-light.svg" alt="atunko" height="80">
</picture>

# atunko

**atunkọ** (Yoruba) — _the act of rewriting/rebuilding_, from *atun* (again) + *kọ* (to write/build)

An open-source CLI + TUI tool for [OpenRewrite](https://docs.openrewrite.org) — recipe discovery,
browsing, configuration, execution, and saveable run configurations — all from the terminal.

> **Note:** "OpenRewrite" is a registered trademark of Moderne, Inc. This project is not affiliated
> with or endorsed by Moderne.

Documentation: <https://atunko-dev.github.io/atunko/>

## Requirements

- Java 25+

## Installation

No release has been published yet, so for now build atunko from source.

### Build from source

```bash
git clone https://github.com/atunko-dev/atunko.git
cd atunko
./gradlew :atunko-cli:shadowJar
```

The fat JAR is produced at `atunko-cli/build/libs/atunko-<version>.jar` — for example
`atunko-0.1.0-SNAPSHOT.jar`. (`atunko-cli/build/libs` also holds the thin
`atunko-cli-<version>.jar`, which is *not* runnable on its own.)

The usage examples below all invoke `atunko.jar`. To get that name from a local build, copy it:

```bash
cp atunko-cli/build/libs/atunko-[0-9]*.jar atunko.jar
java -jar atunko.jar --help
```

## Recipe modules

atunko ships only Apache-licensed OpenRewrite modules (about 480 recipes). Spring, Java migration,
static analysis, testing and other modules are under the Moderne Source Available License, so atunko
does not redistribute them. List the ones you want in `~/.config/atunko/recipe-modules.yml` and they
are downloaded from your own Maven repositories:

```yaml
modules:
  - org.openrewrite.recipe:rewrite-spring:6.37.1
  - org.openrewrite.recipe:rewrite-static-analysis:2.41.1
```

See [Add recipe modules](https://atunko-dev.github.io/atunko/atunko/0.1/recipes/modules.html) for the full list.

## Usage

### Interactive TUI

```bash
# Launch the interactive recipe browser (default command)
java -jar atunko.jar tui

# Launch with light theme
java -jar atunko.jar tui --theme light

# Launch with a custom CSS theme file
java -jar atunko.jar tui --css-file ~/.config/atunko/mytheme.tcss

# Launch with debug logging to a file
java -jar atunko.jar tui --log-file tui.log

# Browse a specific project, or every project under a directory
java -jar atunko.jar tui --project-dir /path/to/project
java -jar atunko.jar tui --workspace /path/to/workspace
```

Options:

- `--project-dir <path>` — project to run recipes against (default: current directory)
- `--workspace <path>` — workspace root; scans for all projects underneath (use instead of `--project-dir`)
- `--recipe-jar <path>`, `--recipes-file <path>` — add your own recipes (repeatable)
- `--theme <dark|light>` — select a bundled theme (default: `dark`)
- `--css-file <path>` — load a custom TCSS theme file (overrides `--theme` and the XDG default)
- `--log-file <path>` — write TUI debug output to a file (useful for troubleshooting)

**Theme resolution order:** `--css-file` → `~/.config/atunko/theme.tcss` (XDG) → `--theme` → `dark`

Key bindings:

| Key | Action |
|-----|--------|
| `↑`/`↓` | Navigate recipe list |
| `Tab`/`Shift+Tab` | Move focus between list and detail pane |
| `Enter` | Open recipe detail |
| `o` | Edit options of the highlighted recipe |
| `Space` | Toggle selection |
| `a` | Select all |
| `A` | Deselect all |
| `r` | Open run dialog with selected recipes |
| `t` | Open tag browser |
| `/` | Search recipes |
| `n`/`N` | Next / previous search match |
| `→`/`e`/`>` | Expand composite recipe |
| `←`/`<` | Collapse composite recipe |
| `E` | Expand all composite recipes |
| `W` | Collapse all composite recipes |
| `s` | Cycle sort order (name, tags, recent) |
| `u` | Cycle source filter (all, bundled, user) |
| `f` | Toggle favorite |
| `F` | Toggle favorites-only filter |
| `S` | Save selection as a run configuration |
| `L` | Load a run configuration |
| `Esc` | Clear search, filters, selection and recipe options |
| `?` | Show help overlay |
| `q` | Quit |

**Run dialog** (`r` from browser):

| Key | Action |
|-----|--------|
| `↑`/`↓` | Navigate run list |
| `Space`/`Enter` | Toggle individual recipe |
| `a` | Select all |
| `A` | Deselect all |
| `-` or `Ctrl+↑` | Move recipe up |
| `+` or `Ctrl+↓` | Move recipe down |
| `→`/`e`/`>` | Expand composite recipe |
| `←`/`<` | Collapse composite recipe |
| `l` | Flatten composite (replace with sub-recipes) |
| `L` | Flatten all composites |
| `o` | Edit options of the highlighted recipe |
| `x` | Export as Maven/Gradle plugin configuration |
| `r` | Run selected recipes |
| `d` | Dry-run (preview changes) |
| `?` | Show help overlay |
| `Esc`/`q` | Back |

> **Note:** atunko has no vim- or emacs-style bindings. `j`/`k` do not navigate — use the
> arrow keys, `Tab`, `Enter`, `Esc` and the single-letter mnemonics above.

**Composite recipes:** Recipes containing sub-recipes are marked with `▶` in the
browser. Expand them to see their sub-recipes, or flatten them in the run dialog
to run sub-recipes individually.

### List recipes

```bash
# List all available recipes
java -jar atunko.jar list

# List with sorting and output format
java -jar atunko.jar list --sort tags --format json
```

Options: `--sort <name|tags|recent>`, `--format <text|json>`, `--source <all|bundled|user>`.

### Search recipes

```bash
# Search for recipes by keyword
java -jar atunko.jar search "spring boot"
java -jar atunko.jar search "unused imports"

# Search in specific fields
java -jar atunko.jar search "spring" --field name --format json
```

Options: `--field <name|display_name|description|tags>` (comma-separated, default: all),
`--sort <name|tags|recent>`, `--format <text|json>`, `--source <all|bundled|user>`.

### Run a recipe

```bash
# Run a recipe against a project
java -jar atunko.jar run -r org.openrewrite.java.RemoveUnusedImports --project-dir /path/to/project
```

Options:

- `-r`, `--recipe` — Fully qualified recipe name (required)
- `--project-dir` — Path to the project directory (this or `--workspace` is required). Parses the
  sources, tests, resources and build files of every module, for Maven and Gradle (Groovy and Kotlin DSL).
- `--workspace` — Run against every project found under a workspace root
- `--git-checkpoint` — Create a git checkpoint before applying changes

See the [command reference](https://atunko-dev.github.io/atunko/atunko/0.1/cli/index.html) for all commands and options.

### Web UI

A browser-based recipe browser with the same discovery, selection, execution and diff
review as the TUI:

```bash
# Start the web UI on http://localhost:8080 against the current directory
java -jar atunko.jar webui

# Pick a port and a project
java -jar atunko.jar webui --port 9090 --project-dir /path/to/project

# Scan a parent directory and work across every project underneath
java -jar atunko.jar webui --workspace /path/to/workspace
```

Options:

- `--host <address>` — address to listen on (default: `localhost`; the web UI has no login)
- `--port <port>` — port to listen on (default: `8080`)
- `--project-dir <path>` — project directory (default: current directory)
- `--workspace <path>` — workspace root; scans for all Gradle/Maven projects underneath.
  Takes precedence over `--project-dir` when both are given.

The server runs in the foreground — stop it with `Ctrl+C`.

### Development shortcut

During development you can run commands directly via Gradle:

```bash
./gradlew :atunko-cli:run                           # Launch TUI (default)
./gradlew :atunko-cli:run --args="list"             # List all recipes
./gradlew :atunko-cli:run --args="search 'spring'"  # Search recipes
./gradlew :atunko-cli:run --args="run -r org.openrewrite.java.RemoveUnusedImports --project-dir ."
```

## Architecture

```
atunko/
├── atunko-cli/    # CLI entry point — Picocli commands, App main class, shadow JAR
├── atunko-tui/    # TUI module — TamboUI interactive interface
├── atunko-web/    # Web UI module — Vaadin browser interface
├── atunko-daemon/ # Background daemon that caches parsed sources between CLI runs
├── atunko-core/   # Core engine — recipe discovery, execution, project scanning
├── docs/          # Antora user docs + requirements traceability (reqstool)
└── openspec/      # Spec-driven development artifacts
```

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for build instructions, code quality setup, and development workflow.

## License

Apache License 2.0. See [LICENSE](LICENSE).
