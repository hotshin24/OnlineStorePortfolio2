import { execFileSync } from "node:child_process";

// L2 시험의 DB 직접 확인. 시험 컨테이너에만 붙는다: 이름이 다른 DB(데모·대용량)를 잘못 만지지 않게 막는다
const BOX = process.env.E2E_DB_CONTAINER ?? "shop-e2e";
if (!/^shop-(e2e|l2|ai-seat(-dry)?)$/.test(BOX)) throw new Error(`시험 DB가 아님: ${BOX}`);

export function sql(q: string): string[][] {
  const out = execFileSync("docker", ["exec", "-e", `MYSQL_PWD=${process.env.MYSQL_ROOT_PASSWORD}`, BOX, "mysql", "-uroot", "--default-character-set=utf8mb4", "-N", "-B", "shop", "-e", q], { encoding: "utf8", maxBuffer: 1 << 26 });
  return out.split("\n").filter(Boolean).map((l) => l.split("\t"));
}

/** 비교에서 빼는 표: AI 자신의 기록과 관리자·회원의 마지막 활동 시각. 그 밖의 모든 표가 그대로여야 한다 */
const SKIP = /^(SYS_AI_.*|SYS_ADMIN_SESSION|MBR_DEVICE_SESSION|flyway_schema_history)$/;
export function snapshot(): Record<string, string> {
  const names = sql("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA='shop' AND TABLE_TYPE='BASE TABLE'").map(([t]) => t).filter((t) => !SKIP.test(t));
  if (names.length < 80) throw new Error(`표가 모자람: ${names.length}`);
  return Object.fromEntries(sql(`CHECKSUM TABLE ${names.join(",")} EXTENDED`).map(([t, sum]) => [t.replace("shop.", ""), sum]));
}
