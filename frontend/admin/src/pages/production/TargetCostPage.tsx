import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { COST_METHOD, label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, won } from "../../lib/format";
import { fetchTargetCosts, type TargetCost } from "../../lib/production";
import { can, useMe } from "../../lib/session";
import { CostApproveDialog, CostFormDialog } from "./PlanDialogs";
import { PlanTabs } from "./PlanParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 목표 원가 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-5). 고치지 않고 새 판을 만든다. 서버는 새 판부터 준다
const ROWS: [string, (c: TargetCost) => string][] = [
  ["생산 방식", (c) => label(COST_METHOD, c.productionMethodCd)], ["원단비", (c) => won(c.fabricCostAmt)], ["부자재비", (c) => won(c.trimCostAmt)], ["공임", (c) => won(c.laborCostAmt)], ["예상 부대비", (c) => won(c.expectedLandedCostAmt)], ["기타", (c) => won(c.otherCostAmt)],
  ["합계", (c) => won(c.targetCostAmt)], ["목표 판매가", (c) => won(c.targetSalePriceAmt)], ["만든 까닭", (c) => c.versionReasonCn], ["메모", (c) => c.memoCn ?? "-"], ["만든 사람", (c) => `${c.requestedByAdminNm}, ${dateTime(c.createdAt)}`], ["승인", (c) => (c.approvedAt ? `${c.approvedByAdminNm}, ${dateTime(c.approvedAt)}` : "승인 전")],
];

export function TargetCostPage() {
  const { data: me } = useMe();
  const [q, setQ] = useSearchParams();
  const no = q.get("styleNo") ?? "";
  const [draft, setDraft] = useState(no), [open, setOpen] = useState<"new" | "approve" | null>(null), [notice, setNotice] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["targetCosts", no], queryFn: () => fetchTargetCosts(no), enabled: !!no });
  const last = data?.[0], used = data?.find((c) => c.approvedAt);
  const canApprove = can(me, "SCM_PURCHASE_ORDER", "APPROVE") && !!last && !last.approvedAt, mine = last?.requestedByAdminUserId === me?.adminUserId;
  const show = (o: typeof open) => () => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  return (
    <>
      <h1 className={styles.title}>목표 원가</h1>
      <PlanTabs />
      <form className={styles.filters} role="search" aria-label="품번 찾기" onSubmit={(e) => { e.preventDefault(); setNotice(""); if (draft.trim() === no) void refetch(); else setQ(draft.trim() ? { styleNo: draft.trim() } : {}); }}>
        <label className={form.field}><span>품번</span><input className={form.control} maxLength={20} value={draft} onChange={(e) => setDraft(e.target.value.toUpperCase())} /></label>
        <div className={styles.buttons}><button type="submit" className={styles.search}>보기</button></div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error != null && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!no ? <p className={styles.muted}>품번을 넣으세요.</p> : isLoading ? <Loading /> : data && (
        <>
          <SectionCard title="지금 쓰는 원가">
            {used ? <InfoList rows={[["판", `${used.costVer}판`], ["목표 원가", won(used.targetCostAmt)], ["목표 판매가", won(used.targetSalePriceAmt)], ["승인", `${used.approvedByAdminNm}, ${dateTime(used.approvedAt)}`]]} /> : <p>승인한 목표 원가가 없습니다.</p>}
          </SectionCard>
          <SectionCard title="판마다" tools={<>
            {canApprove && <button type="button" className={styles.toolSmall} disabled={mine} onClick={show("approve")}>{last.costVer}판 승인</button>}
            {can(me, "SCM_PURCHASE_ORDER", "WRITE") && <button type="button" className={styles.toolSmall} onClick={show("new")}>새 판 만들기</button>}
          </>}>
            {canApprove && mine && <p className={form.small}>만든 사람은 승인할 수 없습니다.</p>}
            {data.length === 0 ? <p className={styles.muted}>만든 판이 없습니다.</p> : (
              <div className={table.wrap} tabIndex={0} role="region" aria-label="목표 원가 판">
                <table className={table.table}>
                  <thead><tr><th scope="col">한 장에</th>{data.map((c) => <th key={c.costVer} scope="col">{c.costVer}판{c === used && <> <span className={table.badge}>쓰는 중</span></>}</th>)}</tr></thead>
                  <tbody>{ROWS.map(([t, f]) => <tr key={t}><th scope="row" className={table.nowrap}>{t}</th>{data.map((c) => <td key={c.costVer}>{f(c)}</td>)}</tr>)}</tbody>
                </table>
              </div>
            )}
          </SectionCard>
        </>
      )}
      {open === "new" ? <CostFormDialog styleNo={no} last={last} {...close} /> : open === "approve" && last && <CostApproveDialog c={last} {...close} />}
    </>
  );
}
