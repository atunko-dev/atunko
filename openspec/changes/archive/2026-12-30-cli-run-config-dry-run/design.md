## Decisions

- A configuration with `exclude` is refused. The engine does not exclude sub-recipes, so running it
  would apply what the file says not to.
- The `workspace` block of a configuration is not used to pick the target; `--project-dir` or
  `--workspace` stays required, so a file never widens what a command changes.
- `--option` goes with `--recipe` only. A configuration carries its own options.
- A dry run takes no git checkpoint.
