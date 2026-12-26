import { useState } from "react";
import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { Dialog } from "../../components/ui/Dialog";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { COUPON_EVENT, COUPON_EVENT_REASON, COUPON_ISSUE_ROUTE, COUPON_STATUS, label } from "../../config/codes";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { fetchCouponHistory, fetchMemberCoupons, revokeCoupon, useDiscountAction, type MemberCoupon } from "../../lib/discounts";
import { errorText } from "../../lib/errors";
import { dateTime, daysAgo, num, shortDateTime } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { DiscountTabs } from "./DiscountTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "../../components/ui/FormSections.module.css";

// 회원 쿠폰 (22번, 태그 트리 05 3-6, IM-1407 A): 발급 → 주문 사용 → 취소 → 복원을 쿠폰 한 장의 이력으로 본다.
// 어느 회원이 무엇을 가졌는지는 개인정보라 열람 사유를 고른 뒤에만 읽는다. 이름과 연락처는 없다.
const KEYS = ["memberNo", "policyNo", "statusCd", "issueRouteCd", "from", "to", "page", "size"] as const;
const HEADS = ["발급", "회원번호", "쿠폰", "상태", "발급 경로", "만료", "주문", "처리"];

export function MemberCouponPage() {
  const { data: me } = useMe();
  const reason = useAccessReason();
  const ready = reasonReady(reason);
  // 회원번호나 정책 번호로 찾으면 기간 없이, 둘 다 없으면 최근 30일
  const sf = useSearchForm(KEYS, (p): Partial<Record<(typeof KEYS)[number], string>> => (p.get("memberNo") || p.get("policyNo") || p.get("from") || p.get("to") ? {} : { from: daysAgo(29), to: daysAgo(0) }), ["memberNo", "policyNo"]);
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch, dataUpdatedAt } = useQuery({ queryKey: ["memberCoupons", query.toString(), reason?.code, reason?.desc], queryFn: () => fetchMemberCoupons(query, reason!), enabled: ready, placeholderData: keepPreviousData });
  const [open, setOpen] = useState<{ k: "history" | "revoke"; c: MemberCoupon } | null>(null);
  const [notice, setNotice] = useState("");
  // 창을 연 채 목록을 다시 읽으면 새 행 버전을 쓴다. 조건에서 빠진 쿠폰이면 연 때의 값 그대로(서버가 막음)
  const coupon = open && (data?.items.find((x) => x.memberCouponId === open.c.memberCouponId) ?? open.c);
  const text = (k: "memberNo" | "policyNo", name: string, hint: string) => (
    <label className={form.field}><span>{name}</span><input className={form.control} value={draft[k]} placeholder={hint} autoComplete="off" onChange={(e) => set(k, e.target.value)} /></label>
  );

  return (
    <>
      <div className={`${styles.head} ${styles.pageHead}`}>
        <h1 className={styles.title}>할인·쿠폰</h1>
        <AccessReasonBar />
      </div>
      <DiscountTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="회원 쿠폰 검색">
        <div className={styles.filterRow}>
          {text("memberNo", "회원번호", "M0000000001")}
          {text("policyNo", "정책 번호", "PRM26120007")}
          <SelectField label="상태" value={draft.statusCd} onChange={(v) => set("statusCd", v)} list={COUPON_STATUS} empty="전체" />
          <SelectField label="발급 경로" value={draft.issueRouteCd} onChange={(v) => set("issueRouteCd", v)} list={COUPON_ISSUE_ROUTE} empty="전체" />
          <label className={form.field}>
            <span>발급일 (92일까지)</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={!ready || isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {!ready && <p className={form.small}>열람 사유를 고르면 목록이 보입니다.</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {ready && (data || isLoading) && (
        <section aria-label="회원 쿠폰 결과" aria-busy={isFetching}>
          {data && <p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>장 <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span></p>}
          <div className={table.wrap} tabIndex={0} role="region" aria-label="회원 쿠폰 목록">
            <table className={table.table}>
              <thead><tr>{HEADS.map((h) => <th key={h}>{h}</th>)}</tr></thead>
              <tbody>
                {!data && <LoadingRow cols={HEADS.length} />}
                {data?.items.length === 0 && <tr><td colSpan={HEADS.length} className={table.empty}>조건에 맞는 쿠폰이 없습니다.</td></tr>}
                {data?.items.map((c) => (
                  <tr key={c.memberCouponId}>
                    <td className={table.nowrap}>{shortDateTime(c.issuedAt)}</td>
                    <td className={table.nowrap}>{can(me, "MBR_MEMBER") ? <Link to={`/members/${c.memberNo}`}>{c.memberNo}</Link> : c.memberNo}</td>
                    <td>{c.customerDisplayNm}<div className={styles.muted}><Link to={`/discounts/${c.discountPolicyNo}`}>{c.discountPolicyNo}</Link></div></td>
                    <td className={table.nowrap}><span className={c.couponStatusCd === "AVAILABLE" ? table.badgeStrong : table.badge}>{label(COUPON_STATUS, c.couponStatusCd)}</span></td>
                    <td className={table.nowrap}>{label(COUPON_ISSUE_ROUTE, c.issueRouteCd)}</td>
                    <td className={table.nowrap}>{shortDateTime(c.expiresAt)}</td>
                    <td className={table.nowrap}>{!c.orderNo ? "-" : can(me, "ORD_ORDER") ? <Link to={`/orders/${c.orderNo}`}>{c.orderNo}</Link> : c.orderNo}</td>
                    <td className={table.nowrap}>
                      <div className={own.acts}>
                      <button type="button" className={styles.toolSmall} aria-label={`쿠폰 ${c.memberCouponId} 이력`} onClick={() => setOpen({ k: "history", c })}>이력</button>
                      {can(me, "PRM_MEMBER_COUPON", "APPROVE") && c.couponStatusCd === "AVAILABLE" && <button type="button" className={styles.toolSmall} aria-label={`쿠폰 ${c.memberCouponId} 거두기`} onClick={() => setOpen({ k: "revoke", c })}>거두기</button>}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(x) => go({ page: String(x) })} onSize={(s) => go({ size: String(s), page: "" })} />}
        </section>
      )}
      {open?.k === "history" && <HistoryDialog c={coupon!} onClose={() => setOpen(null)} />}
      {open?.k === "revoke" && <RevokeDialog c={coupon!} onClose={() => setOpen(null)} onDone={() => { setNotice(`쿠폰 ${coupon!.memberCouponId}을(를) 거뒀습니다.`); setOpen(null); }} />}
    </>
  );
}

const Summary = ({ c }: { c: MemberCoupon }) => <InfoList rows={[["쿠폰", `${c.memberCouponId} · ${c.customerDisplayNm}`], ["회원번호", c.memberNo], ["발급", `${dateTime(c.issuedAt)} · ${label(COUPON_ISSUE_ROUTE, c.issueRouteCd)}`], ["만료", dateTime(c.expiresAt)]]} />;

function HistoryDialog({ c, onClose }: { c: MemberCoupon; onClose: () => void }) {
  const reason = useAccessReason()!;   // 사유를 고른 뒤에만 이 창을 열 수 있다
  const { data, error } = useQuery({ queryKey: ["couponHistory", c.memberCouponId, reason.code, reason.desc], queryFn: () => fetchCouponHistory(c.memberCouponId, reason) });
  return (
    <Dialog title="쿠폰 이력" open onClose={onClose} wide>
      <Summary c={c} />
      {error ? <p className={form.alert} role="alert">{errorText(error)}</p> : !data ? <Loading /> : (
        <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="쿠폰 이력">
          <table className={table.table}>
            <thead><tr><th>일시</th><th>한 일</th><th>상태</th><th>주문</th><th>까닭</th></tr></thead>
            <tbody>
              {data.map((h) => (
                <tr key={h.afterMemberCouponRowVer}>
                  <td className={table.nowrap}>{dateTime(h.occurredAt)}</td>
                  <td className={table.nowrap}>{label(COUPON_EVENT, h.couponEventTypeCd)}</td>
                  <td className={table.nowrap}>{h.beforeStatusCd && h.beforeStatusCd !== h.afterStatusCd && `${label(COUPON_STATUS, h.beforeStatusCd)} → `}{label(COUPON_STATUS, h.afterStatusCd)}</td>
                  <td className={table.nowrap}>{h.orderNo ?? "-"}</td>
                  <td>{[h.couponEventReasonCd && label(COUPON_EVENT_REASON, h.couponEventReasonCd), h.eventDetailDesc, h.processedByAdminNm].filter(Boolean).join(" · ") || "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Dialog>
  );
}

function RevokeDialog({ c, onClose, onDone }: { c: MemberCoupon; onClose: () => void; onDone: () => void }) {
  const [why, setWhy] = useState("");
  const m = useDiscountAction(() => revokeCoupon(c.memberCouponId, c.rowVer, why), onDone);
  return (
    <FormDialog id="coupon-revoke" title="쿠폰 거두기" okText="되돌릴 수 없게 거두기" ok={why.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Summary c={c} />
      <p className={form.alert}>고객이 이 쿠폰을 쓸 수 없게 됩니다. 되돌릴 수 없습니다.</p>
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={334} />
    </FormDialog>
  );
}
