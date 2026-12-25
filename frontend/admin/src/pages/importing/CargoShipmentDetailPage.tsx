import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { CARGO_STAGE, label, TRANSPORT_MODE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, num, won } from "../../lib/format";
import { fetchCargoShipment, fine, type ShipmentItem } from "../../lib/importing";
import { can, useMe } from "../../lib/session";
import { ChargeTable } from "./ChargeTable";
import { ArriveCargoDialog, ChargeDialog, ClearDialog, CorrectShipmentDialog, TransportDialog } from "./ImportDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 선적 하나 (4차, 30번, IM-1594 A, 태그 트리 관리자화면_4차확장/02 4-8)
const STEPS = ["출항", "도착", "수입신고", "통관 완료"];
const TOTALS = [["과세가격", "customsValueKrwAmt"], ["관세", "customsDutyAmt"], ["부가세", "importVatAmt"]] as const;
const name = (i: ShipmentItem) => <>{i.styleNm}<br /><span>{i.colorNm} / {i.sizeCd} · {i.skuNo}</span></>;

export function CargoShipmentDetailPage() {
  const id = useParams().shipmentId!;
  const { data: me } = useMe();
  const [open, setOpen] = useState<"transport" | "correct" | "arrive" | "clear" | "charge" | null>(null);
  const [notice, setNotice] = useState("");
  const { data: s, error, isLoading, refetch } = useQuery({ queryKey: ["cargoShipment", id], queryFn: () => fetchCargoShipment(id) });
  const back = <Link className={styles.back} to="/cargo-shipments">선적 목록</Link>;
  if (isLoading) return <Loading />;
  if (!s) return <>{back}<p className={form.alert} role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></>;
  const write = can(me, "SCM_IMPORT_COST", "WRITE"), going = s.stageCd !== "CLEARED", declared = !!s.importDeclarationNo;
  const doneAt = [true, !!s.arrivedAt, declared, !going];
  // 합계 비교와 빈 줄은 서버도 통관 완료 때 다시 본다. 여기서는 누르기 전에 무엇이 막는지 보인다
  const empty = s.items.filter((i) => i.customsValueKrwAmt == null).length;
  const rows = TOTALS.map(([t, k]) => { const sum = s.items.reduce((n, i) => n + (i[k] ?? 0), 0); return { t, head: s[k] ?? 0, sum, diff: sum - (s[k] ?? 0) }; });
  const blocked = !declared ? "수입신고 내용을 먼저 적으세요." : empty ? `관세를 적지 않은 상품이 ${empty}줄 있습니다.` : rows.some((r) => r.diff !== 0) ? "상품 합계가 신고필증과 다릅니다." : null;
  const show = (o: typeof open) => () => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  return (
    <>
      {back}
      <h1 className={styles.title}>{s.billOfLadingNo} <span className={table.badge}>{label(CARGO_STAGE, s.stageCd)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      <SectionCard title="진행">
        <ol className={styles.steps}>{STEPS.map((t, i) => <li key={t} className={doneAt[i] ? styles.stepDone : undefined}><span>{t}{doneAt[i] && " ✓"}</span></li>)}</ol>
        {write && going && (
          <div className={styles.buttons}>
            <button type="button" className={styles.toolSmall} onClick={show("arrive")}>{s.arrivedAt ? "도착 일시 고치기" : "항구 도착 적기"}</button>
            <Link className={styles.toolSmall} to={`/cargo-shipments/${id}/customs`}>{declared ? "수입신고 고치기" : "수입신고 적기"}</Link>
            <button type="button" className={styles.toolSmall} disabled={!!blocked} onClick={show("clear")}>통관 완료</button>
          </div>
        )}
        {write && going && blocked && <p className={form.small}>통관 완료를 할 수 없습니다: {blocked}</p>}
      </SectionCard>
      <SectionCard title="운송" tools={write && going && <><button type="button" className={styles.toolSmall} onClick={show("transport")}>운송 내용 고치기</button><button type="button" className={styles.toolSmall} onClick={show("correct")}>출항 일시·수량 정정</button></>}>
        <InfoList rows={[
          ["포워더", s.forwarderNm], ["운송 수단", label(TRANSPORT_MODE, s.transportModeCd)], ["항구", `${s.loadingPortNm} → ${s.dischargePortNm}`], ["출항", dateTime(s.departedAt)], ["도착 예정", dateTime(s.expectedArrivalAt)], ["도착", dateTime(s.arrivedAt)],
          ["컨테이너", s.containerCnt == null ? "-" : num(s.containerCnt)], ["박스", s.boxCnt == null ? "-" : num(s.boxCnt)],
        ]} />
      </SectionCard>
      <SectionCard title="상품">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="실은 상품">
          <table className={table.table}>
            <thead><tr><th scope="col">발주</th><th scope="col">상품</th><th scope="col" className={table.num}>단가</th><th scope="col" className={table.num}>실음</th><th scope="col" className={table.num}>예정</th><th scope="col" className={table.num}>입고</th></tr></thead>
            <tbody>
              {s.items.map((i) => (
                <tr key={i.cargoShipmentItemId}><td className={table.nowrap}><Link to={`/purchase-orders/${i.purchaseOrderNo}`}>{i.purchaseOrderNo}</Link><br /><span className={styles.muted}>{i.supplierNm}, {i.incotermsCd}</span></td><th scope="row">{name(i)}</th><td className={table.num}>{i.currencyCd} {fine(i.unitPriceAmt)}</td><td className={table.num}>{num(i.shippedQty)}</td><td className={table.num}>{num(i.plannedQty)}</td><td className={table.num}>{num(i.planReceivedQty)}</td></tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className={form.small}>예정과 입고는 그 발주 줄 전체의 수량이라 다른 배에 실린 것도 들어 있습니다.</p>
      </SectionCard>
      <SectionCard title="통관">
        {!declared ? <p className={styles.muted}>아직 수입신고를 적지 않았습니다.</p> : (
          <>
            <InfoList rows={[
              ["수입신고번호", s.importDeclarationNo], ["신고일", date(s.declaredDt)], ["수리일", date(s.clearedDt)], ["관세사", s.customsBrokerNm ?? "-"], ["과세환율", `1 ${s.items[0]?.currencyCd ?? ""} = ${fine(s.customsExchangeRateVal)}원`], ["수입세금계산서", s.importTaxInvoiceNo ?? "-"],
            ]} />
            <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="합계 비교">
              <table className={table.table}>
                <thead><tr><th scope="col">합계</th><th scope="col" className={table.num}>신고필증</th><th scope="col" className={table.num}>상품 합계</th><th scope="col" className={table.num}>차이</th></tr></thead>
                <tbody>{rows.map((r) => <tr key={r.t}><th scope="row">{r.t}</th><td className={table.num}>{won(r.head)}</td><td className={table.num}>{won(r.sum)}</td><td className={table.num}>{r.diff === 0 ? "0원" : <span className={table.badgeStrong}>{r.diff > 0 ? "+" : ""}{won(r.diff)}</span>}</td></tr>)}</tbody>
              </table>
            </div>
            <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="상품별 관세">
              <table className={table.table}>
                <thead><tr><th scope="col">상품</th><th scope="col">세번과 관세율</th><th scope="col" className={table.num}>과세가격</th><th scope="col">과세가격의 구성</th><th scope="col" className={table.num}>관세</th><th scope="col" className={table.num}>부가세</th><th scope="col" className={table.num}>세율로 계산한 값과의 차이</th></tr></thead>
                <tbody>
                  {s.items.map((i) => i.customsValueKrwAmt == null ? <tr key={i.cargoShipmentItemId}><th scope="row">{name(i)}</th><td colSpan={6}><span className={table.badgeStrong}>아직 적지 않음</span></td></tr> : (
                    <tr key={i.cargoShipmentItemId}>
                      <th scope="row">{name(i)}</th><td>{i.hsCodeNo}, {i.customsDutyRt}%<br /><span className={styles.muted}>{i.dutyRateEvidenceCn}</span></td><td className={table.num}>{won(i.customsValueKrwAmt)}</td>
                      <td>대가 {num(i.goodsCustomsAmt)} + 운임 {num(i.freightCustomsAmt)} + 보험료 {num(i.insuranceCustomsAmt)} + 사급 자재 {num(i.providedMaterialCustomsAmt)} + 기타 {num(i.otherCustomsAmt)}</td><td className={table.num}>{won(i.customsDutyAmt)}</td><td className={table.num}>{won(i.importVatAmt)}</td>
                      <td className={table.num}>{i.dutyDifferenceAmt ? <span className={table.badgeStrong}>{i.dutyDifferenceAmt > 0 ? "+" : ""}{won(i.dutyDifferenceAmt)}</span> : "0원"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        )}
      </SectionCard>
      <SectionCard title="부대비 청구" tools={write && <button type="button" className={styles.toolSmall} onClick={show("charge")}>청구 등록</button>}>
        <ChargeTable rows={s.charges} write={write} onDone={setNotice} />
      </SectionCard>
      {open === "transport" ? <TransportDialog s={s} {...close} /> : open === "correct" ? <CorrectShipmentDialog s={s} {...close} /> : open === "arrive" ? <ArriveCargoDialog s={s} {...close} /> : open === "clear" ? <ClearDialog s={s} {...close} /> : open === "charge" && <ChargeDialog target={{ cargoShipmentId: s.cargoShipmentId, name: s.billOfLadingNo }} {...close} />}
    </>
  );
}
