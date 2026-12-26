// 연습용: 화면처럼 관리자 API로 회의실에 한 번 묻고, 화면이 보일 상태와 말만 적는다 (7번)
import path from "node:path"; import { randomUUID } from "node:crypto"; import { admin } from "./api.mjs";
const root = await admin(path.join(process.env.VC_DATA, "out/admin.json")), r = await root.raw("POST", "/api/admin/ai/runs", { agentCd: "OPERATIONS_MEETING", conversationNo: null, question: process.argv[2], context: null }, { "Idempotency-Key": process.argv[3] ?? randomUUID() });
if (!r.ok) console.log(`거절 ${r.status} ${r.body?.code} ${r.body?.detail}`);
else for (let i = 0; ; i++) { const v = await root.call("GET", `/api/admin/ai/runs/${r.body.runNo}`); if (v.finishedAt || i > 150) { console.log(`${v.status} ${r.body.runNo} ${v.failure?.message ?? ""}`); break; } await new Promise((ok) => setTimeout(ok, 1000)); }
