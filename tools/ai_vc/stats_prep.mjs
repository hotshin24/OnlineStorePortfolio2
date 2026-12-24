// 새 격리 DB에는 매일 도는 통계 집계가 없다. 관리자 화면과 같은 API로 두 집계를 손으로 돌려 어제까지 24일을 채운다(한 번에 8일씩, 기준 일자 3개). 지난주와 그 앞 주(많으면 20일 전)가 모두 있어야 온전한 비교를 볼 수 있고, 그보다 앞은 비워 둬서 "앞 기간이 일부만 집계됨"을 본다. 사용: node stats_prep.mjs
import path from "node:path"; import { execFileSync } from "node:child_process"; import { admin } from "./api.mjs";
execFileSync("bash", [path.join(import.meta.dirname, "guard.sh")]); const D = process.env.VC_DATA || path.join(process.env.HOME, "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc"), a = await admin(path.join(D, "out/admin.json"));
const jobs = (await a.call("GET", "/api/admin/batch-jobs")), list = (jobs.items ?? jobs).map((j) => j.jobCd ?? j.JOB_CD ?? j.batchJobCd), need = ["SYS_STAT_DAILY_AGGREGATE", ...list.filter((x) => /SALES.*AGGREGATE|PRD_SALES/.test(x))];
const day = (n) => new Date(Date.now() + 9 * 3600e3 - n * 864e5).toISOString().slice(0, 10);
// 앞 실행이 끝나야 다음을 부른다. 하나라도 성공하지 못하거나 24일이 다 차지 않으면 실패로 끝낸다 (2026-12-24 f2471f4c: 세 번째가 409였는데 통과로 지나가 6일이 빈 채 대조했다)
let bad = 0; const wait = (ms) => new Promise((r) => setTimeout(r, ms)), last = async (j) => (await a.call("GET", `/api/admin/batch-runs?jobCd=${j}&page=1&size=1`)).items[0];
// 매일 검증 3개도 돌린다: 도구가 "모두 돌았고 위반 없음"과 위반을 옳게 말하는지 볼 실행이 새 DB에는 없다
for (const [j, baseDt] of [...need.flatMap((x) => [day(17), day(9), day(1)].map((d) => [x, d])), ...["ORD_DAILY_CHECK", "PAY_DAILY_CHECK", "SYS_DAILY_CHECK"].map((x) => [x])]) {
  try {
    const before = (await last(j))?.batchRunId ?? 0; await a.call("POST", `/api/admin/batch-jobs/${j}/runs`, { baseDt }); let r;
    for (let i = 0; i < 240; i++) { await wait(500); r = await last(j); if (r && r.batchRunId !== before && r.batchRunStatusCd !== "RUNNING") break; r = null; }
    if (r?.batchRunStatusCd !== "SUCCEEDED") bad++; console.log(j, baseDt ?? "", r?.batchRunStatusCd ?? "2분 안에 끝나지 않음");
  } catch (e) { bad++; console.log(j, baseDt ?? "", String(e.message).slice(0, 200)); }
}
const days = new Set((await a.call("GET", `/api/admin/stats/sales?from=${day(24)}&to=${day(1)}`)).filter((x) => !x.live).map((x) => String(x.salesDt))).size; if (days !== 24) bad++;
console.log(`집계된 날 ${days}/24, 문제 ${bad}개`); process.exit(bad ? 1 : 0);
