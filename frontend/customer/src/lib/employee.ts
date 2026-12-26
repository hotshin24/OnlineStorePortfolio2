"use client";

import { memberCall } from "@/lib/order";

/** MeEmployeeController / EmployeeService.View: 자격·한도는 서버의 실제 값만 표시한다. */
export type EmployeeView = {
  open: boolean;
  employee: boolean;
  reviewing: boolean;
  verifiedAt: string | null;
  reverificationDueDt: string | null;
  termsVer: string | null;
  limit: { year: number; limitAmt: number; usedAmt: number; remainingAmt: number } | null;
};

const base = "/api/members/me/employee";
export const getEmployee = () => memberCall<EmployeeView>(base);
export const requestEmployeeCode = (email: string) => memberCall<void>(`${base}/verification-code`, {
  method: "POST", body: JSON.stringify({ email }),
});
export const verifyEmployee = (code: string, termsVer: string) => memberCall<EmployeeView>(`${base}/verification`, {
  method: "POST", body: JSON.stringify({ code, agreed: true, termsVer }),
});
