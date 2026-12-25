import { expect, test } from "@playwright/test";
import { CUSTOMER } from "./lib";

// 진단 (29번, 12-25): WebKit에서 앞 쪽을 다 읽기 전에 옮기면 새 쪽이 "Loading…"에서 멈추는 까닭. MOCK_DISPLAY=on일 때만
test.skip(process.env.MOCK_DISPLAY !== "on", "display와 함께");
test("진단: 앞 쪽을 다 읽기 전에 옮김", async ({ page }) => {
  const at = (what: string) => page.evaluate(async (w) => {
    const raf = await Promise.race([new Promise((f) => requestAnimationFrame(() => f(true))), new Promise((f) => setTimeout(() => f(false), 1500))]);
    return { w, raf, frames: (window as unknown as { frames_: number }).frames_, rt: (window as unknown as { $RT?: number }).$RT, queued: (window as unknown as { $RB?: unknown[] }).$RB?.length, now: performance.now(), visible: document.visibilityState, focus: document.hasFocus(), ready: document.readyState, hidden: document.querySelectorAll('div[hidden][id^="S:"]').length, booted: "next" in window, pending: [...document.querySelectorAll("link[rel=stylesheet]")].filter((l) => !(l as HTMLLinkElement).sheet).map((l) => (l as HTMLLinkElement).href) };
  }, what);
  // 브라우저가 화면을 그리는지(requestAnimationFrame)를 쪽이 열리는 순간부터 센다. React는 도착한 조각을 그 신호에 맞춰 끼운다
  await page.addInitScript(() => { const w = window as unknown as { frames_: number }; w.frames_ = 0; const f = () => { w.frames_++; requestAnimationFrame(f); }; requestAnimationFrame(f); });
  for (const [i, path] of ["/", "/category", "/products/MOCK001", "/bag", "/terms", "/", "/category"].entries()) {
    await page.goto(CUSTOMER + path);
    const ok = await page.getByRole("region", { name: "Important notice" }).waitFor({ timeout: 5000 }).then(() => true, () => false);
    if (!ok) {
      console.log("STALL", i, JSON.stringify(await at("멈춘 뒤")));
      await page.mouse.move(100, 100);
      await page.waitForTimeout(1500);
      console.log("STALL 마우스 뒤", JSON.stringify(await at("마우스 뒤")));
    }
    expect.soft(ok, `옮김 ${i}`).toBe(true);
  }
});
