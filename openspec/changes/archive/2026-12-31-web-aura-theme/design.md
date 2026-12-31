## Decisions

- Aura over Lumo: it is the current Vaadin theme and needs only the accent colour to carry the brand.
- One stylesheet, `atunko.css`, replaces inline `--lumo-*` styles. Brand SVGs are copied from
  `docs/brand` at build time, not duplicated.
- Dry Run, not Execute, is primary: it writes nothing, so it is the safe default.
