import { readFileSync } from "node:fs";
import { stripTypeScriptTypes } from "node:module";
import { join } from "node:path";
import { expect, test } from "@playwright/test";
import { fileProblem, plan, WHOLE } from "../../customer/src/lib/photo";

// 사진 줄이기(#12)의 규칙과 실제 브라우저의 그리기. 화면은 아직 없다
test("자를 자리: 768×1024 안으로 줄이고 키우지 않으며, 벗어난 값은 안으로 당긴다", () => {
  expect(plan(3000, 4000, WHOLE)).toMatchObject({ w: 768, h: 1024 });
  expect(plan(3000, 4000, WHOLE, { w: 1536, h: 2048 }), "쓰는 곳이 최대 크기를 정할 수 있음").toMatchObject({ w: 1536, h: 2048 });
  expect(plan(1000, 1000, WHOLE, { w: 1536, h: 2048 })).toMatchObject({ w: 1000, h: 1000 });
  expect(plan(4000, 1000, WHOLE)).toMatchObject({ w: 768, h: 192 });
  expect(plan(300, 200, WHOLE)).toMatchObject({ w: 300, h: 200 });
  expect(plan(1000, 1000, { x: 0.5, y: 0.5, w: 9, h: 9 })).toMatchObject({ x: 500, y: 500, sw: 500, sh: 500 });
  expect(plan(1000, 1000, { x: -1, y: NaN, w: 1, h: 1 })).toMatchObject({ x: 0, y: 0 });
  expect(plan(1000, 1000, { x: 0, y: 0, w: 0.01, h: 1 })).toBeNull();
  expect([fileProblem({ type: "image/svg+xml", size: 10 }), fileProblem({ type: "image/gif", size: 10 }), fileProblem({ type: "image/png", size: 11 * 2 ** 20 }), fileProblem({ type: "image/png", size: 0 }), fileProblem({ type: "image/png", size: 10 })]).toEqual(["type", "type", "size", "size", null]);
});

test("다시 그린 사진: JPEG이고, 원본에 숨은 글(위치 정보 자리)이 없으며, 고른 부분만 남는다", async ({ page }) => {
  const js = stripTypeScriptTypes(readFileSync(join(__dirname, "../../customer/src/lib/photo.ts"), "utf8"));
  await page.route("http://photo.test/", (r) => r.fulfill({ contentType: "text/html", body: "<!doctype html>" }));
  await page.route("http://photo.test/photo.js", (r) => r.fulfill({ contentType: "text/javascript", body: js }));
  await page.goto("http://photo.test/");
  // 휴대폰 사진처럼 촬영 정보, GPS 칸, "오른쪽으로 90도" 표시가 든 400×200 사진 (왼쪽 빨강, 오른쪽 파랑). 바로 세우면 200×400이고 아래가 파랑
  const photo = readFileSync(join(__dirname, "photo-gps.jpg")).toString("base64");
  const out = await page.evaluate(async (b64) => {
    const { shrinkPhoto } = await import("http://photo.test/photo.js" as string);
    const file = new File([Uint8Array.from(atob(b64), (x) => x.charCodeAt(0))], "a.jpg", { type: "image/jpeg" });
    // 앞머리에서 촬영 정보 글과 GPS 태그(0x8825)를 찾는다. Exif라는 글자만으로는 보지 않는다: Safari는 새 JPEG에 크기만 든 자기 Exif를 붙인다
    const has = async (b: Blob) => {
      const h = [...new Uint8Array(await b.slice(0, 400).arrayBuffer())], text = String.fromCharCode(...h);
      return [text.includes("GPS-37.5665"), /Exif/.test(text) && h.some((x, i) => (x === 0x88 && h[i + 1] === 0x25) || (x === 0x25 && h[i + 1] === 0x88))];
    };
    const { blob } = await shrinkPhoto(file, { x: 0, y: 0.5, w: 1, h: 0.5 });
    const bmp = await createImageBitmap(blob), d = Object.assign(document.createElement("canvas"), { width: 1, height: 1 }).getContext("2d")!;
    d.drawImage(bmp, 0, 0, 1, 1);
    const [r, , b] = d.getImageData(0, 0, 1, 1).data;
    const small = await shrinkPhoto(file, undefined, { w: 50, h: 50 }), sm = await createImageBitmap(small.blob);
    return { max: [sm.width, sm.height], before: await has(file), after: await has(blob), type: blob.type, w: bmp.width, h: bmp.height, blue: b > 200 && r < 60,
      fake: await shrinkPhoto(new File(["<script>alert(1)</script>"], "x.png", { type: "image/png" })), stored: localStorage.length + sessionStorage.length };
  }, photo);
  expect(out).toEqual({ max: [25, 50], before: [true, true], after: [false, false], type: "image/jpeg", w: 200, h: 200, blue: true, fake: { problem: "broken" }, stored: 0 });
});
