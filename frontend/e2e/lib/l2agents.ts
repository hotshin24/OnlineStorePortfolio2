import { expect, request } from "@playwright/test";
import { ADMIN_STATE, BACKEND } from "./env";

/** 설정 버전은 등록만 되어 있고 최고 관리자가 사용을 시작해야 도우미가 열린다. 테스트 모델 버전이 아니면 시작하지 않는다 */
export async function startAgents(...codes: string[]) {
  const root = await request.newContext({ storageState: ADMIN_STATE });
  try {
    const path = `${BACKEND}/api/admin/ai/agent-versions`;
    const list = await root.get(path);
    expect(list.ok(), `설정 버전 조회 ${list.status()}`).toBe(true);
    const all = (await list.json()) as { aiAgentVersionId: number; agentCd: string; status: string; modelVendorCd: string }[];
    const csrf = decodeURIComponent((await root.storageState()).cookies.find((c) => c.name === "SHOP_ADMIN_CSRF")?.value ?? "");
    for (const cd of codes) {
      const newest = all.filter((v) => v.agentCd === cd).sort((a, b) => b.aiAgentVersionId - a.aiAgentVersionId)[0];
      expect(newest, `${cd}: 설정 버전이 등록되지 않음 (agent-versions 응답에 agentCd 없음)`).toBeDefined();
      expect(newest?.modelVendorCd, `${cd}: 테스트 모델 설정이 아님`).toBe("FAKE");
      if (newest.status !== "IN_USE") expect((await root.post(`${path}/${newest.aiAgentVersionId}/start`, { headers: { "X-CSRF-Token": csrf } })).ok(), `${cd} 사용 시작`).toBe(true);
    }
  } finally { await root.dispose(); }
}
