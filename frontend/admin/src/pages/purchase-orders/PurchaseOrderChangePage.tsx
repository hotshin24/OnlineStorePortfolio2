import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { Loading } from "../../components/ui/Loading";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { fetchChanges, type OrderChange } from "../../lib/purchaseOrders";
import { can, useMe } from "../../lib/session";
import { ChangeDiff } from "./ChangeDiff";
import { ActionButtons, ChangeBlock } from "./PurchaseOrderDetailPage";
import { ChangeStepDialog } from "./PurchaseOrderDialogs";
import { OrderTabs } from "./PurchaseOrderListPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 발주 변경 요청 목록 (4차, 30번, 태그 트리 관리자화면/06 4-7)
const VIEWS = [["MINE", "내가 결재할 수 있는 것"], ["OPEN", "결재 전 전체"], ["DONE", "끝난 것"], ["ALL", "전체"]] as const;

export function PurchaseOrderChangePage() {
  const { data: me } = useMe();
  const approver = can(me, "SCM_PURCHASE_ORDER", "APPROVE");
  const [params, setParams] = useSearchParams();
  const asked = params.get("view");
  const list = VIEWS.filter(([k]) => approver || k !== "MINE");
  const view = list.find(([k]) => k === asked)?.[0] ?? list[0][0];
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["purchaseOrderChanges", view], queryFn: () => fetchChanges(view), enabled: !!me });
  const [open, setOpen] = useState<{ c: OrderChange; step: "approve" | "reject" } | null>(null);
  const [notice, setNotice] = useState("");
  const show = (c: OrderChange, step: "approve" | "reject") => () => { setNotice(""); setOpen({ c, step }); };
  return (
    <>
      <h1 className={styles.title}>발주</h1>
      <OrderTabs />
      <div className={styles.filters}><SelectField label="보기" value={view} onChange={(v) => setParams({ view: v }, { replace: true })} list={list} /></div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}{data && " 아래는 앞서 읽은 목록입니다."}</p>}
      {isLoading ? <Loading /> : !data ? <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button> : (
        <>
          <p className={styles.count} role="status">변경 요청 <span>{num(data.length)}</span>건</p>
          {data.length === 0 && <p>해당하는 변경 요청이 없습니다.</p>}
          {data.map((c) => (
            <section key={c.purchaseOrderChangeId} className={styles.card} aria-label={`${c.purchaseOrderNo} 변경 ${c.changeSn} 요청`}>
              <ChangeBlock c={c} link>
                <ChangeDiff c={c} currency={c.currencyCd} />
                <ActionButtons actions={c.actions} list={[["approve", "결재하고 반영", show(c, "approve")], ["reject", "반려", show(c, "reject")]]} />
              </ChangeBlock>
            </section>
          ))}
        </>
      )}
      {open && <ChangeStepDialog change={open.c} step={open.step} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
    </>
  );
}
