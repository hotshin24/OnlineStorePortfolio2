// 새 격리 DB에는 매일 도는 통계 집계가 없다. 관리자 화면과 같은 API로 두 집계를 손으로 돌려 어제까지 8일을 채운다. 사용: node stats_prep.mjs
import path from "node:path"; import { execFileSync } from "node:child_process"; import { admin } from "./api.mjs";
execFileSync("bash", [path.join(import.meta.dirname, "guard.sh")]); const D = process.env.VC_DATA || path.join(process.env.HOME, "OnlineStorePortfolio2-data/2026-12-24_ai_scenarios/vc"), a = await admin(path.join(D, "out/admin.json"));
const jobs = (await a.call("GET", "/api/admin/batch-jobs")), list = (jobs.items ?? jobs).map((j) => j.jobCd ?? j.JOB_CD ?? j.batchJobCd), need = ["SYS_STAT_DAILY_AGGREGATE", ...list.filter((x) => /SALES.*AGGREGATE|PRD_SALES/.test(x))];
for (const j of need) { try { const r = await a.call("POST", `/api/admin/batch-jobs/${j}/runs`, {}); console.log(j, JSON.stringify(r).slice(0, 160)); } catch (e) { console.log(j, String(e.message).slice(0, 200)); } }
