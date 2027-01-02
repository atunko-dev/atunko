## Decision

A step is the composite cut down to the one branch that leads to the part, so the engine still applies options and
preconditions the way OpenRewrite does.

Rejected: copying option values to the sub-recipe entries (loses preconditions), and turning flattening off for
configured composites (turns it off for most large ones).

## Consequences

- Steps run one after the other, so a precondition sees what earlier steps changed.
- A step cannot be written to a run configuration or an export. The TUI run dialog therefore does not export while
  flattened, and leaving it restores the selected composites.
- Composites written in Java are not taken apart.
