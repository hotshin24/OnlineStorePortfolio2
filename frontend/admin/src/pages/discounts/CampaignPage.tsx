import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { CAMPAIGN_COST_BASIS, CAMPAIGN_STATUS, CAMPAIGN_TYPE, DISCOUNT_STATUS, label } from "../../config/codes";
import { assignCampaign, campaignForm, campaignReady, EMPTY_CAMPAIGN, fetchCampaign, fetchCampaignAdmins, fetchCampaignList, fetchPolicy, saveCampaign, setCampaignStatus, useCampaignAction, type Campaign, type CampaignDetail, type CampaignForm, type CampaignPolicy } from "../../lib/discounts";
import { errorText } from "../../lib/errors";
import { dateTime, num, shortDateTime, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { DiscountTabs } from "./DiscountTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import split from "../../components/ui/Split.module.css";
import table from "../../components/ui/Table.module.css";

// 캠페인 (22번, 태그 트리 05 3-7, PM-170 A, 서버 20번): 목록 + 상세. 비용의 합과 "초과"의 판정은 서버 값이고, 넘어도 저장을 막지 않는다.
type Open = { k: "new" | "edit" | "add" } | { k: "status"; to: "CONFIRMED" | "CLOSED" | "CANCELED" } | { k: "remove"; p: CampaignPolicy } | null;
const NEXT = { CONFIRMED: ["확정", "확정했습니다."], CLOSED: ["종료", "종료했습니다."], CANCELED: ["취소하기", "취소했습니다."] } as const;

export function CampaignPage() {
  const { data: me } = useMe();
  const write = can(me, "PRM_DISCOUNT_POLICY", "WRITE");
  const [q, setQ] = useSearchParams();
  const no = q.get("no") ?? "", status = q.get("status") ?? "";
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["campaigns", status], queryFn: () => fetchCampaignList(new URLSearchParams(status ? { status } : {})) });
  const one = useQuery({ queryKey: ["campaign", no], queryFn: () => fetchCampaign(no), enabled: no !== "" });
  const set = (k: string, v: string) => { const n = new URLSearchParams(q); if (v) n.set(k, v); else n.delete(k); setQ(n); };
  const d = one.data;
  const done = (text: string, r?: CampaignDetail) => { setNotice(text); setOpen(null); if (r) set("no", r.campaign.campaignNo); };
  return (
    <>
      <div className={styles.countRow}>
        <h1 className={styles.title}>할인·쿠폰</h1>
        {write && <button type="button" className={styles.search} onClick={() => setOpen({ k: "new" })}>캠페인 등록</button>}
      </div>
      <DiscountTabs />
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <div className={split.grid}>
        <section aria-label="캠페인 목록">
          <SelectField label="상태" value={status} onChange={(v) => set("status", v)} list={CAMPAIGN_STATUS} empty="전체" />
          <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="캠페인">
            <table className={table.table}>
              <thead><tr><th>번호와 이름</th><th>유형</th><th>기간</th><th>상태</th></tr></thead>
              <tbody>
                {list.isPending && <LoadingRow cols={4} />}
                {list.isError && <tr><td colSpan={4} className={table.empty}>{errorText(list.error)}</td></tr>}
                {list.data?.length === 0 && <tr><td colSpan={4} className={table.empty}>조건에 맞는 캠페인이 없습니다.</td></tr>}
                {list.data?.map((c) => (
                  <tr key={c.campaignNo} className={c.campaignNo === no ? split.selected : undefined}>
                    <td><button type="button" className={form.textLink} aria-current={c.campaignNo === no ? "true" : undefined} onClick={() => { setNotice(""); set("no", c.campaignNo); }}>{c.campaignNm}</button><div className={styles.muted}>{c.campaignNo}</div></td>
                    <td className={table.nowrap}>{label(CAMPAIGN_TYPE, c.campaignTypeCd)}</td>
                    <td className={table.nowrap}>{shortDateTime(c.campaignStartAt)}<div className={styles.muted}>~ {shortDateTime(c.campaignEndAt)}</div></td>
                    <td className={table.nowrap}><span className={table.badge}>{label(CAMPAIGN_STATUS, c.campaignStatusCd)}</span></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
        <section className={split.detail} aria-label="캠페인 상세">
          {!no ? <p className={styles.muted}>목록에서 캠페인을 고르세요.</p> : !d ? (one.isError ? <p className={form.alert} role="alert">{errorText(one.error)}</p> : <Loading />) : <Detail d={d} write={write} onOpen={setOpen} />}
        </section>
      </div>
      {open?.k === "new" && <CampaignDialog onClose={() => setOpen(null)} onDone={(r) => done("등록했습니다.", r)} />}
      {d && open?.k === "edit" && <CampaignDialog c={d.campaign} onClose={() => setOpen(null)} onDone={() => done("고쳤습니다.")} />}
      {d && open?.k === "status" && <StatusDialog c={d.campaign} to={open.to} onClose={() => setOpen(null)} onDone={() => done(NEXT[open.to][1])} />}
      {d && open?.k === "add" && <AddDialog c={d.campaign} onClose={() => setOpen(null)} onDone={() => done("할인을 묶었습니다.")} />}
      {d && open?.k === "remove" && <RemoveDialog p={open.p} onClose={() => setOpen(null)} onDone={() => done("캠페인에서 뺐습니다. 할인은 그대로입니다.")} />}
    </>
  );
}

function Detail({ d, write, onOpen }: { d: CampaignDetail; write: boolean; onOpen: (o: Open) => void }) {
  const c = d.campaign, v = d.compared, alive = c.campaignStatusCd === "PLANNING" || c.campaignStatusCd === "CONFIRMED";
  const btn = (text: string, o: Open) => write && <button type="button" className={styles.toolSmall} onClick={() => onOpen(o)}>{text}</button>;
  return (
    <>
      <h2 className={styles.title}>{c.campaignNm} <span className={table.badge}>{label(CAMPAIGN_STATUS, c.campaignStatusCd)}</span></h2>
      <SectionCard title="기본" tools={<>{c.campaignStatusCd !== "CANCELED" && btn(c.campaignStatusCd === "CLOSED" ? "결과 요약 쓰기" : "고치기", { k: "edit" })}{c.campaignStatusCd === "PLANNING" && btn("확정", { k: "status", to: "CONFIRMED" })}{c.campaignStatusCd === "CONFIRMED" && btn("종료", { k: "status", to: "CLOSED" })}{alive && btn("취소", { k: "status", to: "CANCELED" })}</>}>
        <InfoList rows={[
          ["번호", c.campaignNo], ["유형", label(CAMPAIGN_TYPE, c.campaignTypeCd)], ["기간", `${dateTime(c.campaignStartAt)} ~ ${dateTime(c.campaignEndAt)}`], ["담당", c.responsibleAdminNm ?? "정하지 않음"], ["목표", c.campaignGoalDesc ?? "없음"], ["대상 고객", c.targetCustomerDesc ?? "없음"],
          ["목표 매출", c.targetSalesAmt === null ? "정하지 않음" : won(c.targetSalesAmt)], ["목표 신규 가입", c.targetNewMemberCnt === null ? "정하지 않음" : `${num(c.targetNewMemberCnt)}명`], ["광고비 예산", c.advertisingBudgetAmt === null ? "정하지 않음" : won(c.advertisingBudgetAmt)], ["광고 주소의 캠페인 값", c.utmCampaignVal ?? "없음"],
          ...(c.resultSummaryDesc ? [["결과 요약", c.resultSummaryDesc] as [string, string]] : []), ...(c.cancelReasonDesc ? [["취소한 까닭", c.cancelReasonDesc] as [string, string]] : []),
        ]} />
      </SectionCard>
      <SectionCard title="할인 예산 비교">
        <InfoList rows={[
          ["계획한 할인 예산", c.discountBudgetAmt === null ? "정하지 않음" : won(c.discountBudgetAmt)],
          ["묶인 할인의 합", <>{won(v.totalAmt)}{v.uncappedCnt > 0 && ` + 상한 없는 할인 ${num(v.uncappedCnt)}개`} {v.verdictCd === "EXCEEDED" && <span className={table.badgeStrong}>초과</span>}</>],
          ["판정", v.verdictCd === "EXCEEDED" ? "계획한 예산을 넘었습니다. 저장이나 할인을 막지는 않습니다." : v.verdictCd === "UNKNOWN" ? "상한 없는 할인이 있어 넘는지 알 수 없습니다." : v.verdictCd === "WITHIN" ? "예산 안입니다." : "할인 예산을 정하지 않아 견주지 않습니다."],
          ["합의 내용", `정책의 예산 ${won(v.budgetSumAmt)} · 계산한 최대 비용 ${won(v.computedSumAmt)} · 중지하기 전에 쓴 금액 ${won(v.stoppedUsedSumAmt)}`],
        ]} />
      </SectionCard>
      <SectionCard title="묶인 할인" tools={alive && btn("할인 묶기", { k: "add" })}>
        {d.policies.length === 0 ? <p className={styles.muted}>묶인 할인이 없습니다.</p> : (
          <div className={table.wrap} tabIndex={0} role="region" aria-label="묶인 할인">
            <table className={table.table}>
              <thead><tr><th>할인</th><th>상태</th><th>비용</th>{write && <th>빼기</th>}</tr></thead>
              <tbody>{d.policies.map((p) => (
                <tr key={p.discountPolicyNo}>
                  <td><Link to={`/discounts/${p.discountPolicyNo}`}>{p.managementNm}</Link><div className={styles.muted}>{p.discountPolicyNo}</div></td>
                  <td className={table.nowrap}>{label(DISCOUNT_STATUS, p.displayStatusCd)}</td>
                  <td>{p.costAmt === null ? "계산할 수 없음" : won(p.costAmt)}<div className={styles.muted}>{label(CAMPAIGN_COST_BASIS, p.costBasisCd)}</div></td>
                  {write && <td><button type="button" className={styles.toolSmall} aria-label={`${p.managementNm} 빼기`} onClick={() => onOpen({ k: "remove", p })}>빼기</button></td>}
                </tr>
              ))}</tbody>
            </table>
          </div>
        )}
      </SectionCard>
    </>
  );
}

const FIELD_NAME: Record<keyof CampaignForm, string> = { name: "이름", typeCd: "유형", startAt: "시작", endAt: "종료", discountBudgetAmt: "할인 예산", advertisingBudgetAmt: "광고비 예산", targetSalesAmt: "목표 매출", targetNewMemberCnt: "목표 신규 가입", goal: "목표", targetCustomer: "대상 고객", utmCampaign: "광고 주소의 캠페인 값", responsible: "담당", resultSummary: "결과 요약" };

/** 등록과 고치기. 끝난 캠페인은 결과 요약만 고친다(계획을 고치면 견줄 기준이 바뀜) */
function CampaignDialog({ c, onClose, onDone }: { c?: Campaign; onClose: () => void; onDone: (r: CampaignDetail) => void }) {
  const [seen, setSeen] = useState(c);
  const [f, setF] = useState<CampaignForm>(() => (c ? campaignForm(c) : EMPTY_CAMPAIGN));
  const admins = useQuery({ queryKey: ["campaignAdmins"], queryFn: fetchCampaignAdmins, staleTime: 60_000 });
  const people = (admins.data ?? []).map((a): [string, string] => [String(a.adminUserId), a.adminNm]);
  if (f.responsible && !people.some(([id]) => id === f.responsible)) people.unshift([f.responsible, c?.responsibleAdminNm ?? "지금 담당"]);
  const m = useCampaignAction(() => saveCampaign(c ?? null, seen?.rowVer ?? 0, f), onDone);
  const stale = !!c && c.rowVer !== seen?.rowVer;
  const before = seen && campaignForm(seen), latest = c && campaignForm(c);
  const diff = stale && before && latest ? (Object.keys(FIELD_NAME) as (keyof CampaignForm)[]).filter((k) => before[k] !== latest[k]).map((k) => FIELD_NAME[k]) : [];
  const closed = c?.campaignStatusCd === "CLOSED";
  const set = (k: keyof CampaignForm) => (v: string) => setF((o) => ({ ...o, [k]: v }));
  const input = (k: keyof CampaignForm, text: string, o: { type?: string; maxLength?: number; number?: boolean } = {}) => (
    <label className={form.field}><span>{text}</span><input type={o.type ?? "text"} className={form.control} value={f[k]} maxLength={o.maxLength} inputMode={o.number ? "numeric" : undefined} autoComplete="off" onChange={(e) => set(k)(e.target.value)} /></label>
  );
  return (
    <FormDialog id="campaign" title={!c ? "캠페인 등록" : closed ? "결과 요약 쓰기" : "캠페인 고치기"} okText={c ? "저장" : "등록"} ok={!stale && campaignReady(f)} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)} wide>
      {stale && (
        <div className={form.alert} role="alert">
          <p>다른 관리자가 먼저 고쳤습니다. {diff.length > 0 ? `달라진 칸: ${diff.join(", ")}.` : "이 창의 칸은 달라지지 않았습니다."}</p>
          <button type="button" className={styles.toolSmall} onClick={() => setSeen(c)}>확인했고, 내가 쓴 값으로 저장하겠습니다</button>
        </div>
      )}
      {!closed && (
        <>
          {input("name", "이름 (필수, 고객에게 보이지 않음)", { maxLength: 100 })}
          <SelectField label="유형 (필수)" value={f.typeCd} onChange={set("typeCd")} list={CAMPAIGN_TYPE} empty="고르세요" />
          <SelectField label="담당" value={f.responsible} onChange={set("responsible")} list={people} empty="정하지 않음" />
          <div className={styles.pair}>{input("startAt", "시작 (필수)", { type: "datetime-local" })}{input("endAt", "종료 (필수)", { type: "datetime-local" })}</div>
          <div className={styles.pair}>{input("discountBudgetAmt", "할인 예산", { number: true, maxLength: 20 })}{input("advertisingBudgetAmt", "광고비 예산", { number: true, maxLength: 20 })}</div>
          <div className={styles.pair}>{input("targetSalesAmt", "목표 매출", { number: true, maxLength: 20 })}{input("targetNewMemberCnt", "목표 신규 가입 (명)", { number: true, maxLength: 10 })}</div>
          <MemoField label="목표" value={f.goal} onChange={set("goal")} maxLength={334} />
          <MemoField label="대상 고객" value={f.targetCustomer} onChange={set("targetCustomer")} maxLength={334} />
          {input("utmCampaign", "광고 주소의 캠페인 값 (영어 소문자, 숫자, _ . -)", { maxLength: 200 })}
          <p className={form.small}>할인 예산은 견주는 데만 씁니다. 넘어도 할인을 막지 않습니다.</p>
        </>
      )}
      {(closed || c?.campaignStatusCd === "CONFIRMED") && <MemoField label="결과 요약" value={f.resultSummary} onChange={set("resultSummary")} maxLength={667} />}
    </FormDialog>
  );
}

function StatusDialog({ c, to, onClose, onDone }: { c: Campaign; to: "CONFIRMED" | "CLOSED" | "CANCELED"; onClose: () => void; onDone: () => void }) {
  const [reason, setReason] = useState("");
  const m = useCampaignAction(() => setCampaignStatus(c.campaignNo, c.rowVer, to, reason), onDone);
  return (
    <FormDialog id="campaign-status" title={`캠페인 ${NEXT[to][0].replace("하기", "")}`} okText={NEXT[to][0]} ok={to !== "CANCELED" || reason.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{c.campaignNm}. 되돌릴 수 없습니다. {to === "CLOSED" ? "끝난 뒤에는 결과 요약만 고칠 수 있습니다." : to === "CANCELED" ? "진행 중인 할인이 묶여 있으면 취소할 수 없습니다." : "묶인 할인은 저절로 시작하지 않습니다."}</p>
      {to === "CANCELED" && <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={334} />}
    </FormDialog>
  );
}

function AddDialog({ c, onClose, onDone }: { c: Campaign; onClose: () => void; onDone: () => void }) {
  const [no, setNo] = useState("");
  // 행 버전이 필요해 묶을 할인을 먼저 읽는다
  const m = useCampaignAction(async () => { const p = await fetchPolicy(no.trim()); await assignCampaign(p.policy.discountPolicyNo, p.policy.rowVer, c.campaignNo); }, onDone);
  return (
    <FormDialog id="campaign-add" title="할인 묶기" okText="묶기" ok={no.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <label className={form.field}><span>할인 정책 번호 (필수)</span><input className={form.control} value={no} autoComplete="off" onChange={(e) => setNo(e.target.value)} /></label>
      <p className={form.small}>할인의 조건은 바뀌지 않습니다. 한 할인은 캠페인 하나에만 묶이고, 다른 캠페인에 있던 할인은 이쪽으로 옮깁니다.</p>
    </FormDialog>
  );
}

function RemoveDialog({ p, onClose, onDone }: { p: CampaignPolicy; onClose: () => void; onDone: () => void }) {
  const m = useCampaignAction(() => assignCampaign(p.discountPolicyNo, p.rowVer, null), onDone);
  return (
    <FormDialog id="campaign-remove" title="캠페인에서 빼기" okText="빼기" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{p.managementNm} ({p.discountPolicyNo}). 할인은 그대로 이어지고, 이 캠페인의 비용에서만 빠집니다.</p>
    </FormDialog>
  );
}
