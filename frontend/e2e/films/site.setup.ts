import { request } from "@playwright/test";
import { existsSync, mkdirSync } from "node:fs";
import { dirname } from "node:path";
import { adminLogin } from "../lib/admin";
import { ADMIN, ADMIN_PASSWORD, ADMIN_STATE, BACKEND, CUSTOMER } from "../lib/env";

/** 시연 사이트에서 찍기 전의 준비 (11번). 시험용 준비(lib/global-setup.ts)와 달리 정책값을 바꾸지 않는다 */
export default async function () {
  if (process.env.FILM_SITE_OK !== "yes")
    throw new Error(`시연 자료에 회원과 주문이 남습니다 (films/README_시연사이트.md). 자리 ${CUSTOMER}, ${ADMIN}가 맞으면 FILM_SITE_OK=yes를 붙여 다시 실행하세요.`);
  for (const u of [CUSTOMER, ADMIN]) { const c = await request.newContext(); const r = await c.get(u); await c.dispose(); if (!r.ok()) throw new Error(`${u} ${r.status()}`); }
  if (existsSync(ADMIN_STATE)) {
    const c = await request.newContext({ storageState: ADMIN_STATE }), me = await c.get(`${BACKEND}/api/admin/me`);
    await c.dispose();
    if (me.ok()) return;
  }
  const c = await request.newContext();
  await adminLogin(c, "admin.root", process.env.FILM_ADMIN_PASSWORD ?? ADMIN_PASSWORD);
  mkdirSync(dirname(ADMIN_STATE), { recursive: true });
  await c.storageState({ path: ADMIN_STATE });
  await c.dispose();
}
