import { expect, test } from "@playwright/test";
import { open, card } from "./ai-center.spec";
test("probe", async ({ page }) => {
  await open(page, "/ai");
  await expect(card(page, "일별 모델 호출 추이").getByText("표로 보기")).toBeVisible();
  const r = await page.evaluate(() => new Promise((ok) => {
    const s = [...document.querySelectorAll("summary")].find((x) => x.textContent === "표로 보기")!, seen: string[] = []; let n = 0; const t0 = performance.now();
    const f = () => { const b = s.getBoundingClientRect(), k = `${b.x.toFixed(2)},${b.y.toFixed(2)},${b.width.toFixed(2)}`; if (seen.at(-1) !== k) seen.push(k); n++; if (performance.now() - t0 > 3000) ok({ frames: n, moves: seen.length, seen: seen.slice(0, 8), last: seen.slice(-3) }); else requestAnimationFrame(f); };
    requestAnimationFrame(f); setTimeout(() => ok({ frames: n, stalled: true, seen }), 6000);
  }));
  console.log("PROBE", JSON.stringify(r));
});
