import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { Loading } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { LANDED_CHARGE_STATUS, LANDED_COST_TYPE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { CHARGE_KEYS, fetchImportOptions, searchCharges } from "../../lib/importing";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { ImportCostTabs } from "../cargo-loss/ImportCostTabs";
import { ChargeTable } from "./ChargeTable";
import { ChargeDialog } from "./ImportDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 부대비 청구 모아 보기 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-8). 선적의 청구는 선적 상세에서, 발주의 청구는 여기서 발주 번호를 넣어 등록한다
export function ChargePage() {
  const { data: me } = useMe();
  const sf = useSearchForm(CHARGE_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const opt = useQuery({ queryKey: ["importOptions", ""], queryFn: () => fetchImportOptions() });
  const [open, setOpen] = useState<"ask" | "form" | null>(null), [no, setNo] = useState(""), [notice, setNotice] = useState("");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["orderCharges", query.toString()], queryFn: () => searchCharges(query), placeholderData: keepPreviousData });
  const write = can(me, "SCM_IMPORT_COST", "WRITE");
  return (
    <>
      <h1 className={styles.title}>부대비 청구</h1>
      <ImportCostTabs />
      <p className={form.small}>운임, 관세, 통관 수수료처럼 상품값 말고 더 드는 돈입니다. 배 한 척에 걸린 청구는 선적·통관의 상세에서 등록합니다.</p>
      <form className={styles.filters} aria-label="부대비 청구 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="업체" value={draft.vendorId} onChange={(v) => set("vendorId", v)} empty="전체" list={(opt.data?.vendors ?? []).map((v) => [String(v.externalVendorId), v.vendorNm] as const)} />
        <SelectField label="종류" value={draft.typeCd} onChange={(v) => set("typeCd", v)} empty="전체" list={LANDED_COST_TYPE} />
        <SelectField label="상태" value={draft.statusCd} onChange={(v) => set("statusCd", v)} empty="전체" list={LANDED_CHARGE_STATUS} />
        <label className={form.field}><span>청구일부터</span><input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} /></label>
        <label className={form.field}><span>청구일까지</span><input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} /></label>
        <label className={form.check}><input type="checkbox" checked={draft.lateOnly === "true"} onChange={(e) => set("lateOnly", e.target.checked ? "true" : "")} />원가 확정 뒤에 온 것만</label>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error != null && <p className={form.alert} role="alert">{errorText(error)}{data && " 아래는 앞서 읽은 목록입니다."}</p>}
      <div className={styles.buttons}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {write && <button type="button" className={styles.tool} onClick={() => { setNotice(""); setNo(""); setOpen("ask"); }}>발주에 청구 등록</button>}
      </div>
      {isLoading ? <Loading /> : data ? <ChargeTable rows={data.items} write={write} where onDone={setNotice} /> : <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>}
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(n) => go({ size: String(n), page: "" })} />}
      {open === "ask" && (
        <FormDialog id="charge-order" title="어느 발주" okText="다음" ok={!!no.trim()} busy={false} error={null} onClose={() => setOpen(null)} onSubmit={() => setOpen("form")}>
          <label className={form.field}><span>발주 번호</span><input className={form.control} maxLength={20} value={no} onChange={(e) => setNo(e.target.value)} /></label>
        </FormDialog>
      )}
      {open === "form" && <ChargeDialog target={{ purchaseOrderNo: no.trim(), name: no.trim() }} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
    </>
  );
}
