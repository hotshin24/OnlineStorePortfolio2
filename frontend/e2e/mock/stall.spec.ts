import { expect, test } from "@playwright/test";
import { CUSTOMER } from "./lib";

// 진단 (29번, 12-25): WebKit에서 앞 쪽을 다 읽기 전에 옮기면 새 쪽이 "Loading…"에서 멈추는 까닭. MOCK_DISPLAY=on일 때만
test.skip(process.env.MOCK_DISPLAY !== "on", "display와 함께");
test("진단: 앞 쪽을 다 읽기 전에 옮김", async ({ page }) => {
  const at = (what: string) => page.evaluate(async (w) => {
    const raf = await Promise.race([new Promise((f) => requestAnimationFrame(() => f(true))), new Promise((f) => setTimeout(() => f(false), 1500))]);
    return { w, raf, frames: (window as unknown as { frames_: number }).frames_, rt: (window as unknown as { $RT?: number }).$RT, queued: (window as unknown as { $RB?: unknown[] }).$RB?.length, now: performance.now(), visible: document.visibilityState, focus: document.hasFocus(), ready: document.readyState, hidden: document.querySelectorAll('div[hidden][id^="S:"]').length, booted: "next" in window, pending: [...document.querySelectorAll("link[rel=stylesheet]")].filter((l) => !(l as HTMLLinkElement).sheet).map((l) => (l as HTMLLinkElement).href) };
  }, what);
  // 앞 실행(51734628761)에서 requestAnimationFrame을 계속 부르면 280번 가운데 한 번도 멈추지 않았다. 여기서는 부르지 않고, 멈춘 뒤에만 잰다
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
