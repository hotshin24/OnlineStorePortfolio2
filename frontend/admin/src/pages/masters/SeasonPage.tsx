import { errorText } from "../../lib/errors";
import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { adminList, day, fetchList, fetchOne, mcodes, SEASON_END, SEASON_NEXT, txt, when, type MasterOptions, type MRow , useMasterOptions } from "../../lib/productMasters";
import { label } from "../../config/codes";
import { Card, EmptyDetail, MasterShell } from "./MasterShell";
import { ConfirmDialog, EditDialog, TransitDialog, type Spec } from "./MasterDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import m from "./Masters.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 10 시즌 (설계 상품마스터 ② 9~13, PC-235~PC-249 A, IM-486 A). 시즌은 담당 범위를 보지 않는다 (PC-353 A).
const FLOW = ["PLANNING", "OPERATING", "CLOSING", "CLOSED"];

type Open = { k: "create" | "basic" | "plan" | "target" | "confirm" } | { k: "transit"; to: string } | null;

function specs(o: MasterOptions | undefined): Record<string, Spec[]> {
  return {
    basic: [
      { key: "seasonNm", label: "이름", type: "text", maxLength: 33, required: true },
      { key: "seasonEnglishNm", label: "영문 표시명 (규칙과 다를 때만)", type: "text", maxLength: 100 },
      { key: "responsibleAdminUserId", label: "담당 관리자", type: "admin", list: adminList(o) },
      { key: "seasonStartDt", label: "시작일", type: "date" },
      { key: "seasonEndDt", label: "종료일", type: "date" },
      { key: "styleNoIssueUntilDt", label: "신규 품번 발급 마감일", type: "date" },
      { key: "seasonPlanConfirmationTargetDt", label: "운영 계획 확정 목표일", type: "date" },
    ],
    plan: [
      { key: "firstReleaseTargetDt", label: "첫 출시 목표일", type: "date" },
      { key: "lastReleaseTargetDt", label: "마지막 출시 목표일", type: "date" },
      { key: "seasonOffStartDt", label: "시즌오프 시작일", type: "date" },
      { key: "seasonOffEndDt", label: "시즌오프 종료일", type: "date" },
      { key: "postSeasonStockReviewDueDt", label: "잔여재고 검토일", type: "date" },
      { key: "releasePlanCn", label: "출시 계획 메모", type: "area", maxLength: 1000 },
    ],
    target: [
      { key: "targetNetSalesAmt", label: "목표 순매출 (원)", type: "int" },
      { key: "targetSellThroughRt", label: "목표 재고 판매율 (%)", type: "dec", hint: "판매 ÷ 입고 × 100" },
      { key: "targetGrossMarginRt", label: "목표 매출총이익률 (%)", type: "dec" },
    ],
  };
}

export function SeasonPage() {
  const [sp, setSp] = useSearchParams();
  const statusCd = sp.get("statusCd") ?? "";
  const id = Number(sp.get("id") ?? 0);
  const { data: me } = useMe();
  const write = can(me, "PRD_MASTER", "WRITE");
  const o = useMasterOptions().data;
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const q = new URLSearchParams(statusCd ? { statusCd } : {});
  const list = useQuery({ queryKey: ["masterList", "seasons", q.toString()], queryFn: () => fetchList("seasons", q) });
  const one = useQuery({ queryKey: ["masterOne", "seasons", id], queryFn: () => fetchOne("seasons", id), enabled: id > 0 });
  const s = one.data;
  const status = mcodes(o, "PRD_SEASON.SEASON_STATUS_CD");
  const statusName = (c: unknown) => label(status, c);
  const pick = (n: number) => setSp((p) => { const x = new URLSearchParams(p); x.set("id", String(n)); return x; });
  const done = (t: string) => { setOpen(null); setNotice(t); };
  const sp2 = specs(o);
  const closedOrCancelled = s && ["CLOSED", "CANCELED"].includes(String(s.seasonStatusCd));
  const edit = (k: "basic" | "plan" | "target") => write && s && !closedOrCancelled ? <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k })}>편집</button> : null;
  const nexts = s ? SEASON_NEXT[String(s.seasonStatusCd)] ?? [] : [];

  return (
    <>
      <MasterShell
        notice={notice}
        list={
          <>
            {list.error && <p className={form.alert} role="alert">{errorText(list.error)} <button type="button" disabled={list.isFetching} onClick={() => void list.refetch()}>다시 불러오기</button></p>}
            <div className={styles.filters}>
              <div className={styles.filterRow}>
                <SelectField label="운영 상태" value={statusCd} onChange={(v) => setSp(v ? { statusCd: v } : {})} list={status} empty="전체" />
                {write && <div className={styles.buttons}><button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "create" })}>시즌 만들기</button></div>}
              </div>
            </div>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>약어</th><th>이름</th><th className={table.nowrap}>운영 상태</th><th className={table.nowrap}>발급 마감</th><th>계획 확정</th></tr></thead>
                <tbody>
                  {list.isPending && <LoadingRow cols={5} />}
                  {!list.error && list.data?.length === 0 && <tr><td colSpan={5} className={table.empty}>조건에 맞는 항목이 없습니다.</td></tr>}
                  {(list.data ?? []).map((r) => (
                    <tr key={String(r.seasonId)} className={`${table.clickable} ${Number(r.seasonId) === id ? m.selected : ""}`} onClick={() => pick(Number(r.seasonId))}
                      aria-selected={Number(r.seasonId) === id}>
                      <td className={table.nowrap}>{txt(r.seasonCd)}</td>
                      <td className={table.nowrap}>{txt(r.seasonNm)}</td>
                      <td className={table.nowrap}><span className={r.seasonStatusCd === "PLANNING" ? table.badgeStrong : table.badge}>{statusName(r.seasonStatusCd)}</span></td>
                      <td className={table.nowrap}>{day(r.styleNoIssueUntilDt)}</td>
                      <td className={table.nowrap}>{r.seasonPlanConfirmedAt ? `✓ ${day(r.seasonPlanConfirmedAt)}` : `확정 전 · 목표 ${day(r.seasonPlanConfirmationTargetDt)}`}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        }
        detail={
          !id ? <EmptyDetail text="목록에서 시즌을 고르세요." /> : !s ? (one.isError ? <p className={form.alert} role="alert">{errorText(one.error)} <button type="button" disabled={one.isFetching} onClick={() => void one.refetch()}>다시 불러오기</button></p> : <Loading />) : (
            <>
              <div className={styles.head}>
                <h2 className={styles.title}>
                  {txt(s.seasonCd)} {txt(s.seasonNm)} <span className={table.badgeStrong}>{statusName(s.seasonStatusCd)}</span>
                  {s.useYn !== "Y" && <span className={table.badge}>사용 N</span>}
                </h2>
                <p className={styles.sub}>최종 수정 {when(s.updatedAt)}</p>
              </div>
              <Card title="기본 (⑪)" tools={edit("basic")}>
                <dl className={table.dl}>
                  <dt>영문 표시명</dt><dd>{txt(s.seasonEnglishNm)}</dd>
                  <dt>담당</dt><dd>{txt(s.responsibleAdminNm)}</dd>
                  <dt>기간</dt><dd>{day(s.seasonStartDt)} ~ {day(s.seasonEndDt)}</dd>
                  <dt>품번 발급 마감</dt><dd>{day(s.styleNoIssueUntilDt)}</dd>
                  <dt>계획 확정 목표일</dt><dd>{day(s.seasonPlanConfirmationTargetDt)}</dd>
                </dl>
              </Card>
              <Card title="운영 계획 (⑪)"
                tools={<>
                  {edit("plan")}
                  {write && !closedOrCancelled && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "confirm" })}>운영 계획 확정</button>}
                </>}>
                <dl className={table.dl}>
                  <dt>출시 목표</dt><dd>{day(s.firstReleaseTargetDt)} ~ {day(s.lastReleaseTargetDt)}</dd>
                  <dt>시즌오프</dt><dd>{day(s.seasonOffStartDt)} ~ {day(s.seasonOffEndDt)}</dd>
                  <dt>잔여재고 검토</dt><dd>{day(s.postSeasonStockReviewDueDt)}</dd>
                  <dt>출시 계획</dt><dd>{txt(s.releasePlanCn)}</dd>
                  <dt>확정</dt><dd>{s.seasonPlanConfirmedAt ? `${when(s.seasonPlanConfirmedAt)} · ${txt(s.seasonPlanConfirmedByAdminNm)}` : "확정 전"}</dd>
                </dl>
                <p className={form.small}>기획 중에 계획을 바꾸면 확정이 비워지고, 운영 중 이후에 바꾸면 다시 확정해야 합니다 (IM-486 A). 일정은 판매·가격을 바꾸지 않습니다.</p>
              </Card>
              <Card title="시즌 목표 (⑫)" tools={edit("target")}>
                <dl className={table.dl}>
                  <dt>순매출</dt><dd>{typeof s.targetNetSalesAmt === "number" ? `${s.targetNetSalesAmt.toLocaleString()}원` : "-"}</dd>
                  <dt>재고 판매율</dt><dd>{s.targetSellThroughRt !== undefined ? `${String(s.targetSellThroughRt)}%` : "-"}</dd>
                  <dt>매출총이익률</dt><dd>{s.targetGrossMarginRt !== undefined ? `${String(s.targetGrossMarginRt)}%` : "-"}</dd>
                </dl>
              </Card>
              <Card title="운영 상태 (⑬)">
                <ol className={styles.steps}>
                  {FLOW.map((c) => (
                    <li key={c} className={c === s.seasonStatusCd ? styles.stepOn : FLOW.indexOf(c) < FLOW.indexOf(String(s.seasonStatusCd)) ? styles.stepDone : undefined}>
                      <span>{statusName(c)}</span>
                    </li>
                  ))}
                  {s.seasonStatusCd === "CANCELED" && <li className={styles.stepOn}><span>{statusName("CANCELED")}</span></li>}
                </ol>
                {(s.seasonEndReasonCd !== undefined) && (
                  <p className={form.small}>사유: {label(mcodes(o, "PRD_SEASON.SEASON_END_REASON_CD"), s.seasonEndReasonCd)} {s.seasonEndReasonCn ? `· ${String(s.seasonEndReasonCn)}` : ""}</p>
                )}
                {write && nexts.length > 0 && (
                  <div className={styles.tools}>
                    {nexts.map((to) => (
                      <button key={to} type="button" className={styles.tool} onClick={() => setOpen({ k: "transit", to })}
                        disabled={to === "OPERATING" && !s.seasonPlanConfirmedAt}>
                        {{ OPERATING: "운영 시작", CANCELED: "기획 취소", CLOSING: "마감 검토", CLOSED: "운영 마감" }[to]}
                      </button>
                    ))}
                  </div>
                )}
                {nexts.includes("OPERATING") && !s.seasonPlanConfirmedAt && <p className={form.small}>운영 계획을 확정한 뒤 운영을 시작합니다 (PC-242 A).</p>}
              </Card>
              <p className={form.small}>변경 기록: 시즌 일정·발급 마감·담당은 데이터 변경 로그에, 운영 상태는 상태 이력에 남습니다.</p>
            </>
          )
        }
      />
      {open?.k === "create" && (
        <SeasonCreate o={o} onClose={() => setOpen(null)} onDone={(t, saved) => { done(t); if (saved?.seasonId) pick(Number(saved.seasonId)); }} />
      )}
      {s && open && (open.k === "basic" || open.k === "plan" || open.k === "target") && (
        <EditDialog kind="seasons" row={s} specs={sp2[open.k]} onClose={() => setOpen(null)} onDone={done}
          title={`${String(s.seasonCd)} ${{ basic: "기본", plan: "운영 계획", target: "시즌 목표" }[open.k]} 편집`} />
      )}
      {s && open?.k === "confirm" && (
        <ConfirmDialog kind="seasons" row={s} action="plan-confirmation" title={`${String(s.seasonCd)} 운영 계획 확정`} okText="확정" done="운영 계획을 확정했습니다."
          onClose={() => setOpen(null)} onDone={done}>
          <p className={form.small}>지금 계획을 확정합니다. 확정한 일시와 관리자가 남고, 운영 시작은 확정 뒤에만 할 수 있습니다.</p>
        </ConfirmDialog>
      )}
      {s && open?.k === "transit" && (
        <TransitDialog row={s} to={open.to} toName={statusName(open.to)} reasons={mcodes(o, "PRD_SEASON.SEASON_END_REASON_CD", SEASON_END[open.to] ?? [])}
          onClose={() => setOpen(null)} onDone={done} />
      )}
    </>
  );
}

/** 시즌 만들기 (⑩): 연도 + 구분 → 약어 미리보기, 새 행은 기획 중 */
function SeasonCreate({ o, onClose, onDone }: { o: MasterOptions | undefined; onClose: () => void; onDone: (t: string, saved?: MRow) => void }) {
  return (
    <EditDialog kind="seasons" title="시즌 만들기" row={{}} create onClose={onClose} onDone={onDone}
      note="약어는 연도 끝 2자리 + 구분(예: 2027 + SS = 27SS)으로 서버가 만들고, 다시 쓰지 않습니다. 새 시즌은 기획 중으로 만들어집니다 (PC-237 A, PC-240 A)."
      specs={[
        { key: "seasonYearVal", label: "연도", type: "int", required: true },
        { key: "seasonTypeCd", label: "구분", type: "select", list: mcodes(o, "PRD_SEASON.SEASON_TYPE_CD"), required: true },
        { key: "seasonNm", label: "이름 (예: 2027 봄여름)", type: "text", maxLength: 33, required: true },
        { key: "seasonStartDt", label: "시작일", type: "date", required: true },
        { key: "seasonEndDt", label: "종료일", type: "date", required: true },
        { key: "styleNoIssueUntilDt", label: "신규 품번 발급 마감일", type: "date" },
        { key: "seasonPlanConfirmationTargetDt", label: "운영 계획 확정 목표일", type: "date" },
      ]} />
  );
}
