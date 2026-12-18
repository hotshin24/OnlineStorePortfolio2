import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { SelectField } from "../../components/ui/DialogParts";
import { TextPreview } from "../../components/ui/TextPreview";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { shortDateTime } from "../../lib/format";
import { fetchTemplate, fetchTemplates, type Template } from "../../lib/notifications";
import { NOTIFICATION_CHANNEL, NOTIFICATION_TYPE, TEMPLATE_APPROVAL_STATUS, label } from "../../config/codes";
import { NotificationTabs } from "./NotificationTabs";
import { ApproveDialog, DeleteDialog, DraftDialog, RejectDialog, ReviewDialog, StartDialog } from "./TemplateDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 14 알림 템플릿 (설계 운영 ② 8·9, NT-10 A·NT-58 A, 구현 IM-471~IM-475, 화면 IM-717 A·IM-720 A).
// 왼쪽 종류 × 채널 목록(지금 쓰는 버전, 진행 중 버전 표시) + 오른쪽 상세(버전 표·미리보기·상태별 단추). 고른 버전은 ?id=
type Open = "new" | "edit" | "review" | "delete" | "approve" | "reject" | "start" | null;
type Group = { key: string; typeCd: string; channelCd: string; current: Template | null; pending: Template[]; all: Template[] };

const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));
const live = (t: Template) => !!t.useStartAt && !t.useEndAt;

function groups(list: Template[]): Group[] {
  const m = new Map<string, Group>();
  for (const t of list) {
    const key = `${t.notificationTypeCd}:${t.notificationChannelCd}`;
    const g = m.get(key) ?? { key, typeCd: t.notificationTypeCd, channelCd: t.notificationChannelCd, current: null, pending: [], all: [] };
    g.all.push(t);
    if (live(t)) g.current = t;
    if (["DRAFT", "IN_REVIEW", "REJECTED"].includes(t.templateApprovalStatusCd)) g.pending.push(t);
    m.set(key, g);
  }
  const order = (c: string) => NOTIFICATION_TYPE.findIndex(([x]) => x === c);
  return [...m.values()].sort((a, b) => order(a.typeCd) - order(b.typeCd) || a.channelCd.localeCompare(b.channelCd));
}

export function NotificationTemplatePage() {
  const [sp, setSp] = useSearchParams();
  const id = Number(sp.get("id") ?? 0);
  const type = sp.get("type") ?? "";
  const onlyPending = sp.get("pending") === "Y";
  const { data: me } = useMe();
  const write = can(me, "SYS_NOTIFICATION", "WRITE");
  const approve = can(me, "SYS_NOTIFICATION", "APPROVE");
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["notificationTemplates"], queryFn: fetchTemplates });
  const one = useQuery({ queryKey: ["notificationTemplate", id], queryFn: () => fetchTemplate(id), enabled: id > 0 });
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; });
  const gs = groups(list.data ?? []).filter((g) => (!type || g.typeCd === type) && (!onlyPending || g.pending.length > 0));
  const pick = (g: Group) => set("id", String((g.pending[0] ?? g.current ?? g.all[0]).notificationTemplateId));
  const d = one.data;
  const t = d?.template;
  const done = (text: string, saved?: Template) => {
    setOpen(null);
    setNotice(text);
    if (saved) set("id", String(saved.notificationTemplateId));
  };
  const btn = (text: string, k: Open, disabled = false) => (
    <button type="button" className={styles.toolSmall} disabled={disabled} onClick={() => { setNotice(""); setOpen(k); }}>{text}</button>
  );
  const mine = !!t && t.writtenByAdminUserId === me?.adminUserId;

  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>알림</h1></div>
      <NotificationTabs />
      <p className={form.small}>
        문구를 고치면 새 버전 행이 생기고 옛 버전은 고치지 않습니다 (NT-10 A). 작성 → 검수 요청 → 승인(작성자 말고, NT-58 A) → 사용 시작 순서이고,
        사용을 시작하면 같은 시각에 지금 버전이 끝납니다 (IM-472 A). 1차 알림 종류만 보입니다.
      </p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <SplitView
        list={
          <>
            <div className={styles.filters}>
              <div className={styles.filterRow}>
                <SelectField label="종류" value={type} onChange={(v) => set("type", v)} list={NOTIFICATION_TYPE} empty="전체" />
              </div>
              <div className={styles.checks}>
                <label className={form.check}><input type="checkbox" checked={onlyPending} onChange={(e) => set("pending", e.target.checked ? "Y" : "")} />작성 중·검수 중·반려가 있는 것만</label>
              </div>
            </div>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>종류</th><th className={table.nowrap}>채널</th><th className={table.nowrap}>지금 버전</th><th>진행 중</th></tr></thead>
                <tbody>
                  {list.isPending && <LoadingRow cols={4} />}
                  {list.isError && <tr><td colSpan={4} className={table.empty}>{errorText(list.error)}</td></tr>}
                  {list.data && gs.length === 0 && <tr><td colSpan={4} className={table.empty}>조건에 맞는 템플릿이 없습니다.</td></tr>}
                  {gs.map((g) => {
                    const sel = g.all.some((x) => x.notificationTemplateId === id);
                    return (
                      <tr key={g.key} className={`${table.clickable} ${sel ? split.selected : ""}`} aria-selected={sel} onClick={() => pick(g)}>
                        <td>{label(NOTIFICATION_TYPE, g.typeCd)}<br /><span className={styles.muted}>{g.typeCd}</span></td>
                        <td className={table.nowrap}>{label(NOTIFICATION_CHANNEL, g.channelCd)}</td>
                        <td className={table.nowrap}>{g.current ? `v${g.current.templateVersionNo}` : <span className={table.badgeStrong}>없음</span>}</td>
                        <td>{g.pending.map((p) => <span key={p.notificationTemplateId} className={p.templateApprovalStatusCd === "REJECTED" ? table.badgeStrong : table.badge}>v{p.templateVersionNo} {label(TEMPLATE_APPROVAL_STATUS, p.templateApprovalStatusCd)}</span>)}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </>
        }
        detail={!id ? <p className={styles.muted}>목록에서 템플릿을 고르세요.</p> : !d || !t ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : (
          <>
            <div className={styles.head}>
              <h2 className={styles.title}>
                {label(NOTIFICATION_TYPE, t.notificationTypeCd)} · {label(NOTIFICATION_CHANNEL, t.notificationChannelCd)} v{t.templateVersionNo}{" "}
                <span className={t.templateApprovalStatusCd === "REJECTED" ? table.badgeStrong : table.badge}>{label(TEMPLATE_APPROVAL_STATUS, t.templateApprovalStatusCd)}</span>
                {live(t) && <span className={table.badge}>사용 중</span>}
              </h2>
              <p className={styles.sub}>템플릿 #{t.notificationTemplateId} · 최종 수정 {shortDateTime(t.updatedAt ?? t.createdAt)}</p>
            </div>
            <SectionCard title="문구" tools={
              <>
                {write && btn("새 버전", "new")}
                {write && ["DRAFT", "REJECTED"].includes(t.templateApprovalStatusCd) && btn("고치기", "edit")}
                {write && t.templateApprovalStatusCd === "DRAFT" && btn("검수 요청", "review")}
                {write && ["DRAFT", "REJECTED"].includes(t.templateApprovalStatusCd) && btn("지우기", "delete")}
                {approve && t.templateApprovalStatusCd === "IN_REVIEW" && btn("승인", "approve", mine)}
                {approve && t.templateApprovalStatusCd === "IN_REVIEW" && btn("반려", "reject", mine)}
                {approve && t.templateApprovalStatusCd === "APPROVED" && !t.useStartAt && btn("사용 시작", "start")}
              </>
            }>
              <TextPreview title={t.titleCn} body={t.bodyCn} allowed={d.variables} />
              {mine && t.templateApprovalStatusCd === "IN_REVIEW" && <p className={form.small}>내가 쓴 버전이라 승인·반려할 수 없습니다 (NT-58 A).</p>}
              {t.templateApprovalStatusCd === "REJECTED" && <p className={form.alert}>반려 사유: {s(t.rejectReasonCn)}</p>}
              <dl className={`${table.dl} ${styles.gapTop}`}>
                <dt>쓸 수 있는 변수</dt><dd>{d.variables.map((v) => `#{${v}}`).join(" ") || "-"}</dd>
                <dt>바꾼 이유</dt><dd>{s(t.changeReasonCn)}</dd>
                {t.notificationChannelCd === "ALIMTALK" && <><dt>업체 템플릿 코드</dt><dd>{s(t.vendorTemplateCd)}</dd><dt>버튼</dt><dd>{s(t.buttonJson)}</dd></>}
                <dt>작성 · 승인</dt><dd>관리자 {s(t.writtenByAdminUserId)} · {t.approvedAt ? `관리자 ${s(t.approvedByAdminUserId)} (${shortDateTime(t.approvedAt)})` : "-"}</dd>
                <dt>사용 기간</dt><dd>{t.useStartAt ? `${shortDateTime(t.useStartAt)} ~ ${t.useEndAt ? shortDateTime(t.useEndAt) : ""}` : "-"}</dd>
              </dl>
            </SectionCard>
            <SectionCard title="버전">
              <div className={table.wrap}>
                <table className={table.table}>
                  <thead><tr><th>버전</th><th>상태</th><th>바꾼 이유</th><th>사용 기간</th></tr></thead>
                  <tbody>
                    {d.versions.map((v) => (
                      <tr key={v.notificationTemplateId} className={`${table.clickable} ${v.notificationTemplateId === id ? split.selected : ""}`}
                        onClick={() => set("id", String(v.notificationTemplateId))}>
                        <td>v{v.templateVersionNo}</td>
                        <td className={table.nowrap}>{label(TEMPLATE_APPROVAL_STATUS, v.templateApprovalStatusCd)}{live(v) && " · 사용 중"}</td>
                        <td>{s(v.changeReasonCn)}</td>
                        <td className={table.nowrap}>{v.useStartAt ? `${shortDateTime(v.useStartAt)} ~ ${v.useEndAt ? shortDateTime(v.useEndAt) : ""}` : "-"}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </SectionCard>
          </>
        )}
      />
      {d && t && open === "new" && <DraftDialog source={d.versions.find(live) ?? t} variables={d.variables} onClose={() => setOpen(null)} onDone={done} />}
      {d && t && open === "edit" && <DraftDialog edit={t} source={t} variables={d.variables} onClose={() => setOpen(null)} onDone={done} />}
      {t && open === "review" && <ReviewDialog t={t} onClose={() => setOpen(null)} onDone={done} />}
      {t && open === "delete" && <DeleteDialog t={t} onClose={() => setOpen(null)} onDone={(x) => { done(x); set("id", String(d?.versions.find(live)?.notificationTemplateId ?? "")); }} />}
      {t && open === "approve" && <ApproveDialog t={t} onClose={() => setOpen(null)} onDone={done} />}
      {t && open === "reject" && <RejectDialog t={t} onClose={() => setOpen(null)} onDone={done} />}
      {t && open === "start" && <StartDialog t={t} current={d?.versions.find(live) ?? null} onClose={() => setOpen(null)} onDone={done} />}
    </>
  );
}
