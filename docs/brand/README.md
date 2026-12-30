# atunko brand assets

| File | Use |
|---|---|
| `atunko-icon` | Symbol on a coloured tile. The default choice, and the one for app icons and avatars |
| `atunko-icon-small` | The same icon drawn for 32 px and below |
| `atunko-symbol`, `-light` | Symbol alone, for dark and for light surfaces |
| `atunko-lockup-dark`, `-light` | Symbol and name side by side, for dark and for light surfaces |
| `atunko-stacked-dark`, `-light` | Symbol above the name, for dark and for light surfaces |
| `atunko-symbol-white`, `-black`, `atunko-lockup-white`, `-black` | One colour |
| `atunko-social-preview` | 1280×640 social preview, uploaded manually in GitHub settings |

Every file is an SVG with a PNG next to it, except the small icon, which is an SVG here and an ICO file on the site. The
PNG files are transparent, apart from the icon and the social preview.

The SVG files are the masters. After changing one, run `npm ci && npm run brand` in `docs/site` to render the PNG and
ICO files again, including the site's copies in `docs/site/supplemental-ui/img/`.

See [BRAND.md](BRAND.md) for colours and rules.
