import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { COUPON_PACK_ITEM_STOP, COUPON_PACK_STOP, COUPON_PACK_TYPE, label } from "../../config/codes";
import { fetchPack, fetchPacks, packCall, savePack, usePackAction, type CouponPack, type PackDetail, type PackItem } from "../../lib/discounts";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { DiscountTabs } from "./DiscountTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import split from "../../components/ui/Split.module.css";
import table from "../../components/ui/Table.module.css";

// 쿠폰팩 (22번, 태그 트리 05 3-7, PM-184 A, 서버 20번): 목록 + 상세. 기간과 장수의 규칙, 누가 확인할 수 있는지는 서버가 저장할 때 다시 본다.
type Open = { k: "new" | "edit" | "start" | "stop" | "delete" | "addItem" } | { k: "editItem" | "verify" | "shorten" | "stopItem"; id: number } | null;
const packState = (p: CouponPack) => (p.useYn === "Y" ? "사용 중" : p.useYn === "N" ? "중지" : "사용 전");

export function CouponPackPage() {
  const { data: me } = useMe();
  const write = can(me, "PRM_DISCOUNT_POLICY", "WRITE");
  const [q, setQ] = useSearchParams();
  const no = q.get("no") ?? "", type = q.get("type") ?? "";
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["couponPacks", type], queryFn: () => fetchPacks(new URLSearchParams(type ? { type } : {})) });
  const one = useQuery({ queryKey: ["couponPack", no], queryFn: () => fetchPack(no), enabled: no !== "" });
  const set = (k: string, v: string) => { const n = new URLSearchParams(q); if (v) n.set(k, v); else n.delete(k); setQ(n); };
  const d = one.data, item = open && "id" in open ? d?.items.find((i) => i.couponPackItemId === open.id) : undefined;
  const done = (text: string) => { setNotice(text); setOpen(null); };
  const p = d && { d, onClose: () => setOpen(null), onDone: done };
  return (
    <>
      <div className={styles.countRow}>
        <h1 className={styles.title}>할인·쿠폰</h1>
        {write && <button type="button" className={styles.search} onClick={() => setOpen({ k: "new" })}>쿠폰팩 등록</button>}
      </div>
      <DiscountTabs />
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <div className={split.grid}>
        <section aria-label="쿠폰팩 목록">
          <SelectField label="유형" value={type} onChange={(v) => set("type", v)} list={COUPON_PACK_TYPE} empty="전체" />
          <div className={`${table.wrap} ${styles.gapTop}`} tabIndex={0} role="region" aria-label="쿠폰팩">
            <table className={table.table}>
              <thead><tr><th>번호와 이름</th><th>유형</th><th>상태</th></tr></thead>
              <tbody>
                {list.isPending && <LoadingRow cols={3} />}
                {list.isError && <tr><td colSpan={3} className={table.empty}>{errorText(list.error)}</td></tr>}
                {list.data?.length === 0 && <tr><td colSpan={3} className={table.empty}>조건에 맞는 쿠폰팩이 없습니다.</td></tr>}
                {list.data?.map((x) => (
                  <tr key={x.couponPackNo} className={x.couponPackNo === no ? split.selected : undefined}>
                    <td><button type="button" className={form.textLink} aria-current={x.couponPackNo === no ? "true" : undefined} onClick={() => { setNotice(""); set("no", x.couponPackNo); }}>{x.managementNm}</button><div className={styles.muted}>{x.couponPackNo}{x.gradeCds && ` · ${x.gradeCds}`}</div></td>
                    <td className={table.nowrap}>{label(COUPON_PACK_TYPE, x.couponPackTypeCd)}</td>
                    <td className={table.nowrap}><span className={table.badge}>{packState(x)}</span></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
        <section className={split.detail} aria-label="쿠폰팩 상세">
          {!no ? <p className={styles.muted}>목록에서 쿠폰팩을 고르세요.</p> : !d ? (one.isError ? <p className={form.alert} role="alert">{errorText(one.error)}</p> : <Loading />) : <Detail d={d} write={write} myId={me?.adminUserId} onOpen={setOpen} />}
        </section>
      </div>
      {open?.k === "new" && <PackDialog onClose={() => setOpen(null)} onDone={(text, r) => { done(text); if (r) set("no", r.pack.couponPackNo); }} />}
      {p && open?.k === "edit" && <PackDialog pack={p.d.pack} onClose={p.onClose} onDone={done} />}
      {p && open?.k === "start" && <StartDialog {...p} />}
      {p && open?.k === "stop" && <StopDialog {...p} />}
      {p && open?.k === "delete" && <DeleteDialog {...p} onDone={(t) => { done(t); set("no", ""); }} />}
      {p && open?.k === "addItem" && <ItemDialog {...p} />}
      {p && item && open?.k === "editItem" && <ItemDialog {...p} item={item} />}
      {p && item && open?.k === "verify" && <VerifyDialog {...p} item={item} />}
      {p && item && open?.k === "shorten" && <ShortenDialog {...p} item={item} />}
      {p && item && open?.k === "stopItem" && <StopItemDialog {...p} item={item} />}
    </>
  );
}

function Detail({ d, write, myId, onOpen }: { d: PackDetail; write: boolean; myId?: number; onOpen: (o: Open) => void }) {
  const p = d.pack;
  const btn = (text: string, o: Open, name?: string) => write && <button type="button" className={styles.toolSmall} aria-label={name} onClick={() => onOpen(o)}>{text}</button>;
  return (
    <>
      <h2 className={styles.title}>{p.managementNm} <span className={table.badge}>{packState(p)}</span></h2>
      <SectionCard title="기본" tools={<>{btn("고치기", { k: "edit" })}{p.useYn !== "Y" && btn("사용 시작", { k: "start" })}{p.useYn === "Y" && btn("사용 중지", { k: "stop" })}{p.useYn === "N" && btn("지우기", { k: "delete" })}</>}>
        <InfoList rows={[
          ["번호", p.couponPackNo], ["유형", label(COUPON_PACK_TYPE, p.couponPackTypeCd)], ["고객 표시 이름", p.customerDisplayNm], ["설명", p.couponPackDesc ?? "없음"], ["받았다는 알림", p.issueNotificationYn === "Y" ? "보냄" : "보내지 않음"], ["담당", p.responsibleAdminNm ?? "정하지 않음"],
          ...(p.couponPackTypeCd === "GRADE_MONTHLY" ? [["이 팩을 받는 등급", p.gradeCds ?? "아직 없음"] as [string, string]] : []),
          ...(p.stoppedAt ? [["중지", `${dateTime(p.stoppedAt)} · ${label(COUPON_PACK_STOP, p.stopReasonCd)}${p.stopDetailDesc ? ` · ${p.stopDetailDesc}` : ""}`] as [string, string]] : []),
        ]} />
      </SectionCard>
      <SectionCard title="구성" tools={btn("구성 더하기", { k: "addItem" })}>
        <p className={form.small}>구성을 넣거나 고친 사람이 아닌 관리자가 확인해야 발급됩니다. 고치면 확인이 풀립니다.</p>
        {d.items.length === 0 ? <p className={styles.muted}>구성이 없습니다.</p> : (
          <div className={table.wrap} tabIndex={0} role="region" aria-label="쿠폰팩 구성">
            <table className={table.table}>
              <thead><tr><th>쿠폰</th><th>적용 기간</th><th>장수와 때</th><th>확인</th>{write && <th>처리</th>}</tr></thead>
              <tbody>{d.items.map((i) => {
                const o = (k: "editItem" | "verify" | "shorten" | "stopItem"): Open => ({ k, id: i.couponPackItemId });
                return (
                  <tr key={i.couponPackItemId}>
                    <td><Link to={`/discounts/${i.discountPolicyNo}`}>{i.policyDisplayNm}</Link><div className={styles.muted}>{i.discountPolicyNo}</div></td>
                    <td className={table.nowrap}>{date(i.applyStartDt)}<div className={styles.muted}>~ {i.applyEndDt ? date(i.applyEndDt) : "정하지 않음"}</div></td>
                    <td className={table.nowrap}>{num(i.issueQty)}장{i.issueDelayDayCnt > 0 && <div className={styles.muted}>{i.issueDelayDayCnt}일 뒤</div>}{i.firstIssuedAt && <div className={styles.muted}>발급 시작함</div>}</td>
                    <td>{i.stoppedAt ? <span className={table.badge}>중지 · {label(COUPON_PACK_ITEM_STOP, i.stopReasonCd)}</span> : i.verifiedAt ? <>{i.verifiedByAdminNm ?? "-"}<div className={styles.muted}>{dateTime(i.verifiedAt)}</div></> : <><span className={table.badgeStrong}>확인 전</span><div className={styles.muted}>등록 {i.registeredByAdminNm ?? "-"}</div></>}</td>
                    {write && <td>{!i.stoppedAt && <div className={styles.rowTools}>
                      {!i.verifiedAt && (i.registeredByAdminUserId === myId ? <span className={form.small}>내가 넣은 구성이라 다른 관리자가 확인해야 합니다</span> : btn("확인", o("verify"), `${i.policyDisplayNm} 확인`))}
                      {i.firstIssuedAt ? btn("종료일 앞당기기", o("shorten"), `${i.policyDisplayNm} 종료일 앞당기기`) : btn("고치기", o("editItem"), `${i.policyDisplayNm} 고치기`)}
                      {btn("중지", o("stopItem"), `${i.policyDisplayNm} 중지`)}
                    </div>}</td>}
                  </tr>
                );
              })}</tbody>
            </table>
          </div>
        )}
      </SectionCard>
    </>
  );
}

type Props = { d: PackDetail; onClose: () => void; onDone: (text: string) => void };
/** 창을 연 때의 판. 그사이 바뀌면 보이고 확인을 받은 뒤에만 보낸다 */
function useSeen(now: number) {
  const [seen, setSeen] = useState(now);
  const stale = now !== seen;
  return { ver: seen, stale, note: stale && <div className={form.alert} role="alert"><p>다른 관리자가 먼저 고쳤습니다. 뒤의 상세에서 바뀐 내용을 확인하세요.</p><button type="button" className={styles.toolSmall} onClick={() => setSeen(now)}>확인했습니다</button></div> };
}

function PackDialog({ pack, onClose, onDone }: { pack?: CouponPack; onClose: () => void; onDone: (text: string, r?: PackDetail) => void }) {
  const s = useSeen(pack?.rowVer ?? 0);
  const [type, setType] = useState(pack?.couponPackTypeCd ?? "");
  const [name, setName] = useState(pack?.managementNm ?? "");
  const [shown, setShown] = useState(pack?.customerDisplayNm ?? "");
  const [desc, setDesc] = useState(pack?.couponPackDesc ?? "");
  const [notify, setNotify] = useState(pack ? pack.issueNotificationYn === "Y" : true);
  const m = usePackAction(() => savePack(pack ?? null, s.ver, { typeCd: type, managementNm: name.trim(), customerDisplayNm: shown.trim(), desc: desc.trim() || null, issueNotification: notify, responsibleAdminUserId: pack?.responsibleAdminUserId ?? null }), (r) => onDone(pack ? "고쳤습니다." : "등록했습니다. 구성을 더하고 다른 관리자의 확인을 받으세요.", r));
  return (
    <FormDialog id="pack" title={pack ? "쿠폰팩 고치기" : "쿠폰팩 등록"} okText={pack ? "저장" : "등록"} ok={!s.stale && type !== "" && name.trim() !== "" && shown.trim() !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {s.note}
      <SelectField label="유형 (필수, 나중에 바꿀 수 없음)" value={type} onChange={setType} list={COUPON_PACK_TYPE} empty="고르세요" disabled={!!pack} />
      <label className={form.field}><span>관리 이름 (필수)</span><input className={form.control} value={name} maxLength={100} autoComplete="off" onChange={(e) => setName(e.target.value)} /></label>
      <label className={form.field}><span>고객 표시 이름 (필수)</span><input className={form.control} value={shown} maxLength={50} autoComplete="off" onChange={(e) => setShown(e.target.value)} /></label>
      <MemoField label="설명" value={desc} onChange={setDesc} maxLength={334} />
      <label className={form.check}><input type="checkbox" checked={notify} onChange={(e) => setNotify(e.target.checked)} />쿠폰을 받았다고 고객에게 알림</label>
    </FormDialog>
  );
}

/** 가입과 첫 구매 팩은 하나만 쓸 수 있어, 쓰는 팩이 있으면 그 팩을 멈추고 바꾼다는 확인을 받는다 */
function StartDialog({ d, onClose, onDone }: Props) {
  const p = d.pack, s = useSeen(p.rowVer), single = p.couponPackTypeCd !== "GRADE_MONTHLY";
  const { data, error } = useQuery({ queryKey: ["couponPacks", "active", p.couponPackTypeCd], queryFn: () => fetchPacks(new URLSearchParams({ type: p.couponPackTypeCd, useYn: "Y" })), enabled: single, gcTime: 0 });
  const old = single ? data?.find((x) => x.couponPackNo !== p.couponPackNo) : undefined;
  const [agreed, setAgreed] = useState("");   // 멈춰도 된다고 확인한 팩의 번호
  const m = usePackAction(() => packCall(p.couponPackNo, "start", { rowVer: s.ver, replacePackNo: old?.couponPackNo ?? null }), () => onDone(old ? `${old.managementNm}을(를) 멈추고 이 쿠폰팩을 쓰기 시작했습니다.` : "쓰기 시작했습니다."));
  return (
    <FormDialog id="pack-start" title="사용 시작" okText="사용 시작" ok={!s.stale && (!single || !!data) && (!old || agreed === old.couponPackNo)} busy={m.isPending} error={m.error ?? error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {s.note}
      <p className={styles.lead}>{p.couponPackTypeCd === "GRADE_MONTHLY" ? "이 팩을 받는 등급의 회원에게 매월 1일에 줍니다." : p.couponPackTypeCd === "JOIN" ? "이제부터 가입하는 회원에게 줍니다." : "이제부터 첫 구매를 한 회원에게 줍니다."} 다른 관리자가 확인한 구성만 발급됩니다.</p>
      {old && <label className={form.check}><input type="checkbox" checked={agreed === old.couponPackNo} onChange={(e) => setAgreed(e.target.checked ? old.couponPackNo : "")} />지금 쓰는 {old.managementNm} ({old.couponPackNo})을(를) 멈추고 바꿉니다</label>}
    </FormDialog>
  );
}

function StopDialog({ d, onClose, onDone }: Props) {
  const p = d.pack, s = useSeen(p.rowVer);
  const [why, setWhy] = useState("");
  const [detail, setDetail] = useState("");
  const m = usePackAction(() => packCall(p.couponPackNo, "stop", { rowVer: s.ver, reasonCd: why, detail: detail.trim() || null }), () => onDone("사용을 중지했습니다. 이미 준 쿠폰은 그대로입니다."));
  return (
    <FormDialog id="pack-stop" title="사용 중지" okText="중지" ok={!s.stale && why !== "" && (why !== "OTHER" || detail.trim() !== "")} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {s.note}
      <p className={styles.lead}>새로 주는 것을 멈춥니다. 이미 준 쿠폰은 기한까지 쓸 수 있습니다.</p>
      <SelectField label="까닭 (필수)" value={why} onChange={setWhy} list={COUPON_PACK_STOP.filter(([c]) => c !== "REPLACED")} empty="고르세요" />
      <MemoField label={why === "OTHER" ? "설명 (필수)" : "설명"} value={detail} onChange={setDetail} maxLength={334} />
    </FormDialog>
  );
}

function DeleteDialog({ d, onClose, onDone }: Props) {
  const p = d.pack, s = useSeen(p.rowVer);
  const m = usePackAction(() => packCall(p.couponPackNo, "delete", { rowVer: s.ver }), () => onDone("쿠폰팩을 지웠습니다."));
  return (
    <FormDialog id="pack-delete" title="쿠폰팩 지우기" okText="지우기" ok={!s.stale} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {s.note}
      <p className={styles.lead}>{p.managementNm} ({p.couponPackNo}). 이미 준 쿠폰은 그대로입니다. 회원 등급이 쓰는 팩은 지울 수 없습니다.</p>
    </FormDialog>
  );
}

const INT = /^\d{1,3}$/;
function ItemDialog({ d, item, onClose, onDone }: Props & { item?: PackItem }) {
  const p = d.pack, monthly = p.couponPackTypeCd === "GRADE_MONTHLY", s = useSeen(item?.rowVer ?? 0);
  const [policy, setPolicy] = useState(item?.discountPolicyNo ?? "");
  const [start, setStart] = useState(item?.applyStartDt ?? "");
  const [end, setEnd] = useState(item?.applyEndDt ?? "");
  const [qty, setQty] = useState(String(item?.issueQty ?? 1));
  const [delay, setDelay] = useState(String(item?.issueDelayDayCnt ?? 0));
  const [sort, setSort] = useState(String(item?.sortSn ?? d.items.length + 1));
  const body = () => ({ policyNo: policy.trim(), applyStartDt: start, applyEndDt: end || null, issueQty: Number(qty), issueDelayDayCnt: monthly ? 0 : Number(delay), sortSn: Number(sort) });
  const m = usePackAction(() => (item ? packCall(p.couponPackNo, `items/${item.couponPackItemId}`, { rowVer: s.ver, item: body() }, "PUT") : packCall(p.couponPackNo, "items", body())), () => onDone(item ? "구성을 고쳤습니다. 다른 관리자의 확인이 다시 필요합니다." : "구성을 더했습니다. 다른 관리자의 확인이 필요합니다."));
  const count = (text: string, v: string, on: (x: string) => void) => <label className={form.field}><span>{text}</span><input className={form.control} value={v} inputMode="numeric" maxLength={3} autoComplete="off" onChange={(e) => on(e.target.value)} /></label>;
  return (
    <FormDialog id="pack-item" title={item ? "구성 고치기" : "구성 더하기"} okText={item ? "저장" : "더하기"} ok={!s.stale && policy.trim() !== "" && start !== "" && INT.test(qty) && INT.test(delay) && INT.test(sort)} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {s.note}
      <label className={form.field}><span>쿠폰의 정책 번호 (필수)</span><input className={form.control} value={policy} autoComplete="off" onChange={(e) => setPolicy(e.target.value)} /></label>
      <div className={styles.pair}>
        <label className={form.field}><span>{monthly ? "적용 시작 (필수, 1일)" : "적용 시작 (필수)"}</span><input type="date" className={form.control} value={start} onChange={(e) => setStart(e.target.value)} /></label>
        <label className={form.field}><span>{monthly ? "적용 종료 (말일, 비우면 계속)" : "적용 종료 (비우면 계속)"}</span><input type="date" className={form.control} value={end} onChange={(e) => setEnd(e.target.value)} /></label>
      </div>
      <div className={styles.pair}>{count("한 사람에게 줄 장수 (필수)", qty, setQty)}{!monthly && count("며칠 뒤에 줄지 (0이면 바로)", delay, setDelay)}</div>
      {count("보이는 차례", sort, setSort)}
    </FormDialog>
  );
}

function VerifyDialog({ d, item: i, onClose, onDone }: Props & { item: PackItem }) {
  const s = useSeen(i.rowVer);
  const m = usePackAction(() => packCall(d.pack.couponPackNo, `items/${i.couponPackItemId}/verify`, { rowVer: s.ver }), () => onDone("구성을 확인했습니다."));
  return (
    <FormDialog id="pack-verify" title="구성 확인" okText="확인함" ok={!s.stale} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {s.note}
      <InfoList rows={[["쿠폰", `${i.policyDisplayNm} (${i.discountPolicyNo})`], ["적용 기간", `${date(i.applyStartDt)} ~ ${i.applyEndDt ? date(i.applyEndDt) : "정하지 않음"}`], ["한 사람에게", `${num(i.issueQty)}장${i.issueDelayDayCnt > 0 ? `, ${i.issueDelayDayCnt}일 뒤` : ""}`], ["등록", i.registeredByAdminNm ?? "-"]]} />
      <p className={form.small}>확인하면 이 내용대로 회원에게 저절로 발급됩니다.</p>
    </FormDialog>
  );
}

function ShortenDialog({ d, item: i, onClose, onDone }: Props & { item: PackItem }) {
  const s = useSeen(i.rowVer);
  const [end, setEnd] = useState("");
  const m = usePackAction(() => packCall(d.pack.couponPackNo, `items/${i.couponPackItemId}/shorten`, { rowVer: s.ver, applyEndDt: end }), () => onDone("종료일을 앞당겼습니다."));
  return (
    <FormDialog id="pack-shorten" title="종료일 앞당기기" okText="앞당기기" ok={!s.stale && end !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {s.note}
      <p className={styles.lead}>{i.policyDisplayNm}. 이미 발급을 시작해 앞당기거나 멈추는 것만 됩니다. 늘리려면 다음 날부터 시작하는 구성을 새로 넣으세요.</p>
      <label className={form.field}><span>새 종료일 (필수{d.pack.couponPackTypeCd === "GRADE_MONTHLY" ? ", 말일" : ""})</span><input type="date" className={form.control} value={end} onChange={(e) => setEnd(e.target.value)} /></label>
    </FormDialog>
  );
}

function StopItemDialog({ d, item: i, onClose, onDone }: Props & { item: PackItem }) {
  const s = useSeen(i.rowVer);
  const [why, setWhy] = useState("");
  const m = usePackAction(() => packCall(d.pack.couponPackNo, `items/${i.couponPackItemId}/stop`, { rowVer: s.ver, reasonCd: why }), () => onDone("구성을 멈췄습니다."));
  return (
    <FormDialog id="pack-item-stop" title="구성 중지" okText="중지" ok={!s.stale && why !== ""} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      {s.note}
      <p className={styles.lead}>{i.policyDisplayNm}. 되돌릴 수 없습니다. 이미 준 쿠폰은 그대로입니다.</p>
      <SelectField label="까닭 (필수)" value={why} onChange={setWhy} list={COUPON_PACK_ITEM_STOP} empty="고르세요" />
    </FormDialog>
  );
}
