// 새 격리 DB에는 매일 도는 통계 집계가 없다. 관리자 화면과 같은 API로 두 집계를 손으로 돌려 어제까지 24일을 채운다(한 번에 8일씩, 기준 일자 3개). 지난주와 그 앞 주(많으면 20일 전)가 모두 있어야 온전한 비교를 볼 수 있고, 그보다 앞은 비워 둬서 "앞 기간이 일부만 집계됨"을 본다. 사용: node stats_prep.mjs
import path from "node:path"; import { execFileSync } from "node:child_process"; import { admin } from "./api.mjs";
execFileSync("bash", [path.join(import.meta.dirname, "guard.sh")]); const D = process.env.VC_DATA || path.join(process.env.HOME, "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc"), a = await admin(path.join(D, "out/admin.json"));
const jobs = (await a.call("GET", "/api/admin/batch-jobs")), list = (jobs.items ?? jobs).map((j) => j.jobCd ?? j.JOB_CD ?? j.batchJobCd), need = ["SYS_STAT_DAILY_AGGREGATE", ...list.filter((x) => /SALES.*AGGREGATE|PRD_SALES/.test(x))];
const day = (n) => new Date(Date.now() + 9 * 3600e3 - n * 864e5).toISOString().slice(0, 10);
for (const j of need) for (const baseDt of [day(17), day(9), day(1)]) { try { const r = await a.call("POST", `/api/admin/batch-jobs/${j}/runs`, { baseDt }); console.log(j, JSON.stringify(r).slice(0, 160)); } catch (e) { console.log(j, String(e.message).slice(0, 200)); } }
