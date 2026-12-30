const { readdirSync } = require("node:fs");
const path = require("node:path");
const { test, expect } = require("@playwright/test");
const AxeBuilder = require("@axe-core/playwright").default;

const root = path.join(__dirname, "../build/site");
const pages = readdirSync(root, { recursive: true })
  .map((file) => file.split(path.sep).join("/"))
  .filter((file) => file.startsWith("atunko/") && file.endsWith(".html"))
  .filter((file) => !file.endsWith("/cli.html")); // redirect from the old single page

/** Elements that reach outside the viewport, other than inside something that scrolls. */
function findOverflowing() {
  const viewport = document.documentElement.clientWidth;
  const scrolls = (element) => {
    for (let node = element.parentElement; node && node !== document.body; node = node.parentElement) {
      if (["auto", "scroll"].includes(getComputedStyle(node).overflowX)) return true;
    }
    return false;
  };
  return [...document.querySelectorAll("main *")]
    .filter((element) => {
      const box = element.getBoundingClientRect();
      return box.width > 0 && box.height > 0 && (box.right > viewport + 1 || box.left < -1) && !scrolls(element);
    })
    .map((element) => `${element.tagName.toLowerCase()}.${element.className}`.slice(0, 80));
}

test("the site has pages", () => {
  expect(pages.length).toBeGreaterThan(25);
});

test("the old command page redirects", async ({ page }) => {
  await page.goto("/atunko/0.1/cli.html");
  await page.waitForURL("**/cli/index.html");
});

test("search finds a command", async ({ page }) => {
  await page.goto("/atunko/0.1/index.html");
  await page.locator("#search-input").pressSequentially("checkpoint");
  await expect(page.locator(".search-result-item").first()).toBeVisible();
});

test("brand images exist", async ({ request }) => {
  for (const file of ["logo.png", "favicon.ico", "favicon.svg", "apple-touch-icon.png", "social-preview.png"]) {
    expect((await request.get(`/_/img/${file}`)).status(), file).toBe(200);
  }
});

test("the demo on the landing page exists", async ({ page, request }) => {
  await page.goto("/atunko/0.1/index.html");
  const demo = page.locator("video");
  for (const name of ["src", "poster"]) {
    const url = new URL(await demo.getAttribute(name), page.url());
    expect((await request.get(url.href)).status(), url.pathname).toBe(200);
  }
});

test("tabs work with the keyboard", async ({ page }) => {
  await page.goto("/atunko/0.1/installation.html");
  const unix = page.getByRole("tab", { name: "macOS and Linux" }).first();
  const windows = page.getByRole("tab", { name: "Windows" }).first();
  await unix.focus();
  await page.keyboard.press("ArrowRight");
  await expect(windows).toBeFocused();
  await expect(windows).toHaveAttribute("aria-selected", "true");
  await expect(page.getByText("%~dp0atunko.jar")).toBeVisible();
  await page.keyboard.press("Home");
  await expect(unix).toBeFocused();
  await expect(page.getByText("%~dp0atunko.jar")).toBeHidden();
});

test("tabs work without access to storage", async ({ page }) => {
  await page.addInitScript(() => {
    Object.defineProperty(window, "localStorage", {
      get() {
        throw new DOMException("denied", "SecurityError");
      },
    });
  });
  await page.goto("/atunko/0.1/installation.html");
  await expect(page.getByText("%~dp0atunko.jar")).toBeHidden();
  await expect(page.getByText("chmod +x")).toBeVisible();
  await page.getByRole("tab", { name: "Windows" }).first().click();
  await expect(page.getByText("%~dp0atunko.jar")).toBeVisible();
});

for (const file of pages) {
  test.describe(file, () => {
    test("links, anchors and images work", async ({ page, request, baseURL }) => {
      await page.goto(`/${file}`);
      const urls = await page.$$eval("main a[href], .navbar a[href], main img[src]", (nodes) =>
        nodes.map((node) => node.href || node.src),
      );
      for (const url of new Set(urls.filter((candidate) => candidate.startsWith(baseURL)))) {
        const [address, anchor] = url.split("#");
        const response = await request.get(address);
        expect(response.status(), url).toBe(200);
        if (anchor) expect(await response.text(), url).toContain(`id="${decodeURIComponent(anchor)}"`);
      }
    });

    test("fits a phone", async ({ page }) => {
      await page.setViewportSize({ width: 375, height: 800 });
      await page.goto(`/${file}`);
      expect(await page.evaluate(findOverflowing)).toEqual([]);
    });

    for (const colorScheme of ["light", "dark"]) {
      test(`text contrast, ${colorScheme}`, async ({ page }) => {
        await page.emulateMedia({ colorScheme });
        await page.goto(`/${file}`);
        const { violations } = await new AxeBuilder({ page }).withRules(["color-contrast"]).analyze();
        expect(violations.flatMap(({ nodes }) => nodes.map(({ target, html }) => `${target} ${html}`.slice(0, 160)))).toEqual([]);
      });
    }
  });
}
