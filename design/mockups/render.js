// Renders SQRN design mockups to PNG (design review helper).
// Usage: node render.js [name ...]   (no args = all)
const path = require("path");
const { chromium } = require("E:/ZX-16 Pseudobrain/05 Skills/Tools/playwright-cli/node_modules/playwright");

const PAGES = {
  "day-dark": ["day.html", 1280, 800],
  "day-light": ["day.html?theme=light", 1280, 800],
  "week-dark": ["week.html", 1280, 800],
  "month-dark": ["month.html", 1280, 800],
  "year-dark": ["year.html", 1280, 800],
  "year-light": ["year.html?theme=light", 1280, 800],
  "focus-dark": ["focus.html", 1280, 800],
  "settings-appearance": ["settings.html", 1280, 800],
  "settings-categories": ["settings-categories.html", 1280, 800],
  "settings-privacy": ["settings-privacy.html", 1280, 800],
  "settings-sync": ["settings-sync.html", 1280, 800],
  "tray": ["tray.html", 1280, 800],
  "android": ["android.html", 1600, 1040],
  "icons": ["icons.html", 1600, 1000],
};

(async () => {
  const want = process.argv.slice(2);
  const out = path.join(__dirname, "..", "renders");
  require("fs").mkdirSync(out, { recursive: true });
  const browser = await chromium.launch({ executablePath: "C:/Program Files/Google/Chrome/Application/chrome.exe" });
  for (const [name, [file, w, h]] of Object.entries(PAGES)) {
    if (want.length && !want.includes(name)) continue;
    const page = await browser.newPage({ viewport: { width: w, height: h }, deviceScaleFactor: 2 });
    const errors = [];
    page.on("pageerror", (e) => errors.push(e.message));
    page.on("console", (m) => m.type() === "error" && errors.push(m.text()));
    const url = "file:///" + path.join(__dirname, file.split("?")[0]).replace(/\\/g, "/") + (file.includes("?") ? "?" + file.split("?")[1] : "");
    await page.goto(url);
    await page.waitForTimeout(250);
    await page.screenshot({ path: path.join(out, name + ".png") });
    console.log(name, errors.length ? "ERRORS: " + errors.join(" | ") : "ok");
    await page.close();
  }
  await browser.close();
})();
