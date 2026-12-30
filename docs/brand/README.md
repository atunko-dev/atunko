# atunko brand assets

| File | Use |
|---|---|
| `atunko-icon.svg` | Symbol on an indigo tile. The default choice, and the one for app icons and light surfaces |
| `atunko-icon-small.svg` | Heavier drawing of the icon for 32 px and below |
| `atunko-symbol.svg` | Transparent symbol for dark surfaces |
| `atunko-symbol-light.svg` | Transparent symbol for light surfaces |
| `atunko-lockup-dark.svg` | Symbol and wordmark for dark backgrounds |
| `atunko-lockup-light.svg` | Icon tile and wordmark for light backgrounds |
| `atunko-social-preview.svg` / `.png` | 1280×640 social preview, uploaded manually in GitHub settings |
| `atunko-symbol-512.png` | Transparent 512 px symbol, for dark surfaces |
| `atunko-icon-512.png` | Opaque 512 px icon, for the GitHub org avatar and other places that need a PNG |

The SVG files are the masters. After changing one, run `npm ci && npm run brand` in `docs/site` to render the PNG and
ICO files again, including the site's copies in `docs/site/supplemental-ui/img/`.

See [BRAND.md](BRAND.md) for colours and rules.
