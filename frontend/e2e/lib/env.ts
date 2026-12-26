import { resolve } from "node:path";

// scripts/env.sh와 같은 포트 (구현 IM-840 A)
export const BACKEND = `http://127.0.0.1:${process.env.E2E_BACKEND_PORT ?? 8189}`;
export const CUSTOMER = `http://127.0.0.1:${process.env.E2E_CUSTOMER_PORT ?? 3189}`;
export const ADMIN = `http://127.0.0.1:${process.env.E2E_ADMIN_PORT ?? 5189}`;
/** 전역 준비가 로그인해 둔 최고 관리자 세션 (2차 인증 다시 보내기 60초 간격 때문에 한 번만 로그인, SY-17 A) */
export const ADMIN_STATE = resolve(__dirname, "../.auth/admin.json");
export const QA_STATE = resolve(__dirname, "../.auth/qa.json");
/** 두 번째 관리자 세션 (김하늘, MD): 요청자와 승인자가 달라야 하는 처리에서 요청 쪽 (4단계) */
export const MD_STATE = resolve(__dirname, "../.auth/md.json");
/** 또 다른 최고 관리자 (한지원): 쓴 사람이 승인할 수 없는 처리의 승인 쪽. 기획전·공지 연동 시험에서만 로그인한다 */
export const SECOND_STATE = resolve(__dirname, "../.auth/second.json");
export const DEMO_MEMBER = { email: "demo@monowave.test", password: "Demo1234!" };
export const ADMIN_PASSWORD = "Admin1234!";
