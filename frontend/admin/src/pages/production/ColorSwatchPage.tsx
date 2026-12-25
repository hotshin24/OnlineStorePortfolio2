import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { LoadingRow } from "../../components/ui/Loading";
import { label, SWATCH_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, daysAgo, num } from "../../lib/format";
import { createSwatch, fetchSwatches, swatchStep, useProductionAction, type Swatch } from "../../lib/production";
import { can, useMe } from "../../lib/session";
import { useMasters, useVendorList } from "../../lib/productionOptions";
import { ProgressTabs } from "./ProductionProgressPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 컬러 기준 견본 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-7)
type StepKind = "lend" | "return" | "dispose" | "verification";
const COLS = 6;
const Day = ({ label: name, value, onChange, min, max }: { label: string; value: string; onChange: (v: string) => void; min?: string; max?: string }) => <label className={form.field}><span>{name}</span><input type="date" className={form.control} min={min} max={max} value={value} onChange={(e) => onChange(e.target.value)} /></label>;

export function ColorSwatchPage() {
  const { data: me } = useMe();
  const o = useMasters();
  const [q, setQ] = useSearchParams();
  const [open, setOpen] = useState<{ k: "new" } | { k: StepKind; w: Swatch } | null>(null), [notice, setNotice] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["colorSwatches", q.toString()], queryFn: () => fetchSwatches(q) });
  const set = (k: string, v: string) => setQ((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; }, { replace: true });
  const write = can(me, "SCM_PRODUCTION_QUALITY", "WRITE"), today = daysAgo(0);
  const show = (x: typeof open) => () => { setNotice(""); setOpen(x); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  const late = (d?: string | null) => !!d && d.slice(0, 10) < today && <> <span className={table.badgeStrong}>지남</span></>;
  return (
    <>
      <h1 className={styles.title}>기준 견본</h1>
      <ProgressTabs />
      <div className={styles.filters}>
        {!o.note && <SelectField label="컬러" value={q.get("colorId") ?? ""} onChange={(v) => set("colorId", v)} empty="전체" list={o.colors} />}
        <SelectField label="상태" value={q.get("status") ?? ""} onChange={(v) => set("status", v)} empty="전체" list={SWATCH_STATUS} />
        <label className={form.check}><input type="checkbox" checked={q.get("overdue") === "true"} onChange={(e) => set("overdue", e.target.checked ? "true" : "")} />반납이나 색 확인이 지난 것만</label>
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.buttons}>
        <p className={styles.count} role="status">{data && <>견본 <span>{num(data.length)}</span>개</>}</p>
        {write && <button type="button" className={styles.tool} onClick={show({ k: "new" })}>견본 등록</button>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="기준 견본 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">견본 번호</th><th scope="col">컬러</th><th scope="col">상태</th><th scope="col">있는 곳</th><th scope="col">다음 색 확인</th><th scope="col">처리</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 견본이 없습니다.</td></tr> : data.map((w) => {
                const gone = w.swatchStatusCd === "DISPOSED", b = (k: StepKind, t: string) => <button type="button" className={styles.toolSmall} aria-label={`${w.swatchNo} ${t}`} onClick={show({ k, w })}>{t}</button>;
                return (
                  <tr key={w.colorSwatchId}>
                    <th scope="row" className={table.nowrap}>{w.swatchNo}</th><td>{w.colorCd} {w.colorNm}<br /><span className={styles.muted}>기준 {w.colorStandardVer}판</span>{w.colorStandardVer !== w.currentStandardVer && <> <span className={table.badgeStrong}>옛 기준 (지금 {w.currentStandardVer}판)</span></>}</td><td className={table.nowrap}><span className={table.badge}>{label(SWATCH_STATUS, w.swatchStatusCd)}</span></td>
                    <td>{gone ? w.disposalReasonCn : w.swatchStatusCd === "LENT" ? <>{w.lentVendorNm}<br />반납 {date(w.returnDueDt)}{late(w.returnDueDt)}</> : w.storageLocationDesc}</td><td className={table.nowrap}>{gone ? "-" : <>{date(w.nextVerificationDueDt)}{late(w.nextVerificationDueDt)}</>}</td>
                    <td>{!write || gone ? "-" : <div className={styles.buttons}>{w.swatchStatusCd === "STORED" ? b("lend", "빌려주기") : b("return", "돌려받기")}{b("verification", "색 확인")}{b("dispose", "폐기")}</div>}</td>
                  </tr>
                );
              })}
          </tbody>
        </table>
      </div>
      {open?.k === "new" ? <NewDialog {...close} /> : open && <StepDialog w={open.w} k={open.k} {...close} />}
    </>
  );
}

type Close = { onClose: () => void; onDone: (text: string) => void };
function NewDialog({ onClose, onDone }: Close) {
  const o = useMasters();
  const [v, setV] = useState({ no: "", color: "", made: "", last: "", next: "", place: "" });
  const set = (k: keyof typeof v) => (x: string) => setV((s) => ({ ...s, [k]: k === "no" ? x.toUpperCase() : x }));
  const bad = !!v.last && !!v.next && v.next <= v.last;
  const m = useProductionAction(() => createSwatch({ swatchNo: v.no, colorId: Number(v.color), madeDt: v.made || null, lastVerifiedDt: v.last || null, nextVerificationDueDt: v.next || null, storageLocationDesc: v.place.trim() }), () => onDone("견본을 등록했습니다."));
  return (
    <FormDialog id="swatch-new" title="견본 등록" okText="등록" ok={/^[A-Z0-9][A-Z0-9-]{1,19}$/.test(v.no) && !!v.color && !!v.place.trim() && !bad} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {(o.note || o.error) && <p className={form.alert} role="alert">{o.note ?? errorText(o.error)}</p>}
      <label className={form.field}><span>견본 번호 (예: S-BK-01)</span><input className={form.control} maxLength={20} value={v.no} onChange={(e) => set("no")(e.target.value)} /></label>
      <SelectField label="컬러" value={v.color} onChange={set("color")} empty="고르세요" list={o.colors} />
      <label className={form.field}><span>보관 위치</span><input className={form.control} maxLength={67} value={v.place} onChange={(e) => set("place")(e.target.value)} /></label>
      <Day label="만든 날 (있으면)" value={v.made} onChange={set("made")} />
      <Day label="마지막으로 색을 확인한 날 (있으면)" value={v.last} onChange={set("last")} />
      <Day label="다음 색 확인 (있으면)" value={v.next} onChange={set("next")} />
      {bad && <p className={form.alert} role="alert">다음 확인은 마지막 확인보다 뒤여야 합니다.</p>}
    </FormDialog>
  );
}

function StepDialog({ w, k, onClose, onDone }: Close & { w: Swatch; k: StepKind }) {
  const vendors = useVendorList("PRODUCTION_SUPPLIER");
  const [a, setA] = useState(k === "verification" ? daysAgo(0) : ""), [b, setB] = useState("");
  const [title, okText, done] = { lend: ["빌려주기", "빌려주기", "빌려준 것으로 적었습니다."], return: ["돌려받기", "돌려받기", "돌려받아 보관으로 바꿨습니다."], dispose: ["견본 폐기", "폐기", "폐기했습니다."], verification: ["색 확인 적기", "저장", "색 확인을 적었습니다."] }[k];
  const bad = k === "verification" && !!b && b <= a;
  const ok = k === "lend" ? !!a && !!b && b >= daysAgo(0) : k === "verification" ? !!a && a <= daysAgo(0) && !bad : !!a.trim();
  const m = useProductionAction(() => swatchStep(w, k, k === "lend" ? { vendorId: Number(a), returnDueDt: b } : k === "return" ? { storageLocationDesc: a.trim() } : k === "dispose" ? { reason: a.trim() } : { verifiedDt: a, nextVerificationDueDt: b || null }), () => onDone(done));
  return (
    <FormDialog id="swatch-step" title={title} okText={okText} ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{w.swatchNo}, {w.colorNm}</p>
      {k === "lend" && <>{vendors.note && <p className={form.alert} role="alert">{vendors.note}</p>}<SelectField label="빌려가는 협력사" value={a} onChange={setA} empty="고르세요" list={vendors.list} /><Day label="반납 예정일" value={b} onChange={setB} min={daysAgo(0)} /></>}
      {k === "return" && <label className={form.field}><span>보관 위치</span><input className={form.control} maxLength={67} value={a} onChange={(e) => setA(e.target.value)} /></label>}
      {k === "dispose" && <><MemoField label="까닭 (필수, 잃어버린 것도)" value={a} onChange={setA} maxLength={167} /><p className={form.small}>되돌릴 수 없습니다.</p></>}
      {k === "verification" && <><Day label="확인한 날" value={a} onChange={setA} max={daysAgo(0)} /><Day label="다음 색 확인 (있으면)" value={b} onChange={setB} />{bad && <p className={form.alert} role="alert">다음 확인은 확인한 날보다 뒤여야 합니다.</p>}</>}
    </FormDialog>
  );
}
