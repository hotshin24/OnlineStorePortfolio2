import { useState, type ReactNode } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import {
  ACCIDENT_CLOSE_REASON, ACCIDENT_DECISION, ACCIDENT_DETECTION, ACCIDENT_EVENT, ACCIDENT_KIND, ACCIDENT_METHOD, ACCIDENT_STATUS, ACCIDENT_TYPE, APPROVAL_TYPE, label, PICKUP_WAYBILL_STATUS, WAREHOUSE, WAYBILL_STATUS,
} from "../../config/codes";
import { accidentItemName, accidentPath, approvalPath, fetchAccident, fetchAccidentAdmins, historyRequest, historyText, isKind, isLinked, type Accident, type AccidentActions, type AccidentKind } from "../../lib/accidents";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { AcceptDialog, ChangeClaimDialog, ClaimDialog, CloseDialog, DecisionDialog, EditDialog, LinkDialog, ObjectionDialog, ReceiveDialog, RepaymentDialog, StampDialog, SupplementDialog, TypeDialog, type Stamp } from "./AccidentDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Accidents.module.css";

// 배송 사고 상세 (13번, 태그 트리 05 2-2). 단추는 (DLV_SHIPMENT, WRITE)일 때만 보이고, 켤지와 막힌 까닭은 서버의 actions대로다. 저장할 때 서버가 다시 검사한다.
// 승인이 드는 처리(청구액 낮추기, 덜 받고 끝내기, 다시 청구, 배상금 돌려주기)는 요청만 보내고 사고는 그대로 둔다. 결정은 "사고 승인" 탭에서 다른 관리자가 한다 (사고승인-1 B).
type Open = "edit" | "type" | "link" | "accept" | "claim" | "supplementRequest" | "close" | "decide" | "correct" | "object" | "receive" | "changeClaim" | "repay" | Stamp;
type Act = [name: string, text: string, open: Open];

function Buttons({ id, actions, list, onOpen }: { id: string; actions: AccidentActions; list: Act[]; onOpen: (o: Open) => void }) {
  const known = list.filter(([n]) => actions[n] !== undefined);
  const blocked = known.filter(([n]) => actions[n] !== null);
  if (known.length === 0) return null;
  return (
    <div className={own.acts}>
      <div className={styles.rowTools}>
        {known.map(([n, text, o]) => (
          <button key={n} type="button" className={styles.toolSmall} disabled={actions[n] !== null} aria-describedby={actions[n] !== null ? `${id}-${n}` : undefined} onClick={() => onOpen(o)}>{text}</button>
        ))}
      </div>
      {blocked.length > 0 && <ul className={own.why}>{blocked.map(([n, text]) => <li key={n} id={`${id}-${n}`}>{text}: {actions[n]}</li>)}</ul>}
    </div>
  );
}

/** 같은 박스의 다른 사고. 등록 창도 함께 쓴다 */
export function PastAccidents({ kind, list }: { kind: AccidentKind; list: Accident[] }) {
  if (list.length === 0) return <p className={styles.muted}>같은 박스의 다른 사고가 없습니다.</p>;
  return (
    <div className={table.wrap} tabIndex={0} role="region" aria-label="같은 박스의 다른 사고 표">
      <table className={table.table}>
        <thead><tr><th>사고</th><th>유형</th><th>상태</th><th>발견</th><th className={table.num}>청구액</th><th className={table.num}>받은 금액</th></tr></thead>
        <tbody>
          {list.map((a) => (
            <tr key={a.accidentId}>
              <td className={table.nowrap}><Link to={accidentPath(kind, a.accidentId)}>#{a.accidentId}</Link></td>
              <td className={table.nowrap}>{label(ACCIDENT_TYPE, a.accidentTypeCd)}</td>
              <td className={table.nowrap}>{label(ACCIDENT_STATUS, a.accidentStatusCd)}</td>
              <td className={table.nowrap}>{date(a.detectedAt)}</td>
              <td className={table.num}>{won(a.compensationClaimAmt)}</td>
              <td className={table.num}>{won(a.compensationReceivedAmt)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** 다른 사고로 옮겨 가면 앞 사고의 창과 알림이 남지 않게 새로 그린다 */
export function AccidentDetailPage() {
  const { kind, id = "" } = useParams();
  if (!isKind(kind)) return <p className={form.alert} role="alert">없는 주소입니다.</p>;
  return <Detail key={`${kind}-${id}`} kind={kind} id={id} />;
}

function Detail({ kind, id }: { kind: AccidentKind; id: string }) {
  const { data: me } = useMe();
  const [open, setOpen] = useState<Open | null>(null);
  const [notice, setNotice] = useState<{ text: string; requestId?: number }>({ text: "" });
  const { data, error } = useQuery({ queryKey: ["accident", kind, id], queryFn: () => fetchAccident(kind, id) });
  const { data: admins } = useQuery({ queryKey: ["accidentAdmins"], queryFn: () => fetchAccidentAdmins(kind), staleTime: 300_000 });
  const head = (title: string, badge?: ReactNode) => (
    <>
      <Link to={`/delivery-accidents${kind === "pickup" ? "?kind=pickup" : ""}`} className={styles.back}>← 배송 사고 목록</Link>
      <div className={`${styles.head} ${styles.pageHead}`}><h1 className={styles.title}>{title} {badge}</h1></div>
    </>
  );
  if (error && !data)
    return <>{head(`배송 사고 #${id}`)}<p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "사고를 찾을 수 없습니다." : isApiError(error) && error.code === "ADMIN_SCOPE_DENIED" ? "담당 창고의 사고가 아닙니다." : errorText(error)}</p></>;
  if (!data) return <>{head(`배송 사고 #${id}`)}<Loading /></>;

  const { accident: a, box, lines, actions } = data;
  const adminName = (n: unknown) => String(admins?.find((x) => x.ADMIN_USER_ID === n)?.ADMIN_NM ?? `관리자 #${String(n)}`);
  const write = can(me, "DLV_SHIPMENT", "WRITE");
  const closed = a.accidentStatusCd === "CLOSED", waiting = data.approvals?.pending;
  const buttons = (key: string, list: Act[]) => write && <Buttons id={key} actions={actions} list={list} onOpen={setOpen} />;
  // 이미 지난 단계의 단추는 두지 않는다 (순서는 ACCIDENT_STATUS와 같음)
  const steps: Act[] = [["NOTIFY", "택배사 통지", "notification"], ["ACCEPTED", "접수 확인", "accept"], ["CLAIM", "배상 청구", "claim"], ["DECIDE", "택배사 결정", "decide"]];
  const p = {
    kind, detail: data, onClose: () => setOpen(null),
    onDone: (text: string, requestId?: number) => {
      setNotice({ text, requestId });
      setOpen(null);
    },
  };
  return (
    <>
      {head(`배송 사고 · ${label(ACCIDENT_TYPE, a.accidentTypeCd)}`, <span className={table.badgeStrong}>{label(ACCIDENT_STATUS, a.accidentStatusCd)}</span>)}
      {notice.text && <p className={form.notice} role="status">{notice.text} {notice.requestId && <Link to={approvalPath(notice.requestId)}>사고 승인에서 보기</Link>}</p>}
      {error && <p className={form.alert} role="alert">최신 값을 다시 읽지 못했습니다. {errorText(error)}</p>}
      {!write && <p className={form.small}>배송 처리 권한(쓰기)이 없어 보기만 합니다.</p>}

      <SectionCard title="진행">
        <ol className={own.steps}>
          {ACCIDENT_STATUS.map(([cd, text], n) => <li key={cd} aria-current={cd === a.accidentStatusCd ? "step" : undefined}>{n + 1}. {text}</li>)}
        </ol>
        {buttons("step", [...steps.slice(Math.max(0, ACCIDENT_STATUS.findIndex(([cd]) => cd === a.accidentStatusCd))), ["CLOSE", "끝내기", "close"]])}
        {waiting && <p className={waiting.stale ? form.alert : form.notice} role="note">
          {label(APPROVAL_TYPE, waiting.typeCd)} 승인을 기다리고 있습니다. 합의 금액 {won(waiting.agreedAmt)}, {waiting.requestedByNm ?? "관리자"} {dateTime(waiting.requestedAt)} 요청. {waiting.stale && "그 뒤에 사고가 바뀌어 승인할 수 없습니다. 다시 요청해야 합니다. "}
          <Link to={approvalPath(waiting.approvalRequestId)}>요청 보기</Link>
        </p>}
        {!closed && <p className={form.small}>청구액을 낮추거나 청구한 금액보다 덜 받고 끝내려면 다른 관리자의 승인이 필요합니다.</p>}
        {closed && write && (a.compensationReceivedAmt ?? 0) > 0 && <div className={own.acts}><button type="button" className={styles.toolSmall} onClick={() => setOpen("repay")}>되찾은 상품: 배상금 돌려주기 요청</button></div>}
      </SectionCard>

      <div className={`${styles.grid} ${styles.gapTop}`}>
        <SectionCard title="사고">
          <InfoList rows={[
            ["구분", label(ACCIDENT_KIND, kind)],
            ["송장번호", kind === "shipment" && box.trackingNo ? <Link to={`/shipments?trackingNo=${encodeURIComponent(box.trackingNo)}`}>{box.trackingNo}</Link> : box.trackingNo ?? "-"],
            ["박스 상태", label(kind === "shipment" ? WAYBILL_STATUS : PICKUP_WAYBILL_STATUS, box.statusCd)], ["창고", label(WAREHOUSE, String(box.warehouseId))],
            ["발견 방법", label(ACCIDENT_DETECTION, a.detectionMethodCd)], ["발견 일시", dateTime(a.detectedAt)], ["내용", a.accidentCn ?? "-"],
            ["담당", a.responsibleAdminNm ?? "담당 없음"], ["다음 확인", dateTime(a.nextFollowupAt)],
            ...(closed ? [["종결 까닭", label(ACCIDENT_CLOSE_REASON, a.accidentCloseReasonCd)] as [string, ReactNode]] : []),
          ]} />
          {buttons("info", [["EDIT", "담당·일정 고치기", "edit"], ["CHANGE_TYPE", "유형 바꾸기", "type"]])}
        </SectionCard>
        <SectionCard title="기한">
          <InfoList rows={[
            ["세기 시작한 날", date(a.deadlineBaseDt)], ["택배사 통지 기한", `${date(a.courierNoticeDeadlineDt)}${a.courierNotifiedAt ? ` (${date(a.courierNotifiedAt)} 통지함)` : ""}`],
            ["서류 보완 기한", date(a.supplementDueDt)], ["배상 기한", date(a.compensationDueDt)], ["책임 소멸일", date(a.liabilityExpiryDt)],
          ]} />
          {!a.deadlineBaseDt && <p className={form.small}>기한을 세기 시작할 날을 아직 몰라 비어 있습니다.</p>}
          <p className={form.small}>기한을 세는 기간은 택배사 계약으로 확인한 값이 아니라 가정입니다.</p>
        </SectionCard>
      </div>

      <section className={`${styles.block} ${styles.gapTop}`} aria-labelledby="accident-items">
        <h2 id="accident-items">박스의 상품</h2>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="박스의 상품 표">
          <table className={table.table}>
            <thead><tr><th>상품</th><th>주문번호</th><th className={table.num}>담은 수량</th><th className={table.num}>택배사 분실</th><th className={table.num}>택배사 훼손</th><th>이 사고에 이음</th></tr></thead>
            <tbody>
              {lines.length === 0 && <tr><td colSpan={6} className={table.empty}>박스의 상품이 없습니다.</td></tr>}
              {lines.map((l) => (
                <tr key={l.requestItemId}>
                  <td className={own.item}>{accidentItemName(l)}</td>
                  <td className={table.nowrap}>{l.orderNo ? (can(me, "ORD_ORDER") ? <Link to={`/orders/${l.orderNo}`}>{l.orderNo}</Link> : l.orderNo) : "-"}</td>
                  <td className={table.num}>{num(l.qty)}</td>
                  <td className={table.num}>{num(l.lostQty)}</td>
                  <td className={table.num}>{num(l.damagedQty)}</td>
                  <td>{isLinked(l, a.accidentId) ? "이음" : "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {buttons("items", [["LINK_ITEMS", "상품 잇기", "link"]])}
      </section>

      <div className={`${styles.grid} ${styles.gapTop}`}>
        <SectionCard title="청구와 서류">
          <InfoList rows={[
            ["택배사 접수 번호", a.courierCaseNo ?? "-"], ["신고 가액", won(box.declaredValueAmt)], ["청구할 수 있는 금액", won(data.remainingLimitAmt)],
            ["청구액", won(a.compensationClaimAmt)], ["청구 일시", dateTime(a.compensationClaimedAt)], ["받을 방법", label(ACCIDENT_METHOD, a.expectedCompensationMethodCd)],
            ["손해 서류 제출", dateTime(a.proofSubmittedAt)], ["서류 보완 요청", dateTime(a.supplementRequestedAt)], ["서류 보완 제출", dateTime(a.supplementSubmittedAt)],
          ]} />
          {a.compensationClaimedAt && buttons("claim", [["CHANGE_CLAIM", "청구액 고치기", "changeClaim"]])}
          {buttons("proof", [["PROOF", "서류 제출", "proof"], ["SUPPLEMENT_REQUEST", "보완 요청 받음", "supplementRequest"], ["SUPPLEMENT_SUBMIT", "보완 제출", "supplement"]])}
        </SectionCard>
        <SectionCard title="결정과 받은 금액">
          {a.compensationDecisionCd ? (
            <InfoList rows={[
              ["결정", label(ACCIDENT_DECISION, a.compensationDecisionCd)], ["결정 일시", dateTime(a.compensationDecidedAt)], ["승인액", won(a.compensationApprovedAmt)],
              ["아직 받지 못한 금액", won((a.compensationApprovedAmt ?? 0) - (a.compensationReceivedAmt ?? 0))],
              ["거절 까닭", a.compensationRejectionReasonCn ?? "-"], ["이의 제기", dateTime(a.objectionAt)], ["받은 금액 (누계)", won(a.compensationReceivedAmt)], ["받은 것을 확인한 때", dateTime(a.compensationReceivedAt)],
            ]} />
          ) : <p className={styles.muted}>아직 택배사의 결정이 없습니다.</p>}
          {a.compensationDecisionCd && buttons("decision", [["CORRECT_DECISION", "결정 고치기", "correct"], ["OBJECT", "이의 제기", "object"], ["RECEIVE", "받은 금액", "receive"]])}
          {!!data.pickupRequestIds?.length && <p className={form.small}>이 박스의 회수: {data.pickupRequestIds.map((n) => <Link key={n} to={`/pickups/${n}`}>#{n} </Link>)}</p>}
        </SectionCard>
      </div>

      <section className={`${styles.block} ${styles.gapTop}`} aria-labelledby="accident-past">
        <h2 id="accident-past">같은 박스의 다른 사고</h2>
        <PastAccidents kind={kind} list={data.pastAccidents} />
      </section>

      <section className={`${styles.block} ${styles.gapTop}`} aria-labelledby="accident-history">
        <h2 id="accident-history">상태 이력</h2>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="상태 이력 표">
          <table className={table.table}>
            <thead><tr><th>일시</th><th>상태</th><th>까닭</th><th>처리</th></tr></thead>
            <tbody>
              {data.history.map((h, n) => (
                <tr key={n}>
                  <td className={table.nowrap}>{dateTime(h.CHANGED_AT)}</td>
                  <td>{h.BEFORE_STATUS_CD ? `${label(ACCIDENT_STATUS, h.BEFORE_STATUS_CD)} → ` : ""}{label(ACCIDENT_STATUS, h.AFTER_STATUS_CD)}</td>
                  <td>{[h.STATUS_CHANGE_REASON_CD && label([...ACCIDENT_CLOSE_REASON, ...ACCIDENT_EVENT], h.STATUS_CHANGE_REASON_CD), historyText(h.STATUS_CHANGE_REASON_CN, won, dateTime, adminName)].filter(Boolean).join(" · ") || "-"} {historyRequest(h.STATUS_CHANGE_REASON_CN) && <Link to={approvalPath(historyRequest(h.STATUS_CHANGE_REASON_CN)!)}>요청 보기</Link>}</td>
                  <td className={table.nowrap}>{h.CREATED_BY_TYPE_CD === "ADMIN" ? String(h.CREATED_BY_ADMIN_NM ?? "관리자") : "자동"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {open === "edit" && <EditDialog {...p} />}
      {open === "type" && <TypeDialog {...p} />}
      {open === "link" && <LinkDialog {...p} />}
      {open === "accept" && <AcceptDialog {...p} />}
      {open === "claim" && <ClaimDialog {...p} />}
      {open === "supplementRequest" && <SupplementDialog {...p} />}
      {open === "close" && <CloseDialog {...p} />}
      {(open === "decide" || open === "correct") && <DecisionDialog {...p} correct={open === "correct"} />}
      {open === "changeClaim" && <ChangeClaimDialog {...p} />}
      {open === "repay" && <RepaymentDialog {...p} />}
      {open === "object" && <ObjectionDialog {...p} />}
      {open === "receive" && <ReceiveDialog {...p} />}
      {(open === "notification" || open === "proof" || open === "supplement") && <StampDialog {...p} step={open} />}
    </>
  );
}
