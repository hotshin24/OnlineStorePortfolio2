import { execFileSync } from "node:child_process";
import { expect, test } from "@playwright/test";

// 두 앱이 함께 쓰는 파일은 앱을 빌드할 때 원본에서 두 앱으로 복사된다. 원본이 옛것이면 새 화면이 소리 없이 옛 코드로 돌아간다.
// 빌드한 뒤의 파일은 늘 같으므로, 커밋된 내용을 견준다.
test("두 앱이 함께 쓰는 파일은 원본과 사본이 같다", () => {
  const blob = (path: string) => execFileSync("git", ["rev-parse", `HEAD:frontend/${path}`], { encoding: "utf8" }).trim();
  const differ: string[] = [];
  for (const app of ["customer", "admin"]) {
    for (const f of ["aiRun.ts", "aiExtras.ts", "once.ts", "voice.ts"]) if (blob(`shared/${f}`) !== blob(`${app}/src/lib/${f}`)) differ.push(`${app}/src/lib/${f}`);
    if (blob("tokens.css") !== blob(`${app}/src/styles/tokens.css`)) differ.push(`${app}/src/styles/tokens.css`);
  }
  expect(differ).toEqual([]);
});
