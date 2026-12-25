import { DateTimeField, SelectField } from "../../components/ui/DialogParts";
import { TRANSPORT_MODE } from "../../config/codes";
import type { ImportVendor, TransportDraft } from "../../lib/importing";
import form from "../../components/ui/Form.module.css";

// 운송 칸: 선적 등록 쪽과 고치기 창이 같이 씀
export function TransportFields({ v, onChange, vendors, fixed }: { v: TransportDraft; onChange: (v: TransportDraft) => void; vendors: ImportVendor[]; /** 등록한 뒤: B/L과 출항 일시는 여기서 못 고친다 */ fixed?: boolean }) {
  const set = (k: keyof TransportDraft) => (x: string) => onChange({ ...v, [k]: k === "bl" ? x.toUpperCase() : x });
  const text = (name: string, k: keyof TransportDraft, max: number, numeric = false) => <label className={form.field}><span>{name}</span><input className={form.control} maxLength={max} inputMode={numeric ? "numeric" : undefined} value={v[k]} onChange={(e) => set(k)(e.target.value)} /></label>;
  return (
    <>
      {!fixed && text("B/L 번호", "bl", 30)}
      <SelectField label="포워더" value={v.fw} onChange={set("fw")} empty="고르세요" list={vendors.filter((x) => x.vendorTypeCd === "FORWARDER").map((x) => [String(x.externalVendorId), x.vendorNm] as const)} />
      <SelectField label="운송 수단" value={v.mode} onChange={set("mode")} empty="고르세요" list={TRANSPORT_MODE} />
      {text("선적항", "from", 34)}
      {text("도착항", "to", 34)}
      {!fixed && <DateTimeField label="출항 일시" value={v.dep} onChange={set("dep")} />}
      <DateTimeField label="도착 예정 (있으면)" value={v.eta} onChange={set("eta")} />
      {text("컨테이너 수 (있으면)", "cont", 6, true)}
      {text("박스 수 (있으면)", "box", 6, true)}
    </>
  );
}
