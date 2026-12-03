// Renders demo.html into docs/kmpli-<theme>.gif, one frame at a time through Chrome's
// DevTools protocol, so the result does not depend on how fast the machine running it is.
//
//   node render.mjs                     both themes, the full loop
//   node render.mjs --at 1.2,5.5 out/   only those moments, as PNGs, for checking a change
//
// Needs Node 22+, Google Chrome and ffmpeg.
import { spawn, execFileSync } from "node:child_process";
import { mkdtempSync, writeFileSync, rmSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const page = pathToFileURL(join(here, "demo.html")).href;
const CHROME = process.env.CHROME || "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome";
const PORT = 9337, FPS = 20, WIDTH = 1200, HEIGHT = 660;

const args = process.argv.slice(2);
const atIndex = args.indexOf("--at");
const moments = atIndex >= 0 ? args[atIndex + 1].split(",").map(Number) : null;
const previewDir = atIndex >= 0 ? resolve(args[atIndex + 2] || ".") : null;

const profile = mkdtempSync(join(tmpdir(), "kmpli-demo-"));
const chrome = spawn(CHROME, ["--headless=new", `--remote-debugging-port=${PORT}`, "--hide-scrollbars",
  "--force-color-profile=srgb", `--user-data-dir=${profile}`, "about:blank"], { stdio: "ignore" });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

let target;
for (let i = 0; i < 100 && !target; i++) {
  await sleep(200);
  try { target = (await (await fetch(`http://127.0.0.1:${PORT}/json`)).json()).find((t) => t.type === "page"); } catch {}
}
if (!target) throw new Error("Chrome did not start");
const ws = new WebSocket(target.webSocketDebuggerUrl);
await new Promise((r) => ws.addEventListener("open", r));
let id = 0;
const pending = new Map();
ws.addEventListener("message", (e) => {
  const m = JSON.parse(e.data);
  if (pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); }
});
const send = (method, params = {}) => new Promise((r) => { pending.set(++id, r); ws.send(JSON.stringify({ id, method, params })); })
  .then((m) => { if (m.error) throw new Error(`${method}: ${m.error.message}`); return m.result; });

await send("Emulation.setDeviceMetricsOverride", { width: WIDTH, height: HEIGHT, deviceScaleFactor: 1, mobile: false });

async function frames(theme, times, write) {
  await send("Page.navigate", { url: `${page}?theme=${theme}` });
  await sleep(800);
  for (const [i, t] of times.entries()) {
    await send("Runtime.evaluate", { expression: `render(${t})` });
    const { data } = await send("Page.captureScreenshot", { format: "png", clip: { x: 0, y: 0, width: WIDTH, height: HEIGHT, scale: 1 } });
    write(i, t, Buffer.from(data, "base64"));
  }
}

try {
  if (moments) {
    for (const theme of ["light", "dark"]) {
      await frames(theme, moments, (_, t, png) => writeFileSync(join(previewDir, `${theme}-${t.toFixed(2)}.png`), png));
    }
  } else {
    await send("Page.navigate", { url: page });
    await sleep(800);
    const duration = (await send("Runtime.evaluate", { expression: "DURATION", returnByValue: true })).result.value;
    const times = Array.from({ length: FPS * duration }, (_, i) => i / FPS);
    for (const theme of ["light", "dark"]) {
      const dir = mkdtempSync(join(tmpdir(), `kmpli-${theme}-`));
      await frames(theme, times, (i, _, png) => writeFileSync(join(dir, `f${String(i).padStart(4, "0")}.png`), png));
      const out = resolve(here, "..", `kmpli-${theme}.gif`);
      // One palette for the whole loop, and only the changed rectangle of each frame stored.
      execFileSync("ffmpeg", ["-y", "-loglevel", "error", "-framerate", String(FPS), "-i", join(dir, "f%04d.png"),
        "-vf", "split[a][b];[a]palettegen=max_colors=256:stats_mode=diff[p];[b][p]paletteuse=dither=sierra2_4a:diff_mode=rectangle",
        "-loop", "0", out]);
      rmSync(dir, { recursive: true, force: true });
      console.log(`${out}  ${(statSync(out).size / 1024).toFixed(0)} KB`);
    }
  }
} finally {
  ws.close();
  const exited = new Promise((r) => chrome.once("exit", r));
  chrome.kill();
  await exited;
  rmSync(profile, { recursive: true, force: true, maxRetries: 5 });
}
