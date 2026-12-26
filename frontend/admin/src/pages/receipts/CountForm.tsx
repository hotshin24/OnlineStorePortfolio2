import { useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import { useMutation } from "@tanstack/react-query";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { countReceipt, findSkus, useReceiptAction, type FoundSku, type ReceiptDetail } from "../../lib/receipts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 센 수량 적기 (4차, 30번, 태그 트리 관리자화면/06 4-9). 저장할 때마다 처리 대기 줄을 서버가 새로 만들므로 모든 줄을 함께 보낸다.
type Extra = { skuId: number; skuNo: string; name: string; qty: string };
const QTY = /^\d{1,7}$/;

export function CountForm({ r, onDone }: { r: ReceiptDetail; onDone: (text: string) => void }) {
  const lines = r.lines.filter((l) => l.receiptLineHandlingCd === "RECEIVE");
  const [qty, setQty] = useState<Record<number, string>>(() => Object.fromEntries(lines.map((l) => [l.receiptLineId, String(l.countedQty)])));
  // 발주에 없는 상품만. 예정보다 많이 온 몫은 서버가 위 줄에서 갈라낸다
  const [extras, setExtras] = useState<Extra[]>(() => r.lines.filter((l) => l.receiptLineHandlingCd === "PENDING" && l.inboundPlanId == null).map((l) => ({ skuId: l.skuId, skuNo: l.skuNo, name: `${l.styleNm} ${l.colorNm} / ${l.sizeCd}`, qty: String(l.countedQty) })));
  const [code, setCode] = useState("");
  const [found, setFound] = useState("");
  const [choices, setChoices] = useState<FoundSku[]>([]);
  const cells = useRef<Record<number, HTMLInputElement | null>>({});
  const focus = (skuId: number) => setTimeout(() => { cells.current[skuId]?.focus(); cells.current[skuId]?.select(); }, 0);
  const pick = (s: FoundSku) => {
    setChoices([]);
    const known = lines.some((l) => l.skuId === s.skuId) || extras.some((x) => x.skuId === s.skuId);
    if (!known) setExtras((l) => [...l, { ...s, qty: "" }]);
    const sameStyle = lines.some((l) => l.styleNo === s.styleNo);
    setFound(known ? `${s.name} 줄입니다.` : `${s.name}: ${sameStyle ? "품번은 맞지만 컬러나 사이즈가 예정과 다릅니다" : "이 입고의 예정에 없는 상품입니다"}. 센 수량을 적으면 처리 대기가 됩니다.`);
    focus(s.skuId);
  };
  const find = useMutation({
    mutationFn: findSkus,
    onMutate: () => (setChoices([]), setFound("")),
    onSuccess: (list) => {
      setCode("");
      if (list.length === 1) return pick(list[0]);
      setFound(list.length ? `상품이 ${list.length}개 있습니다. 실물의 컬러와 사이즈를 보고 골라 주세요.` : "찾은 상품이 없습니다. 바코드를 읽지 못하면 품번으로 찾아 주세요.");
      setChoices(list);
    },
  });
  const save = useReceiptAction((b: Parameters<typeof countReceipt>[1]) => countReceipt(r.receiptNo, b), () => onDone("센 수량을 저장했습니다."));
  const ok = lines.every((l) => QTY.test(qty[l.receiptLineId]?.trim() ?? "")) && extras.every((x) => QTY.test(x.qty.trim()));
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (ok && !save.isPending) save.mutate({ rowVer: r.rowVer, lines: lines.map((l) => ({ receiptLineId: l.receiptLineId, countedQty: Number(qty[l.receiptLineId]) })), extras: extras.map((x) => ({ skuId: x.skuId, countedQty: Number(x.qty) })) });
  };
  const scan = () => code.trim() && !find.isPending && find.mutate(code.trim());
  // 바코드 읽는 기계는 끝에 Enter를 친다. 그때 폼이 저장되지 않게 막는다
  const onScan = (e: KeyboardEvent) => { if (e.key === "Enter") { e.preventDefault(); scan(); } };
  const input = (skuId: number, name: string, value: string, set: (v: string) => void) => (
    <input ref={(el) => { cells.current[skuId] = el; }} className={form.control} inputMode="numeric" maxLength={7} aria-label={`${name} 센 수량`} value={value} onChange={(e) => set(e.target.value)} aria-invalid={!QTY.test(value.trim()) || undefined}
      onKeyDown={(e) => { if (e.key === "Enter") e.preventDefault(); }} />
  );
  return (
    <form onSubmit={submit} aria-label="센 수량">
      <div className={styles.filterRow}>
        <label className={form.field}>
          <span>바코드, SKU 코드 또는 품번</span>
          <input className={form.control} maxLength={30} autoComplete="off" disabled={find.isPending} value={code} onChange={(e) => setCode(e.target.value)} onKeyDown={onScan} />
        </label>
        <button type="button" className={styles.tool} disabled={!code.trim() || find.isPending} onClick={scan}>{find.isPending ? "찾는 중…" : "상품 찾기"}</button>
      </div>
      {find.error ? <p className={form.alert} role="alert">{errorText(find.error)}</p> : <p role="status">{found}</p>}
      {choices.length > 0 && <div className={styles.buttons} role="group" aria-label="상품 고르기">{choices.map((s) => <button key={s.skuId} type="button" className={styles.tool} onClick={() => pick(s)}>{s.name}</button>)}</div>}
      {!ok && <p className={form.small}>센 수량은 0부터 9,999,999까지의 숫자로 모두 적어 주세요.</p>}
      <div className={table.wrap} tabIndex={0} role="region" aria-label="셀 상품">
        <table className={table.table}>
          <thead><tr><th scope="col">상품</th><th scope="col">SKU</th><th scope="col">발주</th><th scope="col" className={table.num}>예정</th><th scope="col">센 수량</th></tr></thead>
          <tbody>
            {lines.map((l) => {
              const name = `${l.colorNm} ${l.sizeCd}`;
              return (
                <tr key={l.receiptLineId}>
                  <th scope="row">{l.styleNm} <span className={styles.muted}>{l.colorNm} / {l.sizeCd}</span></th><td className={table.nowrap}>{l.skuNo}</td><td className={table.nowrap}>{l.purchaseOrderNo ?? "-"}</td><td className={table.num}>{num(l.plannedQty)}</td>
                  <td>{input(l.skuId, name, qty[l.receiptLineId] ?? "", (v) => setQty((p) => ({ ...p, [l.receiptLineId]: v })))}</td>
                </tr>
              );
            })}
            {extras.map((x) => (
              <tr key={`x${x.skuId}`}>
                <th scope="row">{x.name} <span className={table.badgeStrong}>예정에 없음</span></th><td className={table.nowrap}>{x.skuNo}</td><td>-</td><td className={table.num}>-</td>
                <td>{input(x.skuId, x.name, x.qty, (v) => setExtras((l) => l.map((y) => (y.skuId === x.skuId ? { ...y, qty: v } : y))))}<button type="button" className={styles.toolSmall} aria-label={`${x.name} 빼기`} onClick={() => setExtras((l) => l.filter((y) => y.skuId !== x.skuId))}>빼기</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className={form.small}>완료하기 전까지 여러 번 저장할 수 있습니다. 예정보다 많은 수량과 예정에 없는 상품은 처리 대기가 되고, 생산 담당이 받을지 정합니다.</p>
      {save.error ? <p className={form.alert} role="alert">{errorText(save.error)}</p> : null}
      <button type="submit" className={styles.search} disabled={!ok || save.isPending}>{save.isPending ? "저장 중…" : "센 수량 저장"}</button>
    </form>
  );
}
