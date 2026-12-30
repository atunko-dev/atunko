// Renders the PNG and ICO files from the SVG masters in this directory.
// Run `npm run brand` in docs/site.
import { readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";

const site = new URL("../site/", import.meta.url);
const { chromium } = createRequire(new URL("package.json", site))("@playwright/test");

const here = new URL("./", import.meta.url);
const img = new URL("supplemental-ui/img/", site);
const INDIGO = "#1B2347";

const browser = await chromium.launch();
const page = await browser.newPage();

/** Without a background the PNG is transparent. */
async function png(svg, width, height = width, background = "transparent") {
  const data = readFileSync(new URL(svg, here)).toString("base64");
  await page.setViewportSize({ width, height });
  await page.setContent(
    `<style>*{margin:0}body{background:${background}}img{display:block;width:${width}px;height:${height}px}</style>` +
      `<img src="data:image/svg+xml;base64,${data}">`,
  );
  await page.waitForFunction(() => document.images[0].complete);
  return page.screenshot({ omitBackground: background === "transparent" });
}

/** An ICO file is a small directory followed by the PNG files. */
function ico(images) {
  const header = Buffer.alloc(6 + 16 * images.length);
  header.writeUInt16LE(1, 2);
  header.writeUInt16LE(images.length, 4);
  let offset = header.length;
  images.forEach(({ size, data }, index) => {
    const entry = 6 + 16 * index;
    header.writeUInt8(size, entry);
    header.writeUInt8(size, entry + 1);
    header.writeUInt16LE(1, entry + 4);
    header.writeUInt16LE(32, entry + 6);
    header.writeUInt32LE(data.length, entry + 8);
    header.writeUInt32LE(offset, entry + 12);
    offset += data.length;
  });
  return Buffer.concat([header, ...images.map(({ data }) => data)]);
}

writeFileSync(new URL("atunko-symbol-512.png", here), await png("atunko-symbol.svg", 512));
writeFileSync(new URL("atunko-icon-512.png", here), await png("atunko-icon.svg", 512, 512, INDIGO));
writeFileSync(new URL("atunko-social-preview.png", here), await png("atunko-social-preview.svg", 1280, 640, INDIGO));

writeFileSync(new URL("logo.png", img), await png("atunko-icon.svg", 256));
writeFileSync(new URL("favicon.png", img), await png("atunko-icon.svg", 64));
writeFileSync(new URL("apple-touch-icon.png", img), await png("atunko-icon.svg", 180, 180, INDIGO));
writeFileSync(new URL("social-preview.png", img), readFileSync(new URL("atunko-social-preview.png", here)));
writeFileSync(new URL("favicon.svg", img), readFileSync(new URL("atunko-icon-small.svg", here)));
writeFileSync(
  new URL("favicon.ico", img),
  ico([
    { size: 16, data: await png("atunko-icon-small.svg", 16) },
    { size: 32, data: await png("atunko-icon-small.svg", 32) },
    { size: 48, data: await png("atunko-icon.svg", 48) },
  ]),
);
await browser.close();
