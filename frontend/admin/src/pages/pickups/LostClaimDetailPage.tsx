import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, LOST_CLAIM_OPINION, LOST_CLAIM_STEP } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { fetchLostClaim, textOf, useLostClaimAction, type LostClaim, type LostClaimCall } from "../../lib/lostClaims";
import { can, useMe } from "../../lib/session";
import { ActionButtons } from "./ActionButtons";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Pickups.module.css";

type Kind = "request" | "approve" | "reject" | "object";
const last = (d: LostClaim) => d.steps[d.steps.length - 1];
const DONE: Record<Kind, string> = {
  request: "심사를 요청했습니다. 다른 관리자가 결정합니다.", approve: "승인했습니다. 환불 요청이 만들어졌습니다.",
  reject: "거절했습니다. 적은 글을 고객에게 보냅니다.", object: "고객의 이의를 적었습니다. 심사를 다시 요청해 주세요.",
};

/** 오지 않은 반품 상품의 심사 상세 (태그 트리 16-2). 단추와 막힌 까닭은 서버의 actions대로 */
export function LostClaimDetailPage() {
  const { id = "" } = useParams();
  const { data: me } = useMe();
  const [open, setOpen] = useState<Kind | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error } = useQuery({ queryKey: ["lostClaim", id], queryFn: () => fetchLostClaim(id) });
  const back = <Link to="/lost-claims" className={styles.back}>← 오지 않은 상품 심사</Link>;
  if (!data) return <>{back}<h1 className={styles.title}>오지 않은 상품 심사</h1>{error ? <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "심사할 상품을 찾을 수 없습니다." : errorText(error)}</p> : <Loading />}</>;

  const { item, review } = data, end = last(data)?.reasonCd;
  const by = (cd: string) => [...data.steps].reverse().find((s) => s.reasonCd === cd);
  const asked = by("LOST_CLAIM_REVIEW_REQUESTED"), decided = end === "LOST_CLAIM_APPROVED" || end === "LOST_CLAIM_REJECTED";
  const write = can(me, "DLV_SHIPMENT", "WRITE"), approve = can(me, "DLV_SHIPMENT", "APPROVE");
  return (
    <>
      {back}
      <h1 className={styles.title}>{item.itemNm} <span className={table.badgeStrong}>{end ? label(LOST_CLAIM_STEP, end) : "심사 시작 전"}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {data.steps.some((s) => s.reasonCd === "LOST_CLAIM_OBJECTED") && !decided && <p className={form.alert}>고객이 다시 봐 달라고 했습니다. 앞서 거절한 사람은 이번 결정을 할 수 없습니다.</p>}
      {can(me, "PAY_PAYMENT") && <p><Link to={`/refund-requests?orderNo=${encodeURIComponent(item.orderNo)}`}>이 주문의 환불 요청·처리 결과 확인</Link></p>}
      <div className={styles.grid}>
        <SectionCard title="신청과 회수">
          <InfoList rows={[
            ["주문번호", can(me, "ORD_ORDER") ? <Link key="o" to={`/orders/${item.orderNo}`}>{item.orderNo}</Link> : item.orderNo],
            ["반품 신청", item.claimNo], ["회수", <Link key="p" to={`/pickups/${item.pickupRequestId}`}>#{item.pickupRequestId} (박스와 추적)</Link>],
            ["신청한 수량", `${num(item.requestedQty)}개`], ["창고에 온 수량", `${num(item.arrivedQty)}개`],
            ["택배사가 분실로 인정한 수량", `${num(item.confirmedLostQty ?? 0)}개`], ["심사할 수량", `${num(data.missingQty)}개`],
          ]} />
        </SectionCard>
        <SectionCard title="심사">
          <InfoList rows={[
            ["최종 판단", decided ? label(LOST_CLAIM_STEP, end) : "아직 없음"], ["심사 목표일(회사 기준)", date(review.targetDt)],
            ["요청한 사람", asked && review.requestedAt ? `${asked.adminNm ?? "-"} · ${dateTime(review.requestedAt)}` : "-"],
            ["결정한 사람", decided ? `${last(data).adminNm ?? "-"} · ${dateTime(review.decidedAt)}` : "-"],
            ["걸린 날수", review.days == null ? "-" : `${num(review.days)}일`],
          ]} />
          <ActionButtons id="lost" actions={data.actions} list={[
            ...(write ? [["REQUEST", "심사 요청", () => setOpen("request")] as [string, string, () => void]] : []),
            ...(approve ? [["DECIDE", "승인", () => setOpen("approve")], ["DECIDE", "거절", () => setOpen("reject")]] as [string, string, () => void][] : []),
            ...(write ? [["OBJECT", "고객의 이의 적기", () => setOpen("object")] as [string, string, () => void]] : []),
          ]} />
        </SectionCard>
      </div>
      <section className={styles.block} aria-labelledby="lost-steps">
        <h2 id="lost-steps">지금까지의 단계</h2>
        {data.steps.length === 0 && <p className={form.small}>아직 심사를 요청하지 않았습니다.</p>}
        <ol className={own.steps}>{data.steps.map((s, n) => <li key={n}><StepView s={s} /></li>)}</ol>
      </section>
      {open && <StepDialog key={open} kind={open} id={id} data={data} onClose={() => setOpen(null)} onDone={() => { setNotice(DONE[open]); setOpen(null); }} />}
    </>
  );
}

function StepView({ s }: { s: LostClaim["steps"][number] }) {
  const t = textOf(s), rejected = s.reasonCd === "LOST_CLAIM_REJECTED";
  return (
    <section className={styles.card} aria-label={`${label(LOST_CLAIM_STEP, s.reasonCd)} ${dateTime(s.occurredAt)}`}>
      <InfoList rows={[
        [label(LOST_CLAIM_STEP, s.reasonCd), `${s.adminNm ?? "-"} · ${dateTime(s.occurredAt)}`],
        ...(t.qty != null ? [["수량", `${num(t.qty)}개`] as [string, string]] : []),
        ...(t.opinion ? [["요청한 사람의 의견", label(LOST_CLAIM_OPINION, t.opinion)] as [string, string]] : []),
        ...(t.why ? [[rejected ? "내부 심사 의견 (관리자만)" : s.reasonCd === "LOST_CLAIM_OBJECTED" ? "고객이 말한 내용" : "근거", t.why] as [string, string]] : []),
        ...(t.evidence ? [["확인한 자료", t.evidence] as [string, string]] : []),
        ...(t.customerReason ? [["고객에게 보낸 글", t.customerReason] as [string, string]] : []),
      ]} />
    </section>
  );
}

const TITLE: Record<Kind, string> = { request: "심사 요청", approve: "승인", reject: "거절", object: "고객의 이의 적기" };
const ACTION: Record<Kind, string> = { request: "REQUEST", approve: "DECIDE", reject: "DECIDE", object: "OBJECT" };

function StepDialog({ kind, id, data, onClose, onDone }: { kind: Kind; id: string; data: LostClaim; onClose: () => void; onDone: () => void }) {
  const [a, setA] = useState("");
  const [b, setB] = useState("");
  const [opinion, setOpinion] = useState("");
  // 창을 연 때 본 내용으로 결정한다. 그사이 바뀌었으면 읽고 확인한 뒤에만 다시 보낸다
  const [ver, setVer] = useState(data.item.claimRowVer);
  const m = useLostClaimAction(id, onDone);
  const changed = data.item.claimRowVer !== ver, blocked = data.actions[ACTION[kind]];
  const one = a.trim(), two = b.trim();
  const call: LostClaimCall =
    kind === "request" ? { action: "review-requests", body: { basis: one, evidence: two, opinion, rowVersion: ver } }
    : kind === "approve" ? { action: "approve", body: { reason: one, rowVersion: ver } }
    : kind === "reject" ? { action: "reject", body: { internalOpinion: one, customerReason: two, rowVersion: ver } }
    : { action: "objections", body: { content: one, rowVersion: ver } };
  const ok = !!one && (kind === "approve" || kind === "object" || !!two) && (kind !== "request" || !!opinion) && !changed && blocked === null;
  const seen = [...data.steps].reverse().find((s) => s.reasonCd === "LOST_CLAIM_REVIEW_REQUESTED");
  return (
    <FormDialog id="lost-form" title={TITLE[kind]} okText={TITLE[kind]} ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(call)}>
      {changed && (
        <div className={form.alert} role="alert">
          <p>그사이 다른 관리자가 처리했습니다. 창을 닫고 지금까지의 단계를 읽어 보세요. {blocked}</p>
          {blocked === null && <button type="button" className={styles.toolSmall} onClick={() => setVer(data.item.claimRowVer)}>아래 내용을 확인했고, 이어서 처리하겠습니다</button>}
        </div>
      )}
      <p>{data.item.itemNm} · 오지 않은 수량 <b>{num(data.missingQty)}개</b></p>
      {(kind === "approve" || kind === "reject") && seen && <StepView s={seen} />}
      {kind === "request" && (
        <>
          <MemoField label="판단 근거 (예: 상자 무게가 두 벌과 같음)" value={a} onChange={setA} maxLength={120} />
          <MemoField label="확인한 자료 (예: 저울 사진, 집화 기록)" value={b} onChange={setB} maxLength={80} />
          <fieldset className={form.fieldset}>
            <legend>내 의견</legend>
            {LOST_CLAIM_OPINION.map(([c, t]) => <label key={c} className={form.check}><input type="radio" name="opinion" checked={opinion === c} onChange={() => setOpinion(c)} />{t}</label>)}
          </fieldset>
          <p className={form.small}>결정은 다른 관리자가 합니다.</p>
        </>
      )}
      {kind === "approve" && (
        <>
          <p className={form.notice}>승인하면 바로 환불 요청이 만들어집니다. 재고는 늘지 않습니다.</p>
          <MemoField label="승인한 까닭 (관리자만 봅니다)" value={a} onChange={setA} maxLength={200} />
        </>
      )}
      {kind === "reject" && (
        <>
          <MemoField label="내부 심사 의견 (관리자만 봅니다)" value={a} onChange={setA} maxLength={120} />
          <MemoField label="고객에게 보낼 글" value={b} onChange={setB} maxLength={140} />
          <p className={form.alert}>고객에게 보낼 글은 고객에게 그대로 갑니다. 다른 고객이나 직원의 이름, 내부 판단은 적지 마세요.</p>
        </>
      )}
      {kind === "object" && (
        <>
          <MemoField label="고객이 말한 내용" value={a} onChange={setA} maxLength={200} />
          <p className={form.small}>적으면 심사가 다시 열리고, 앞서 거절한 사람은 결정할 수 없습니다.</p>
        </>
      )}
    </FormDialog>
  );
}
