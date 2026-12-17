import { useQueryClient } from "@tanstack/react-query";
import { adminCall } from "./api";
import { reasonHeaders, type AccessReason } from "./accessReason";

// 관리자 14 알림 API (구현 IM-471~IM-480, 화면 IM-716~IM-721). 템플릿 응답은 camelCase, 발송 조회 응답은 DB 칸 이름(대문자)

export type Template = {
  notificationTemplateId: number; notificationTypeCd: string; notificationChannelCd: string; templateVersionNo: number;
  templateApprovalStatusCd: string; titleCn: string | null; bodyCn: string; variableKeyJson: string | null; buttonJson: string | null;
  changeReasonCn: string | null; rejectReasonCn: string | null; vendorTemplateCd: string | null; writtenByAdminUserId: number | null;
  approvedByAdminUserId: number | null; approvedAt: string | null; reviewRequestedAt: string | null; useStartAt: string | null; useEndAt: string | null;
  createdAt: string; updatedAt: string | null;
};
export type TemplateDetail = { template: Template; variables: string[]; versions: Template[] };

export type SendRow = Record<string, string | number | null>;
export type SendPage = { page: number; size: number; totalCnt: number; items: SendRow[]; condition?: string };
export type SendDetail = { send: SendRow; attempts: SendRow[] };

export const SEND_KEYS = ["memberNo", "orderNo", "typeCd", "channelCd", "statusCd", "from", "to", "page", "size"] as const;

export const fetchTemplates = () => adminCall<Template[]>("/api/admin/notification-templates");
export const fetchTemplate = (id: number) => adminCall<TemplateDetail>(`/api/admin/notification-templates/${id}`);

export type Draft = { typeCd?: string | null; channelCd?: string | null; sourceTemplateId?: number | null; titleCn: string | null; bodyCn: string;
  buttonJson: string | null; changeReasonCn: string | null };

const expect = (t: Template) => ({ expectStatusCd: t.templateApprovalStatusCd, expectUpdatedAt: t.updatedAt });
const send = <T,>(path: string, method: string, body: unknown) => adminCall<T>(path, { method, body: JSON.stringify(body) });

/** 변수 목록 칸(variableKeyJson)은 비워 보냄: 서버가 본문에서 만든다 */
export const createTemplate = (d: Draft) => send<Template>("/api/admin/notification-templates", "POST", { ...d, variableKeyJson: null });
export const updateTemplate = (t: Template, d: Draft) =>
  send<Template>(`/api/admin/notification-templates/${t.notificationTemplateId}`, "PUT", { ...d, variableKeyJson: null, ...expect(t) });
export const requestReview = (t: Template) => send<Template>(`/api/admin/notification-templates/${t.notificationTemplateId}/review-request`, "POST", expect(t));
export const approveTemplate = (t: Template, vendorTemplateCd: string | null) =>
  send<Template>(`/api/admin/notification-templates/${t.notificationTemplateId}/approve`, "POST", { ...expect(t), vendorTemplateCd });
export const rejectTemplate = (t: Template, rejectReasonCn: string) =>
  send<Template>(`/api/admin/notification-templates/${t.notificationTemplateId}/reject`, "POST", { ...expect(t), rejectReasonCn });
export const startTemplate = (t: Template, startAt: string | null) =>
  send<Template>(`/api/admin/notification-templates/${t.notificationTemplateId}/start`, "POST", { ...expect(t), startAt });
export function deleteTemplate(t: Template): Promise<void> {
  const q = new URLSearchParams({ expectStatusCd: t.templateApprovalStatusCd });
  if (t.updatedAt) q.set("expectUpdatedAt", t.updatedAt);
  return adminCall(`/api/admin/notification-templates/${t.notificationTemplateId}?${q}`, { method: "DELETE" });
}

export const fetchSends = (p: URLSearchParams, reason: AccessReason) => adminCall<SendPage>(`/api/admin/notification-sends?${p}`, { headers: reasonHeaders(reason) });
export const fetchSend = (id: number, reason: AccessReason) => adminCall<SendDetail>(`/api/admin/notification-sends/${id}`, { headers: reasonHeaders(reason) });

/** 문구에 쓴 변수 #{이름} (서버 TemplateRules.variables와 같은 규칙) */
export function usedVariables(...texts: (string | null | undefined)[]): string[] {
  const out: string[] = [];
  for (const t of texts) for (const m of (t ?? "").matchAll(/#\{([^}]+)\}/g)) if (!out.includes(m[1])) out.push(m[1]);
  return out;
}

export function useTemplateRefresh() {
  const qc = useQueryClient();
  return () => {
    void qc.invalidateQueries({ queryKey: ["notificationTemplates"] });
    void qc.invalidateQueries({ queryKey: ["notificationTemplate"] });
  };
}
