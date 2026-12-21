import { Fragment, useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { Pagination } from "../../components/ui/Pagination";
import { SelectField } from "../../components/ui/DialogParts";
import { JsonView } from "../../components/ui/JsonView";
import { useSearchForm } from "../../lib/useSearchForm";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { fetchSend, fetchSends, SEND_KEYS, type SendRow } from "../../lib/notifications";
import {
  NOTIFICATION_CHANNEL, NOTIFICATION_FAILURE_REASON, NOTIFICATION_RECIPIENT_TYPE, NOTIFICATION_SEND_STATUS, NOTIFICATION_SUPPRESS_REASON, NOTIFICATION_TYPE, label,
} from "../../config/codes";
import { NotificationTabs } from "./NotificationTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 14 알림 발송 조회 (설계 운영 ② 6·7, NT-59 A, 구현 IM-476~IM-478). 회원번호 또는 주문번호가 있어야 찾고(이름·연락처 없음),
// 목록은 접속 기록 대량 조회, 행을 펼치면 상세 조회 1행. 기간은 회원번호일 때만 (기본 30일, 최대 92일), 주문번호면 기간 없이
const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));

export function NotificationSendPage() {
  const reason = useAccessReason();
  const ready = reasonReady(reason);
  const sf = useSearchForm(SEND_KEYS, () => ({}), ["orderNo"]);
  const { draft, query, set } = sf;
  const has = !!(query.get("memberNo") || query.get("orderNo"));
  const [openId, setOpenId] = useState<number | null>(null);
  const { data, error, isFetching, refetch } = useQuery({
    queryKey: ["notificationSends", query.toString(), reason?.code, reason?.desc],
    queryFn: () => fetchSends(query, reason!),
    enabled: ready && has,
    placeholderData: keepPreviousData,
  });
  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>알림</h1>
        <AccessReasonBar />
      </div>
      <NotificationTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="발송 검색">
        <div className={styles.filterRow}>
          <label className={form.field}><span>회원번호</span>
            <input className={form.control} value={draft.memberNo} onChange={(e) => set("memberNo", e.target.value.toUpperCase())} placeholder="M0000000000" /></label>
          <label className={form.field}><span>주문번호</span>
            <input className={form.control} value={draft.orderNo} onChange={(e) => set("orderNo", e.target.value.toUpperCase())} placeholder="20261217-XXXXXX" /></label>
          <label className={form.field}>
            <span>기간 (회원번호만, 최대 92일)</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
        </div>
        <div className={styles.filterRow}>
          <SelectField label="종류" value={draft.typeCd} onChange={(v) => set("typeCd", v)} list={NOTIFICATION_TYPE} empty="전체" />
          <SelectField label="채널" value={draft.channelCd} onChange={(v) => set("channelCd", v)} list={NOTIFICATION_CHANNEL} empty="전체" />
          <SelectField label="상태" value={draft.statusCd} onChange={(v) => set("statusCd", v)} list={NOTIFICATION_SEND_STATUS} empty="전체" />
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={!ready || isFetching || !(draft.memberNo.trim() || draft.orderNo.trim())}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
        <p className={form.small}>회원번호나 주문번호로만 찾습니다. 관리자 알림은 나오지 않습니다. 목록과 상세 조회는 개인정보 접속 기록에 남습니다.</p>
      </form>
      {!ready && <p className={form.small}>오른쪽 위 열람 사유를 고르면 조회할 수 있습니다.</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {data && has && (
        <section aria-label="발송 결과" aria-busy={isFetching}>
          <p className={styles.count}>발송 <b>{num(data.totalCnt)}</b>건</p>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th>요청 시각</th><th>종류</th><th>채널</th><th>상태</th><th>받는 대상</th><th>업무 참조</th><th className={table.num}>시도</th></tr></thead>
              <tbody>
                {data.items.length === 0 && <tr><td colSpan={7} className={table.empty}>발송이 없습니다.</td></tr>}
                {data.items.map((r) => {
                  const id = Number(r.NOTIFICATION_SEND_ID);
                  return (
                    <Fragment key={id}>
                      <tr className={table.clickable} aria-expanded={openId === id} onClick={() => setOpenId(openId === id ? null : id)}>
                        <td className={table.nowrap}>{shortDateTime(r.CREATED_AT)}</td>
                        <td>{label(NOTIFICATION_TYPE, r.NOTIFICATION_TYPE_CD)}</td>
                        <td className={table.nowrap}>{label(NOTIFICATION_CHANNEL, r.NOTIFICATION_CHANNEL_CD)}</td>
                        <td className={table.nowrap}><StatusBadge r={r} /></td>
                        <td className={table.nowrap}>{label(NOTIFICATION_RECIPIENT_TYPE, r.RECIPIENT_TYPE_CD)} {s(r.MEMBER_NO ?? r.ORDER_NO)}</td>
                        <td className={table.nowrap}>{s(r.BUSINESS_REF_TYPE_CD)} #{s(r.BUSINESS_REF_ID)}</td>
                        <td className={table.num}>{s(r.ATTEMPT_CNT)}</td>
                      </tr>
                      {openId === id && <tr><td colSpan={7}><SendDetail id={id} /></td></tr>}
                    </Fragment>
                  );
                })}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} sizes={[20, 50, 100]} onPage={(p) => sf.go({ page: String(p) })} onSize={(z) => sf.go({ size: String(z), page: "1" })} />
        </section>
      )}
    </>
  );
}

function StatusBadge({ r }: { r: SendRow }) {
  const st = String(r.NOTIFICATION_SEND_STATUS_CD ?? "");
  const why = r.FAILURE_REASON_CD ? label(NOTIFICATION_FAILURE_REASON, r.FAILURE_REASON_CD) : r.SUPPRESS_REASON_CD ? label(NOTIFICATION_SUPPRESS_REASON, r.SUPPRESS_REASON_CD) : "";
  return (
    <>
      <span className={st === "FAILED" ? table.badgeStrong : table.badge}>{label(NOTIFICATION_SEND_STATUS, st)}</span>
      {why && <span className={styles.muted}> {why}</span>}
    </>
  );
}

/** 상세: 같은 발송 키의 시도 행 전부 (대체 발송 포함), 변수 JSON. 완성 본문·수신처는 없음 (IM-477 A) */
function SendDetail({ id }: { id: number }) {
  const reason = useAccessReason();
  const { data, error } = useQuery({ queryKey: ["notificationSend", id, reason?.code], queryFn: () => fetchSend(id, reason!), enabled: reasonReady(reason) });
  if (!data) return (error ? <p className={styles.muted}>{errorText(error)}</p> : <Loading />);
  return (
    <div className={styles.gapTop}>
      <p className={form.small}>발송 키 {s(data.send.SEND_KEY_VAL)} · 업무 참조 {s(data.send.BUSINESS_REF_TYPE_CD)} #{s(data.send.BUSINESS_REF_ID)}</p>
      <table className={table.table}>
        <thead><tr><th className={table.num}>차수</th><th>채널</th><th>템플릿</th><th>상태</th><th>업체 결과</th><th>발송</th><th>결과</th><th className={table.num}>재시도</th></tr></thead>
        <tbody>
          {data.attempts.map((a) => (
            <tr key={String(a.NOTIFICATION_SEND_ID)}>
              <td className={table.num}>{s(a.SEND_ATTEMPT_SN)}{a.FALLBACK_OF_NOTIFICATION_SEND_ID ? " (대체)" : ""}</td>
              <td className={table.nowrap}>{label(NOTIFICATION_CHANNEL, a.NOTIFICATION_CHANNEL_CD)}</td>
              <td className={table.nowrap}>#{s(a.NOTIFICATION_TEMPLATE_ID)} v{s(a.TEMPLATE_VER)}</td>
              <td className={table.nowrap}><StatusBadge r={a} /></td>
              {/* 업체 결과는 코드만: 업체 메시지 원문은 응답에 없다 (NotificationAdminMapper findAttempts, IM-477 A) */}
              <td>{s(a.VENDOR_RESULT_CODE_RAW_VAL)}</td>
              <td className={table.nowrap}>{shortDateTime(a.VENDOR_ACCEPTED_AT)}</td>
              <td className={table.nowrap}>{shortDateTime(a.RESULT_CONFIRMED_AT)}</td>
              <td className={table.num}>{s(a.RETRY_CNT)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className={form.small}>템플릿 변수 (개인정보 없음)</p>
      <JsonView text={data.attempts[0]?.TEMPLATE_VARIABLE_JSON as string | null} />
    </div>
  );
}
