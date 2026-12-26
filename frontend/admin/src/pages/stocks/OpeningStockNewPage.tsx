import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { fetchTargets, fetchWarehouses, num, registerOpening, txt, useSetupRefresh, type R } from "../../lib/stockSetup";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 관리자 11 기초 재고 입력 (설계 입고 ①, IM-619~IM-622 A): 창고 하나 · SKU 찾기 → 줄 → 저장. 현재고마다 한 번(원장이 없는 수량 0 행만), 승인 단계 없음.
type Line = { sku: R; normal: string; defective: string };

function state(t: R): string {
  if (t.enterableYn === "Y") return "입력 가능";
  if (t.firstLedgerDt) return `이미 원장 있음 (${String(t.firstLedgerDt)})`;
  return "원장 없이 수량만 있는 행이라 막힘";
}

const today = () => { const d = new Date(); return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`; };

export function OpeningStockNewPage() {
  const navigate = useNavigate();
  const refresh = useSetupRefresh();
  const whs = useQuery({ queryKey: ["warehouses"], queryFn: fetchWarehouses });
  const [wh, setWh] = useState("");
  const [bizDt, setBizDt] = useState(today());
  const [note, setNote] = useState("");
  const [word, setWord] = useState("");
  const [lines, setLines] = useState<Line[]>([]);
  const warehouse = wh || String(whs.data?.[0]?.warehouseId ?? "");
  const find = useMutation({ mutationFn: () => fetchTargets(warehouse, word.trim().toUpperCase()) });
  const save = useMutation({
    mutationFn: () => registerOpening({ warehouseId: Number(warehouse), businessDt: bizDt, reasonNoteCn: note.trim() || null,
      items: lines.map((l) => ({ skuId: Number(l.sku.skuId), normalQty: Number(l.normal || 0), defectiveQty: Number(l.defective || 0) })) }),
    onSuccess: (s) => {
      refresh("openings", "stocks", "stock");
      navigate("/opening-stocks", { state: { notice: `원장 ${s.savedCnt}행을 저장했습니다${s.zeroCnt ? ` (수량 0 줄 ${s.zeroCnt})` : ""}.` } });
    },
  });
  const qty = (v: string) => v.replace(/[^0-9]/g, "");
  const setLine = (i: number, k: "normal" | "defective", v: string) => setLines((ls) => ls.map((l, j) => (j === i ? { ...l, [k]: qty(v) } : l)));
  const sumN = lines.reduce((a, l) => a + Number(l.normal || 0), 0), sumD = lines.reduce((a, l) => a + Number(l.defective || 0), 0);
  return (
    <>
      <Link className={styles.back} to="/opening-stocks">← 기초 재고 목록</Link>
      <h1 className={styles.title}>기초 재고 입력</h1>
      <p className={form.small}>기초 재고는 현재고 항목마다 한 번만 등록할 수 있습니다. 원장 기록이 있거나 원장 없이 수량만 등록된 항목에는 추가할 수 없습니다. 별도 승인 없이 등록되며 작업 기록이 남습니다.</p>
      <section className={styles.card}>
        <h2>기준</h2>
        <div className={styles.filterRow}>
          <SelectField label="창고" value={warehouse} onChange={(v) => { setWh(v); setLines([]); find.reset(); }}
            list={(whs.data ?? []).map((w) => [String(w.warehouseId), `${String(w.warehouseCd)} ${String(w.warehouseNm)}`] as const)} />
          <label className={form.field}><span>업무 일자</span><input type="date" className={form.control} value={bizDt} onChange={(e) => setBizDt(e.target.value)} /></label>
          <label className={form.field}><span>사유 설명</span><input className={form.control} value={note} maxLength={334} onChange={(e) => setNote(e.target.value)} placeholder="오픈 전 실사" /></label>
        </div>
      </section>
      <section className={styles.block}>
        <h2>SKU 찾기</h2>
        <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); if (word.trim().length >= 3) find.mutate(); }}>
          <div className={styles.filterRow}>
            <label className={form.field}><span>품번·SKU 번호 앞부분·바코드 (3자 이상)</span>
              <input className={form.control} value={word} onChange={(e) => setWord(e.target.value)} placeholder="MW26FWKN" /></label>
            <div className={styles.buttons}><button type="submit" className={styles.search} disabled={word.trim().length < 3 || !warehouse}>찾기</button></div>
          </div>
        </form>
        {find.isError && <p className={form.alert} role="alert">{errorText(find.error)}</p>}
        {find.data && (
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th>품번</th><th>상품</th><th>컬러</th><th>사이즈</th><th className={table.num}>지금 정상·불량</th><th>상태</th><th /></tr></thead>
              <tbody>
                {find.data.length === 0 && <tr><td colSpan={7} className={table.empty}>맞는 SKU가 없습니다.</td></tr>}
                {find.data.map((t) => {
                  const added = lines.some((l) => l.sku.skuId === t.skuId);
                  return (
                    <tr key={String(t.skuId)}>
                      <td>{txt(t.styleNo)}</td><td>{txt(t.styleNm)}</td><td>{txt(t.colorNm)}</td><td>{txt(t.sizeCd)}</td>
                      <td className={table.num}>{t.stockId ? `${num(t.normalQty)} · ${num(t.defectiveQty)}` : "현재고 행 없음"}</td>
                      <td>{state(t)}</td>
                      <td>{t.enterableYn === "Y" || !t.stockId
                        ? <button type="button" className={styles.toolSmall} disabled={added || lines.length >= 200} onClick={() => setLines((ls) => [...ls, { sku: t, normal: "", defective: "" }])}>{added ? "더함" : "더하기"}</button>
                        : null}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
      <section className={styles.block}>
        <h2>입력할 줄 {lines.length}줄</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>SKU</th><th>상품</th><th>정상</th><th>불량</th><th /></tr></thead>
            <tbody>
              {lines.length === 0 && <tr><td colSpan={5} className={table.empty}>위에서 SKU를 찾아 더하세요.</td></tr>}
              {lines.map((l, i) => (
                <tr key={String(l.sku.skuId)}>
                  <td>{txt(l.sku.skuNo)}</td><td>{txt(l.sku.styleNm)} · {txt(l.sku.colorNm)} · {txt(l.sku.sizeCd)}</td>
                  <td><input className={`${form.control} ${styles.qty}`} inputMode="numeric" aria-label={`${txt(l.sku.skuNo)} 정상`} value={l.normal} onChange={(e) => setLine(i, "normal", e.target.value)} /></td>
                  <td><input className={`${form.control} ${styles.qty}`} inputMode="numeric" aria-label={`${txt(l.sku.skuNo)} 불량`} value={l.defective} onChange={(e) => setLine(i, "defective", e.target.value)} /></td>
                  <td><button type="button" className={styles.toolSmall} onClick={() => setLines((ls) => ls.filter((_, j) => j !== i))}>빼기</button></td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className={form.small}>합계 정상 {sumN.toLocaleString()} · 불량 {sumD.toLocaleString()} (빈 칸은 0)</p>
      </section>
      {save.isError && <p className={form.alert} role="alert">{errorText(save.error)}</p>}
      <div className={styles.buttons}>
        <Link className={styles.cancel} to="/opening-stocks">취소</Link>
        <button type="button" className={styles.ok} disabled={lines.length === 0 || !warehouse || save.isPending} onClick={() => save.mutate()}>{save.isPending ? "저장 중…" : "저장"}</button>
      </div>
    </>
  );
}
