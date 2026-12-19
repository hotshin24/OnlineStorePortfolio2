import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { PostcodeDialog } from "../../components/ui/PostcodeDialog";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { createNonOrder, findNonOrderSkus, type NonOrderRecipient, type NonOrderSku } from "../../lib/shipments";
import { daysAgo, num } from "../../lib/format";
import { DELIVERY_PLACE, NON_ORDER_TYPE } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 비주문 출고 등록 (협찬·임직원 샘플·기타, 구현 IM-835 A·IM-866~IM-869): 주문 없이 상품과 받는 사람만 넣는다. 저장하면 이천 출고 센터 재고를 바로 잡고 출고 대기가 된다.
// 받는 사람 값은 이 화면과 요청 본문에만 있고 주소창·브라우저 저장소에 남기지 않는다.
type Line = { sku: NonOrderSku; qty: string };

const EMPTY: NonOrderRecipient = { recipientNm: "", mobilePhone: "", postalCode: "", roadAddr: "", lotNumberAddr: null, detailAddress: "", deliveryPlaceCd: null, deliveryRequest: null };
const TYPES = NON_ORDER_TYPE.filter(([c]) => c !== "COMPENSATION");

export function NonOrderNewPage() {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const { data: me } = useMe();
  const [key] = useState(() => crypto.randomUUID());
  const [type, setType] = useState("SPONSORSHIP");
  const [reason, setReason] = useState("");
  const [memberNo, setMemberNo] = useState("");
  const [target, setTarget] = useState("");
  const [to, setTo] = useState<NonOrderRecipient>(EMPTY);
  const [word, setWord] = useState("");
  const [lines, setLines] = useState<Line[]>([]);
  const [zip, setZip] = useState(false);
  const set = (k: keyof NonOrderRecipient, v: string) => setTo((x) => ({ ...x, [k]: v }));
  const find = useMutation({ mutationFn: () => findNonOrderSkus(word.trim().toUpperCase()) });
  const save = useMutation({
    mutationFn: () =>
      createNonOrder(key, {
        typeCd: type, reasonDesc: reason.trim(), memberNo: memberNo.trim() || null, targetDt: target || null,
        recipient: { ...to, deliveryPlaceCd: to.deliveryPlaceCd || null, deliveryRequest: to.deliveryRequest?.trim() || null },
        lines: lines.map((l) => ({ skuId: l.sku.SKU_ID, qty: Number(l.qty) })),
      }),
    onSuccess: (r) => {
      for (const k of ["shipments", "stocks", "stock"]) qc.invalidateQueries({ queryKey: [k] });
      navigate(`/shipments/${r.shipmentRequestId}`);
    },
  });
  const ok =
    reason.trim() !== "" && lines.length > 0 && lines.every((l) => Number(l.qty) >= 1) && to.recipientNm.trim() !== "" && /^[0-9-]{9,20}$/.test(to.mobilePhone.trim()) &&
    to.postalCode !== "" && to.detailAddress.trim() !== "";

  if (me && !can(me, "DLV_SHIPMENT", "WRITE"))
    return (
      <p className={form.alert} role="alert">
        출고 처리 권한(쓰기)이 없어 비주문 출고를 만들 수 없습니다.
      </p>
    );
  return (
    <>
      <Link className={styles.back} to="/shipments">
        ← 출고 목록
      </Link>
      <h1 className={styles.title}>비주문 출고 만들기</h1>
      <p className={form.small}>주문 없이 나가는 협찬·샘플을 등록합니다. 저장하면 출고 센터 재고를 바로 잡습니다. 고객이 살 수 있는 수량까지만 쓸 수 있습니다.</p>

      <div className={`${styles.grid} ${styles.gapTop}`}>
        <section className={styles.card} aria-labelledby="sec-what">
          <h2 id="sec-what">무엇을, 왜</h2>
          <div className={styles.dialogForm}>
            <div className={styles.pair}>
              <SelectField label="유형" value={type} onChange={setType} list={TYPES} />
              <label className={form.field}>
                <span>목표 출고일 (비우면 3영업일)</span>
                <input type="date" className={form.control} min={daysAgo(0)} value={target} onChange={(e) => setTarget(e.target.value)} />
              </label>
            </div>
            <MemoField label="사유 (필수, 167자까지. 받는 사람 이름·연락처는 적지 않음)" value={reason} onChange={setReason} maxLength={167} />
            <label className={form.field}>
              <span>받는 사람이 회원이면 회원번호</span>
              <input className={form.control} maxLength={20} value={memberNo} onChange={(e) => setMemberNo(e.target.value)} />
            </label>
          </div>
        </section>

        <section className={styles.card} aria-labelledby="sec-to">
          <h2 id="sec-to">받는 사람</h2>
          <div className={styles.dialogForm}>
            <div className={styles.pair}>
              <label className={form.field}>
                <span>이름</span>
                <input className={form.control} maxLength={50} autoComplete="off" value={to.recipientNm} onChange={(e) => set("recipientNm", e.target.value)} />
              </label>
              <label className={form.field}>
                <span>휴대폰</span>
                <input className={form.control} inputMode="tel" autoComplete="off" value={to.mobilePhone} onChange={(e) => set("mobilePhone", e.target.value)} placeholder="010-0000-0000" />
              </label>
            </div>
            <div className={styles.zip}>
              <label className={form.field}>
                <span>우편번호</span>
                <input className={form.control} value={to.postalCode} readOnly />
              </label>
              <button type="button" className={styles.reset} onClick={() => setZip(true)}>
                우편번호 찾기
              </button>
            </div>
            <label className={form.field}>
              <span>도로명 주소</span>
              <input className={form.control} value={to.roadAddr} readOnly />
            </label>
            <label className={form.field}>
              <span>상세 주소</span>
              <input className={form.control} maxLength={60} autoComplete="off" value={to.detailAddress} onChange={(e) => set("detailAddress", e.target.value)} />
            </label>
            <div className={styles.pair}>
              <SelectField label="배송 장소" value={to.deliveryPlaceCd ?? ""} onChange={(v) => set("deliveryPlaceCd", v)} list={DELIVERY_PLACE} empty="선택 안 함" />
              <label className={form.field}>
                <span>배송 요청</span>
                <input className={form.control} maxLength={100} value={to.deliveryRequest ?? ""} onChange={(e) => set("deliveryRequest", e.target.value)} />
              </label>
            </div>
          </div>
        </section>
      </div>

      <section className={styles.block} aria-labelledby="sec-find">
        <h2 id="sec-find">상품 찾기</h2>
        <form className={styles.filters} onSubmit={(e) => (e.preventDefault(), word.trim() !== "" && find.mutate())}>
          <div className={styles.filterRow}>
            <label className={form.field}>
              <span>품번 또는 SKU 번호</span>
              <input className={form.control} value={word} onChange={(e) => setWord(e.target.value)} placeholder="MW26FWKN101" />
            </label>
            <div className={styles.buttons}>
              <button type="submit" className={styles.search} disabled={word.trim() === "" || find.isPending}>
                찾기
              </button>
            </div>
          </div>
        </form>
        {find.isError && (
          <p className={form.alert} role="alert">
            {errorText(find.error)}
          </p>
        )}
        {find.data && (
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>SKU</th>
                  <th>상품</th>
                  <th className={table.num}>쓸 수 있는 수량</th>
                  <th aria-label="더하기" />
                </tr>
              </thead>
              <tbody>
                {find.data.length === 0 && (
                  <tr>
                    <td colSpan={4} className={table.empty}>
                      맞는 상품이 없습니다. 품번이나 SKU 번호를 모두 넣으세요.
                    </td>
                  </tr>
                )}
                {find.data.map((s) => {
                  const added = lines.some((l) => l.sku.SKU_ID === s.SKU_ID);
                  return (
                    <tr key={s.SKU_ID}>
                      <td className={table.nowrap}>{s.SKU_NO}</td>
                      <td>
                        {s.STYLE_NM} · {s.COLOR_DISPLAY_NM} / {s.SIZE_CD}
                      </td>
                      <td className={table.num}>{num(s.AVAILABLE_QTY)}</td>
                      <td>
                        <button type="button" className={styles.toolSmall} disabled={added || Number(s.AVAILABLE_QTY) < 1} onClick={() => setLines((x) => [...x, { sku: s, qty: "1" }])}>
                          {added ? "더함" : "더하기"}
                        </button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className={styles.block} aria-labelledby="sec-lines">
        <h2 id="sec-lines">보낼 상품 {lines.length}줄</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>상품</th>
                <th>수량</th>
                <th aria-label="빼기" />
              </tr>
            </thead>
            <tbody>
              {lines.length === 0 && (
                <tr>
                  <td colSpan={3} className={table.empty}>
                    위에서 상품을 찾아 더하세요.
                  </td>
                </tr>
              )}
              {lines.map((l) => (
                <tr key={l.sku.SKU_ID}>
                  <td>
                    {l.sku.STYLE_NM} · {l.sku.COLOR_DISPLAY_NM} / {l.sku.SIZE_CD}
                    <div className={styles.muted}>{l.sku.SKU_NO}</div>
                  </td>
                  <td>
                    <input
                      className={`${form.control} ${styles.qty}`}
                      inputMode="numeric"
                      maxLength={3}
                      aria-label={`${l.sku.SKU_NO} 수량`}
                      value={l.qty}
                      onChange={(e) => setLines((x) => x.map((y) => (y === l ? { ...y, qty: e.target.value.replace(/[^0-9]/g, "") } : y)))}
                    />
                  </td>
                  <td>
                    <button type="button" className={styles.toolSmall} onClick={() => setLines((x) => x.filter((y) => y !== l))}>
                      빼기
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {save.isError && (
        <p className={form.alert} role="alert">
          {errorText(save.error)}
        </p>
      )}
      <div className={styles.buttons}>
        <Link className={styles.cancel} to="/shipments">
          취소
        </Link>
        <button type="button" className={styles.ok} disabled={!ok || save.isPending} onClick={() => save.mutate()}>
          {save.isPending ? "저장 중…" : "비주문 출고 만들기"}
        </button>
      </div>

      <PostcodeDialog
        open={zip}
        onClose={() => setZip(false)}
        onPick={(r) => {
          setTo((x) => ({ ...x, postalCode: r.postalCode, roadAddr: r.roadAddr, lotNumberAddr: r.lotNumberAddr || null }));
          setZip(false);
        }}
      />
    </>
  );
}
