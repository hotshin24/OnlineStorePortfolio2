import { useState } from "react";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { PostcodeDialog } from "../../components/ui/PostcodeDialog";
import { BOX_SIZE, COUNT_METHOD, DELIVERY_PLACE, EXCESS_HANDLING, PICKUP_CANCEL_CHOICE } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { num } from "../../lib/format";
import {
  bookPickup, cancelBooking,
  checkBooking, createPickup, lineName, cancelPickupRequest, changeSender, closeNotBooked, confirmLoss, correctCount, countBox, handleExcess, inputArrival, pickupItemName, qtyOf, resendBooking, resolveDifference,
  usePickupAction, type Acted, type BookResult, type PickupBox,
} from "../../lib/pickups";
import type { Row } from "../../lib/orders";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Pickups.module.css";

// 회수 처리 창 (22번, 태그 트리 03 3-4). 행 버전은 늘 지금 읽은 행의 것을 보낸다: 409 뒤 상세를 다시 읽으면 창은 그대로 두고 새 버전으로 다시 보낼 수 있다.
type Props = { onClose: () => void; onDone: (text: string) => void };
const TEXT_MAX = 167;

const Qty = ({ name, value, onChange }: { name: string; value: string; onChange: (v: string) => void }) => (
  <input className={`${form.control} ${styles.qty}`} inputMode="numeric" autoComplete="off" aria-label={name} value={value} onChange={(e) => onChange(e.target.value)} />
);

/** 까닭만 받는 처리 넷: 회수 취소, 접수 취소, 접수되지 않음으로 닫기 */
export function ReasonDialog({ kind, id, rowVersion, onClose, onDone }: Props & { kind: "cancel" | "cancelBooking" | "notBooked"; id: number; rowVersion: number }) {
  const [reason, setReason] = useState("");
  const [code, setCode] = useState("");
  const [sure, setSure] = useState(false);
  const choice = kind === "notBooked" ? null : PICKUP_CANCEL_CHOICE[kind];
  const t = {
    cancel: { title: "회수 취소", ok: "되돌릴 수 없게 취소", lead: "이 회수를 끝냅니다. 주소나 날짜만 바꾸려면 창을 닫고 [접수 취소]를 쓰세요. 다른 반품과 한 박스로 접수했으면 취소한 상품을 박스에서 빼 달라고 고객에게 알려 주세요.", done: "회수를 취소했습니다.", run: () => cancelPickupRequest(id, { reasonCd: code, reasonDesc: reason.trim(), rowVersion }) },
    cancelBooking: { title: "접수 취소", ok: "접수 취소", lead: "택배사 접수를 취소하고 회수를 접수 대기로 돌립니다.", done: "택배 접수를 취소했습니다.", run: () => cancelBooking(id, code, reason.trim()) },
    notBooked: { title: "접수되지 않음으로 닫기", ok: "닫기 확정", lead: "택배사에 접수가 없다는 것을 직접 확인했을 때만 쓰세요. 잘못 닫으면 기사가 두 번 갈 수 있습니다.", done: "접수되지 않은 것으로 닫았습니다.", run: () => closeNotBooked(id, reason.trim()) },
  }[kind];
  const m = usePickupAction(t.run, () => onDone(t.done));
  return (
    <FormDialog id="pickup-reason" title={t.title} okText={t.ok} ok={reason.trim() !== "" && (!choice || code !== "") && (kind !== "cancel" || sure)} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{t.lead}</p>
      {choice && <SelectField label="취소 사유 (필수)" value={code} onChange={setCode} list={choice} empty="고르세요" />}
      {kind === "cancel" && code === "CUSTOMER_SEND" && <p className={form.small}>반품 신청은 그대로 두고 고객이 직접 보내는 것으로 바뀝니다. 물건이 오면 [반품 확인]으로 받습니다.</p>}
      {kind === "cancel" && <label className={form.check}><input type="checkbox" checked={sure} onChange={(e) => setSure(e.target.checked)} />이 반품은 택배로 다시 회수할 수 없다는 것을 확인했습니다</label>}
      <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={TEXT_MAX} />
    </FormDialog>
  );
}

export function ArrivalDialog({ box, onClose, onDone }: Props & { box: PickupBox }) {
  const [at, setAt] = useState("");
  const [basis, setBasis] = useState("");
  const m = usePickupAction(() => inputArrival(Number(box.PICKUP_WAYBILL_ID), { arrivedAt: `${at}:00`, basis: basis.trim(), rowVersion: Number(box.ROW_VER) }), () => onDone("박스 도착을 넣었습니다. 이어서 수량을 세어 주세요."));
  return (
    <FormDialog id="pickup-arrival" title={`도착 입력 · ${box.TRACKING_NO}`} okText="도착 입력" ok={at !== "" && basis.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={form.small}>첫 박스가 도착한 날부터 환급 기한을 셉니다. 실제로 받은 때를 적으세요.</p>
      <label className={form.field}>
        <span>도착 일시 (필수)</span>
        <input type="datetime-local" className={form.control} value={at} onChange={(e) => setAt(e.target.value)} />
      </label>
      <MemoField label="무엇을 보고 확인했나요 (필수)" value={basis} onChange={setBasis} maxLength={TEXT_MAX} />
    </FormDialog>
  );
}

/** 수량 세기: 빈칸으로 시작하고 0도 직접 적는다. 그사이 다른 사람이 셌으면 덮어쓰지 않고 센 결과를 보인다 */
export function CountDialog({ box, items, onClose, onDone }: Props & { box: PickupBox; items: Acted[] }) {
  const [method, setMethod] = useState("BARCODE_SCAN");
  const [v, setV] = useState<Record<string, { counted: string; damaged: string }>>({});
  const id = (l: Row) => String(l.PICKUP_REQUEST_ITEM_ID);
  const of = (l: Row) => v[id(l)] ?? { counted: "", damaged: "" };
  const put = (l: Row, p: object) => setV((x) => ({ ...x, [id(l)]: { ...of(l), ...p } }));
  const already = box.lines.some((l) => l.COUNTED_QTY != null);
  const rows = box.lines.map((l) => ({ pickupRequestItemId: Number(l.PICKUP_REQUEST_ITEM_ID), countedQty: qtyOf(of(l).counted), damagedQty: qtyOf(of(l).damaged) }));
  const ok = !already && rows.every((r) => r.countedQty !== null && r.damagedQty !== null && r.damagedQty <= r.countedQty);
  const m = usePickupAction(
    () => countBox(Number(box.PICKUP_WAYBILL_ID), { methodCd: method, lines: rows.map((r) => ({ ...r, countedQty: r.countedQty!, damagedQty: r.damagedQty! })), rowVersion: Number(box.ROW_VER) }),
    () => onDone("센 수량을 저장했습니다."),
  );
  return (
    <FormDialog id="pickup-count" title={`수량 세기 · ${box.TRACKING_NO}`} okText="저장" ok={ok} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)} wide>
      {already && <p className={form.notice} role="status">다른 사람이 먼저 셌습니다. 아래 "이미 센 수량"을 확인하세요. 다르면 창을 닫고 [센 수량 정정]을 쓰세요.</p>}
      <p className={styles.lead}>담기로 한 수량이 아니라 <b>실제로 든 수량</b>을 적으세요. 없으면 0을 적습니다.</p>
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th>상품</th><th className={table.num}>담기로</th><th className={table.num}>센 수량</th><th className={table.num}>그중 훼손</th>{already && <th className={table.num}>이미 센 수량</th>}</tr></thead>
          <tbody>
            {box.lines.map((l) => {
              const name = lineName(l, items);
              return (
                <tr key={id(l)}>
                  <td>{name}</td>
                  <td className={table.num}>{num(l.BOOKED_QTY)}</td>
                  <td className={table.num}><Qty name={`${name} 센 수량`} value={of(l).counted} onChange={(x) => put(l, { counted: x })} /></td>
                  <td className={table.num}><Qty name={`${name} 훼손 수량`} value={of(l).damaged} onChange={(x) => put(l, { damaged: x })} /></td>
                  {already && <td className={table.num}>{num(l.COUNTED_QTY)}</td>}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <SelectField label="세는 방법" value={method} onChange={setMethod} list={COUNT_METHOD} />
      {!ok && !already && <p className={form.small}>모든 칸을 적어야 저장할 수 있습니다. 훼손 수량은 센 수량보다 많을 수 없습니다.</p>}
    </FormDialog>
  );
}

export function CorrectDialog({ box, line, name, onClose, onDone }: Props & { box: PickupBox; line: Acted; name: string }) {
  const [qty, setQty] = useState("");
  const [reason, setReason] = useState("");
  const q = qtyOf(qty);
  const same = q !== null && q === Number(line.COUNTED_QTY);
  const m = usePickupAction(() => correctCount(Number(box.PICKUP_WAYBILL_ID), Number(line.PICKUP_REQUEST_ITEM_ID), { countedQty: q!, reason: reason.trim(), rowVersion: Number(line.ROW_VER) }), () => onDone("센 수량을 정정했습니다."));
  return (
    <FormDialog id="pickup-correct" title="센 수량 정정" okText="정정" ok={q !== null && !same && reason.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{name} · 지금 센 수량 <b>{num(line.COUNTED_QTY)}</b></p>
      <label className={form.field}>
        <span>바른 수량</span>
        <Qty name="바른 수량" value={qty} onChange={setQty} />
      </label>
      {same && <p className={form.small}>지금 값과 같습니다.</p>}
      <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={TEXT_MAX} />
      <p className={form.small}>바로 앞 값만 화면에 남습니다. 두 번 고치면 처음 센 값은 보이지 않습니다.</p>
    </FormDialog>
  );
}

/** 철회한 상품이면 판단 근거가 꼭 있어야 한다. 서버도 비면 400 (16번) */
export function DifferenceDialog({ box, line, name, withdrawn, onClose, onDone }: Props & { box: PickupBox; line: Acted; name: string; withdrawn: boolean }) {
  const [reason, setReason] = useState("");
  const [v, setV] = useState({ lost: "", notPacked: "", other: "" });
  const [lost, notPacked, other] = [qtyOf(v.lost), qtyOf(v.notPacked), qtyOf(v.other)];
  const short = Number(line.SHORTAGE_QTY ?? 0);
  const full = lost !== null && notPacked !== null && other !== null;
  const sum = (lost ?? 0) + (notPacked ?? 0) + (other ?? 0);
  const m = usePickupAction(
    () => resolveDifference(Number(box.PICKUP_WAYBILL_ID), Number(line.PICKUP_REQUEST_ITEM_ID), { courierLostQty: lost!, notPackedQty: notPacked!, otherBoxQty: other!, reason: reason.trim() || null, rowVersion: Number(line.ROW_VER) }),
    () => onDone("부족한 까닭을 확정했습니다."),
  );
  const cell = (k: keyof typeof v, text: string) => (
    <label className={form.field}>
      <span>{text}</span>
      <Qty name={text} value={v[k]} onChange={(x) => setV((y) => ({ ...y, [k]: x }))} />
    </label>
  );
  return (
    <FormDialog id="pickup-difference" title="차이 확정" okText="확정" ok={full && sum === short && (!withdrawn || reason.trim() !== "")} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{name} · 담기로 {num(line.BOOKED_QTY)}, 센 수량 {num(line.COUNTED_QTY)}, <b>부족 {num(line.SHORTAGE_QTY)}</b></p>
      <div className={own.three}>
        {cell("lost", "택배사 분실")}
        {cell("notPacked", "고객 미동봉")}
        {cell("other", "다른 박스에서 나옴")}
      </div>
      <p className={form.small} role="status">합계 {sum} / 부족 {short}{full && sum !== short && " · 합계가 부족 수량과 같아야 확정할 수 있습니다."}</p>
      {withdrawn && <p className={form.notice}>고객이 철회한 상품입니다. 박스에 들어 있었는지 회수 기록과 증거를 보고 정하세요.</p>}
      <MemoField label={withdrawn ? "판단 근거 (필수)" : "판단 근거"} value={reason} onChange={setReason} maxLength={TEXT_MAX} />
      <p className={form.small}>책임을 정하는 일이라 확정한 사람이 기록에 남습니다.</p>
    </FormDialog>
  );
}

export function LossDialog({ box, items, onClose, onDone }: Props & { box: PickupBox; items: Acted[] }) {
  const m = usePickupAction(() => confirmLoss(Number(box.PICKUP_WAYBILL_ID), Number(box.ROW_VER)), () => onDone("박스를 분실로 확정했습니다."));
  return (
    <FormDialog id="pickup-loss" title={`박스 분실로 확정 · ${box.TRACKING_NO}`} okText="분실로 확정" ok busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>이 박스는 센 수량 0으로 남습니다. 택배사에 분실을 확인한 뒤 확정하세요.</p>
      <ul className={form.small}>
        {box.lines.map((l) => <li key={String(l.PICKUP_REQUEST_ITEM_ID)}>{lineName(l, items)} {num(l.BOOKED_QTY)}개</li>)}
      </ul>
    </FormDialog>
  );
}

export function ExcessDialog({ item, onClose, onDone }: Props & { item: Acted }) {
  const [cd, setCd] = useState("");
  const m = usePickupAction(() => handleExcess(Number(item.PICKUP_REQUEST_ITEM_ID), { handlingCd: cd, rowVersion: Number(item.ROW_VER) }), () => onDone("초과 상품의 처리를 정했습니다."));
  return (
    <FormDialog id="pickup-excess" title="초과 상품 처리" okText="처리" ok={cd !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>{pickupItemName(item)} · 요청하지 않은 {num(item.EXCESS_ARRIVED_QTY)}개는 고객의 물건입니다.</p>
      <fieldset className={form.fieldset}>
        <legend className={form.legend}>어떻게 할까요</legend>
        <div className={styles.checkList}>
          {EXCESS_HANDLING.map(([code, text]) => (
            <label key={code} className={form.check}>
              <input type="radio" name="excess" checked={cd === code} onChange={() => setCd(code)} />
              {text}
            </label>
          ))}
        </div>
      </fieldset>
    </FormDialog>
  );
}

type BoxDraft = { size: string; qty: Record<string, string> };

const BOOK_TEXT = {
  book: { title: "택배 접수", ok: "접수", lead: "박스마다 송장번호를 하나씩 받습니다. 접수한 수량은 나중에 고칠 수 없습니다." },
  resend: { title: "같은 접수 다시 보내기", ok: "다시 보내기", lead: "택배사에 접수가 없을 때만 다시 보냅니다. 보내기 전에 서버가 한 번 더 확인합니다." },
  check: { title: "박스 구성을 넣어 접수 결과 확인", ok: "확인", lead: "택배사는 접수를 받았지만 박스에 무엇을 담았는지는 알려 주지 않았습니다. 접수할 때 담았던 그대로 적으세요." },
};

/** 택배 접수, 다시 보내기, 박스 구성을 넣은 결과 확인. 접수할 수 있는 수량은 서버 값(BOOKABLE_QTY) */
export function BookDialog({ kind, targetId, items, onClose, onDone }: Omit<Props, "onDone"> & { kind: keyof typeof BOOK_TEXT; /** 접수면 회수 번호, 아니면 접수 번호 */ targetId: number; items: Row[]; onDone: (r: BookResult) => void }) {
  const list = items.filter((i) => Number(i.BOOKABLE_QTY ?? 0) > 0);
  const others = [...new Set(list.filter((i) => i.OTHER_REQUEST_YN === "Y").map((i) => String(i.PICKUP_REQUEST_ID)))];
  const id = (i: Row) => String(i.PICKUP_REQUEST_ITEM_ID);
  const [boxes, setBoxes] = useState<BoxDraft[]>([{ size: "MEDIUM", qty: Object.fromEntries(list.map((i) => [id(i), String(i.BOOKABLE_QTY)])) }]);
  const edit = (n: number, p: Partial<BoxDraft>) => setBoxes((b) => b.map((x, i) => (i === n ? { ...x, ...p } : x)));
  // 빈칸은 그 박스에 담지 않음(0)
  const q = (b: BoxDraft, i: Row) => ((b.qty[id(i)] ?? "").trim() === "" ? 0 : qtyOf(b.qty[id(i)]));
  const valid = boxes.every((b) => list.every((i) => q(b, i) !== null) && list.some((i) => q(b, i)! > 0));
  const over = list.filter((i) => boxes.reduce((s, b) => s + (q(b, i) ?? 0), 0) > Number(i.BOOKABLE_QTY));
  const body = () => boxes.map((b) => ({ boxSizeCd: b.size, lines: list.filter((i) => q(b, i)! > 0).map((i) => ({ pickupRequestItemId: Number(i.PICKUP_REQUEST_ITEM_ID), qty: q(b, i)! })) }));
  const [overReason, setOverReason] = useState("");   // 다시 접수할 수 있는 수를 다 쓴 뒤의 까닭 (DC-267 A)
  const m = usePickupAction(() => (kind === "book" ? bookPickup(targetId, body(), overReason.trim() || undefined) : (kind === "resend" ? resendBooking : checkBooking)(targetId, body())), onDone);
  const [limited, setLimited] = useState(false);
  if (!limited && isApiError(m.error) && m.error.code === "PICKUP_RETRY_LIMIT") setLimited(true);
  return (
    <FormDialog id="pickup-book" title={BOOK_TEXT[kind].title} okText={BOOK_TEXT[kind].ok} ok={list.length > 0 && valid && over.length === 0 && (!limited || overReason.trim() !== "")} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)} wide>
      <p className={styles.lead}>{BOOK_TEXT[kind].lead}</p>
      {others.length > 0 && <p className={form.small}>함께 접수한 회수 {others.map((x) => `#${x}`).join(", ")}의 상품도 있습니다. 모두 담아야 합니다.</p>}
      {boxes.map((b, n) => (
        <fieldset key={n} className={own.box}>
          <legend className={form.legend}>박스 {n + 1}</legend>
          <SelectField label="규격" value={b.size} onChange={(v) => edit(n, { size: v })} list={BOX_SIZE} />
          <table className={table.table}>
            <thead><tr><th>상품</th><th className={table.num}>접수할 수 있음</th><th className={table.num}>이 박스</th></tr></thead>
            <tbody>
              {list.map((i) => (
                <tr key={id(i)}>
                  <td>{lineName(i, items)}</td>
                  <td className={table.num}>{num(i.BOOKABLE_QTY)}</td>
                  <td className={table.num}><Qty name={`박스 ${n + 1} ${lineName(i, items)}`} value={b.qty[id(i)] ?? ""} onChange={(v) => edit(n, { qty: { ...b.qty, [id(i)]: v } })} /></td>
                </tr>
              ))}
            </tbody>
          </table>
          {boxes.length > 1 && <button type="button" className={form.textLink} onClick={() => setBoxes((x) => x.filter((_, i) => i !== n))}>박스 {n + 1} 빼기</button>}
        </fieldset>
      ))}
      <button type="button" className={styles.tool} onClick={() => setBoxes((b) => [...b, { size: "MEDIUM", qty: {} }])}>박스 더하기</button>
      {over.length > 0 && <p className={form.alert} role="alert">{over.map((i) => lineName(i, items)).join(", ")}: 박스에 담은 합계가 접수할 수 있는 수량보다 많습니다.</p>}
      {limited && (
        <>
          <p className={form.notice}>다시 접수할 수 있는 수를 모두 썼습니다. 고객과 방문 날짜를 확인한 뒤 까닭을 적으면 한 번 더 접수합니다.</p>
          <MemoField label="그래도 접수하는 까닭 (필수)" value={overReason} onChange={setOverReason} maxLength={TEXT_MAX} />
        </>
      )}
    </FormDialog>
  );
}

/** 회수지 바꾸기: 지금 값은 가려져 있어 채우지 않고 모두 새로 쓴다 */
export function SenderDialog({ request, onClose, onDone }: Props & { request: Row }) {
  const [a, setA] = useState({ name: "", mobilePhone: "", postalCode: "", roadAddress: "", lotNumberAddress: null as string | null, legalDongCd: null as string | null, detailAddress: "", placeCd: "DOOR", requestNote: "" });
  const [zip, setZip] = useState(false);
  const put = (p: Partial<typeof a>) => setA((x) => ({ ...x, ...p }));
  const mobile = a.mobilePhone.replace(/\D/g, "");
  const m = usePickupAction(
    () => changeSender(Number(request.PICKUP_REQUEST_ID), { ...a, name: a.name.trim(), mobilePhone: mobile, detailAddress: a.detailAddress.trim(), requestNote: a.requestNote.trim() || null, rowVersion: Number(request.ROW_VER) }),
    () => onDone("회수지를 바꿨습니다."),
  );
  const text = (k: "name" | "mobilePhone" | "detailAddress" | "requestNote", label: string, max: number) => (
    <label className={form.field}>
      <span>{label}</span>
      <input className={form.control} maxLength={max} value={a[k]} onChange={(e) => put({ [k]: e.target.value })} autoComplete="off" />
    </label>
  );
  return (
    <>
      <FormDialog id="pickup-sender" title="회수지 바꾸기" okText="바꾸기" ok={a.name.trim() !== "" && /^01\d{8,9}$/.test(mobile) && a.postalCode !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
        <p className={form.small}>지금 값은 가려져 있어 채우지 않습니다. 모든 칸을 새로 적으세요.</p>
        <div className={styles.pair}>
          {text("name", "보내는 사람 (필수)", 50)}
          {text("mobilePhone", "휴대폰 (필수)", 13)}
        </div>
        <div className={styles.zip}>
          <label className={form.field}>
            <span>우편번호 (필수)</span>
            <input className={form.control} readOnly value={a.postalCode} />
          </label>
          <button type="button" className={styles.toolSmall} onClick={() => setZip(true)}>우편번호 찾기</button>
        </div>
        {a.roadAddress && <p className={form.small}>{a.roadAddress}</p>}
        {text("detailAddress", "상세 주소", 60)}
        <SelectField label="회수 장소" value={a.placeCd} onChange={(v) => put({ placeCd: v })} list={DELIVERY_PLACE} />
        {text("requestNote", "기사에게 전할 말", 100)}
      </FormDialog>
      <PostcodeDialog
        open={zip}
        onClose={() => setZip(false)}
        onPick={(r) => {
          put({ postalCode: r.postalCode, roadAddress: r.roadAddr, lotNumberAddress: r.lotNumberAddr || null, legalDongCd: r.legalDongCd || null });
          setZip(false);
        }}
      />
    </>
  );
}

/** 승인된 반품 신청으로 회수 요청 만들기. 회수지는 서버가 주문의 배송지를 복사한다 */
export function CreateDialog({ claimNo: first, onClose, onDone }: Omit<Props, "onDone"> & { claimNo: string; onDone: (pickupRequestId: number) => void }) {
  const [a, setA] = useState({ claimNo: first, desired: "", note: "" });
  const put = (p: Partial<typeof a>) => setA((x) => ({ ...x, ...p }));
  const m = usePickupAction(
    () => createPickup({ claimNo: a.claimNo.trim(), desiredPickupDt: a.desired || null, requestNote: a.note.trim() || null }),
    (r) => onDone(r.pickupRequestId),
  );
  return (
    <FormDialog id="pickup-create" title="회수 요청 만들기" okText="만들기" ok={a.claimNo.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={styles.lead}>승인된 반품 신청 하나에 회수 요청을 하나 만듭니다. 가지러 갈 주소는 주문의 배송지입니다. 다르면 만든 뒤 [회수지 바꾸기]를 쓰세요.</p>
      <label className={form.field}>
        <span>반품 신청 번호 (필수)</span>
        <input className={form.control} value={a.claimNo} onChange={(e) => put({ claimNo: e.target.value })} autoComplete="off" placeholder="C20261222-482913" />
      </label>
      <label className={form.field}>
        <span>고객이 바라는 방문일</span>
        <input type="date" className={form.control} value={a.desired} onChange={(e) => put({ desired: e.target.value })} />
      </label>
      <label className={form.field}>
        <span>기사에게 전할 말</span>
        <input className={form.control} maxLength={100} value={a.note} onChange={(e) => put({ note: e.target.value })} autoComplete="off" />
      </label>
    </FormDialog>
  );
}
