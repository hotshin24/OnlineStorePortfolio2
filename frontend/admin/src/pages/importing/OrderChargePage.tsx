import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { errorText } from "../../lib/errors";
import { fetchOrderCharges } from "../../lib/importing";
import { can, useMe } from "../../lib/session";
import { ImportCostTabs } from "../cargo-loss/ImportCostTabs";
import { ChargeTable } from "./ChargeTable";
import { ChargeDialog } from "./ImportDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 발주에 붙인 부대비 청구 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-8). 서버가 발주 하나씩만 준다. 선적의 청구는 선적 상세에 있다
export function OrderChargePage() {
  const { data: me } = useMe();
  const [q, setQ] = useSearchParams();
  const no = q.get("orderNo") ?? "";
  const [draft, setDraft] = useState(no), [open, setOpen] = useState(false), [notice, setNotice] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["orderCharges", no], queryFn: () => fetchOrderCharges(no), enabled: !!no });
  const write = can(me, "SCM_IMPORT_COST", "WRITE");
  return (
    <>
      <h1 className={styles.title}>부대비 청구</h1>
      <ImportCostTabs />
      <p className={form.small}>운임, 관세, 통관 수수료처럼 상품값 말고 더 드는 돈입니다. 배 한 척에 걸린 청구는 선적·통관의 상세에서, 발주 하나에 걸린 청구는 여기서 적습니다.</p>
      <form className={styles.filters} role="search" aria-label="발주 찾기" onSubmit={(e) => { e.preventDefault(); setNotice(""); if (draft.trim() === no) void refetch(); else setQ(draft.trim() ? { orderNo: draft.trim() } : {}); }}>
        <label className={form.field}><span>발주 번호</span><input className={form.control} maxLength={20} value={draft} onChange={(e) => setDraft(e.target.value)} /></label>
        <div className={styles.buttons}><button type="submit" className={styles.search}>보기</button></div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error != null && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!no ? <p className={styles.muted}>발주 번호를 넣으세요.</p> : isLoading ? <Loading /> : data && (
        <SectionCard title={`발주 ${no}`} tools={write && <button type="button" className={styles.toolSmall} onClick={() => { setNotice(""); setOpen(true); }}>청구 등록</button>}>
          <ChargeTable rows={data} write={write} onDone={setNotice} />
        </SectionCard>
      )}
      {open && <ChargeDialog target={{ purchaseOrderNo: no, name: no }} onClose={() => setOpen(false)} onDone={(t) => { setOpen(false); setNotice(t); }} />}
    </>
  );
}
