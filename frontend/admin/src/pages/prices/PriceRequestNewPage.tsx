import { useState } from "react";
import { Link, useNavigate, useSearchParams } from "react-router";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { MemoField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { isApiError } from "../../lib/api";
import { columnCodes, fetchStyle, fetchStyleOptions, fetchStyles, type StyleDetail } from "../../lib/products";
import {
  createPriceRequest, fetchStylePrices, targetText, toServerTime, type CreateBody, type EndChangeBody, type LineBody, type Overlap,
} from "../../lib/prices";
import type { Row } from "../../lib/orders";
import { num, shortDateTime } from "../../lib/format";
import { label } from "../../config/codes";
import { PriceTimeline } from "./PriceTimeline";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Prices.module.css";

// 관리자 09 새 가격 변경 요청 (설계 관리자_가격_화면.pdf ①③④⑤, 구현 IM-629 A·IM-630 A).
// 품번으로 스타일을 찾아 가격 행 줄과 종료 변경 줄을 모으고 한 번에 보낸다. 할인율·결재 필요 여부는 저장할 때 서버가 정한다.
// 기존 예약과 겹치면(409) 스타일마다 빼기·기존 예약 철회를 골라 다시 보낸다. 엑셀 업로드·작성 중 저장은 뒤로 (IM-626 A).

type Found = { detail: StyleDetail; prices: Row[] };
type Line = { key: string; styleId: number; type: string; target: string; amount: string; start: string; end: string; reason: string };
type End = { key: string; styleId: number; row: Row; newEnd: string; reason: string; cn: string };

let seq = 0;
const nextKey = () => String(++seq);
const MANUAL_REASONS = (list: readonly (readonly [string, string])[]) => list.filter(([c]) => c !== "RESTORE");

export function PriceRequestNewPage() {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const [params] = useSearchParams();
  const { data: o } = useQuery({ queryKey: ["styleOptions"], queryFn: fetchStyleOptions, staleTime: 60_000 });
  const [title, setTitle] = useState("");
  const [desc, setDesc] = useState("");
  const [found, setFound] = useState<Record<number, Found>>({});
  const [lines, setLines] = useState<Line[]>([]);
  const [ends, setEnds] = useState<End[]>([]);
  const [overlaps, setOverlaps] = useState<Overlap[]>([]);
  const [choices, setChoices] = useState<Record<number, "EXCLUDE" | "WITHDRAW_EXISTING">>({});
  const [styleNo, setStyleNo] = useState("");
  const [findError, setFindError] = useState<string | null>(null);

  const types = columnCodes(o, "PRD_PRICE_HIST.PRICE_ROW_TYPE_CD");
  const reasons = MANUAL_REASONS(columnCodes(o, "PRD_PRICE_HIST.PRICE_CHANGE_REASON_CD"));
  const endReasons = columnCodes(o, "PRD_PRICE_END_CHANGE.END_CHANGE_REASON_CD");

  async function load(styleId: number) {
    if (all[styleId]) return;
    const [detail, prices] = await Promise.all([fetchStyle(String(styleId)), fetchStylePrices(styleId)]);
    setFound((f) => ({ ...f, [styleId]: { detail, prices } }));
  }

  const find = useMutation({
    mutationFn: async () => {
      setFindError(null);
      const no = styleNo.trim().toUpperCase();
      const page = await fetchStyles(new URLSearchParams({ keyword: no, size: "5" }));
      const hit = page.items.find((x) => x.STYLE_NO === no) ?? page.items[0];
      if (!hit) throw new Error("none");
      await load(Number(hit.STYLE_ID));
    },
    onError: (e) => setFindError(isApiError(e) ? errorText(e) : "담당 브랜드에 이 품번이 없습니다."),
  });

  // 상품 상세의 [가격 변경 요청]으로 오면 그 스타일을 먼저 찾아 둠 (찾은 목록 맨 앞)
  const initial = params.get("styleId");
  const first = useQuery({
    queryKey: ["priceNewInitial", initial],
    queryFn: async (): Promise<Found> => {
      const [detail, prices] = await Promise.all([fetchStyle(String(initial)), fetchStylePrices(String(initial))]);
      return { detail, prices };
    },
    enabled: !!initial,
  });
  const all: Record<number, Found> = first.data ? { [Number(first.data.detail.style.STYLE_ID)]: first.data, ...found } : found;

  const addLine = (styleId: number) =>
    setLines((ls) => [...ls, { key: nextKey(), styleId, type: "SALE_PRICE", target: "STYLE", amount: "", start: "", end: "", reason: "MARKDOWN" }]);
  const putLine = (key: string, p: Partial<Line>) => setLines((ls) => ls.map((l) => (l.key === key ? { ...l, ...p } : l)));
  const addEnd = (styleId: number, row: Row) => {
    if (ends.some((e) => e.row.priceHistId === row.priceHistId)) return;
    setEnds((es) => [...es, { key: nextKey(), styleId, row, newEnd: "", reason: "CAMPAIGN_PLAN", cn: "" }]);
  };
  const putEnd = (key: string, p: Partial<End>) => setEnds((es) => es.map((e) => (e.key === key ? { ...e, ...p } : e)));

  function lineProblem(l: Line): string | null {
    const a = Number(l.amount);
    if (!l.amount || !Number.isInteger(a) || a < 0) return "금액을 넣습니다.";
    if (a % 10 !== 0) return "금액은 10원 단위입니다.";
    if (!l.start) return "적용 시작을 넣습니다.";
    if (l.end && l.end <= l.start) return "적용 종료는 시작 뒤입니다.";
    if (l.type === "SKU_EXTRA_PRICE" && l.target === "STYLE") return "SKU를 고릅니다.";
    return null;
  }
  const problems = lines.map(lineProblem).filter(Boolean);
  const endProblems = ends.filter((e) => !e.newEnd || (e.reason === "OTHER" && !e.cn.trim()));
  const ok = title.trim() !== "" && lines.length + ends.length > 0 && problems.length === 0 && endProblems.length === 0;

  const body = (): CreateBody => ({
    title: title.trim(),
    desc: desc.trim() || null,
    lines: lines.map((l): LineBody => ({
      priceRowTypeCd: l.type,
      styleId: l.styleId,
      styleColorId: l.type === "SALE_PRICE" && l.target !== "STYLE" ? Number(l.target) : null,
      skuId: l.type === "SKU_EXTRA_PRICE" ? Number(l.target) : null,
      amount: Number(l.amount),
      applyStartAt: toServerTime(l.start),
      applyEndAt: l.end ? toServerTime(l.end) : null,
      priceChangeReasonCd: l.reason,
    })),
    endChanges: ends.map((e): EndChangeBody => ({
      priceHistId: Number(e.row.priceHistId), newApplyEndAt: toServerTime(e.newEnd), reasonCd: e.reason, reasonCn: e.cn.trim() || null, retryOfEndChangeId: null,
    })),
    ...(overlaps.length ? { overlapChoices: choices } : {}),
  });

  const save = useMutation({
    mutationFn: () => createPriceRequest(body()),
    onSuccess: (r) => {
      void qc.invalidateQueries({ queryKey: ["priceRequests"] });
      for (const id of Object.keys(all)) void qc.invalidateQueries({ queryKey: ["stylePrices", Number(id)] });
      const text = `요청 ${r.requestNo}을(를) 저장했습니다. ${r.approvalRequired ? `결재가 필요합니다 (최대 할인율 ${r.maxRequestedDiscountRt}%, 한도 초과 스타일 ${r.overLimitStyleCnt}).` : "결재 없이 예약했습니다."}`;
      navigate(`/products/price-changes/${r.requestNo}`, { state: { notice: text } });
    },
    onError: (e) => {
      if (isApiError(e) && e.code === "PRICE_SCHEDULE_OVERLAP" && Array.isArray(e.body?.overlaps)) {
        const list = e.body.overlaps as Overlap[];
        setOverlaps(list);
        setChoices((c) => Object.fromEntries(list.map((x) => [x.styleId, c[x.styleId] ?? "EXCLUDE"])));
      }
    },
  });
  const overlapStyles = [...new Set(overlaps.map((x) => x.styleId))];

  return (
    <>
      <Link to="/products/price-changes" className={styles.back}>
        ← 요청 목록
      </Link>
      <h1 className={styles.title}>새 가격 변경 요청</h1>
      <p className={form.notice}>할인율과 결재 필요 여부는 저장할 때 서버가 정합니다. 요청 뒤에는 금액·적용 시작을 고칠 수 없고 철회만 합니다.</p>
      <form id="price-request-form" onSubmit={(e) => (e.preventDefault(), save.mutate())}>
        <section className={styles.card} aria-labelledby="sec-req">
          <h2 id="sec-req">요청</h2>
          <label className={form.field}>
            <span>제목 (필수)</span>
            <input className={form.control} value={title} maxLength={66} placeholder="26FW 니트 연말 특가" onChange={(e) => setTitle(e.target.value)} />
          </label>
          <MemoField label="설명" value={desc} onChange={setDesc} maxLength={333} />
        </section>

        <section className={styles.block} aria-labelledby="sec-find">
          <h2 id="sec-find">스타일 찾기</h2>
          <div className={styles.zip}>
            <label className={form.field}>
              <span>품번</span>
              <input className={form.control} value={styleNo} onChange={(e) => setStyleNo(e.target.value.toUpperCase())} placeholder="MW26FWKN101"
                onKeyDown={(e) => e.key === "Enter" && (e.preventDefault(), styleNo.trim() && find.mutate())} />
            </label>
            <button type="button" className={styles.cancel} disabled={!styleNo.trim() || find.isPending} onClick={() => find.mutate()}>
              찾기
            </button>
          </div>
          {(findError || first.error) && <p className={form.alert}>{findError ?? errorText(first.error)}</p>}
          {Object.values(all).map(({ detail: d, prices }) => (
            <div key={String(d.style.STYLE_ID)} className={own.styleBox}>
              <div className={styles.countRow}>
                <p className={styles.lead}>
                  <b>{String(d.style.STYLE_NO)}</b> {String(d.style.STYLE_NM)} · 정가 {num(d.style.LIST_PRICE_AMT)} · 판매가 {num(d.style.CURRENT_SALE_PRICE_AMT)}
                  {d.style.MAX_DISCOUNT_RT != null && ` · 할인 한도 ${num(d.style.MAX_DISCOUNT_RT)}%`}
                </p>
                <button type="button" className={styles.toolSmall} onClick={() => addLine(Number(d.style.STYLE_ID))}>
                  이 스타일에 가격 행 더하기
                </button>
              </div>
              <PriceTimeline options={o} rows={prices} limit={6} onEndChange={(r) => addEnd(Number(d.style.STYLE_ID), r)} />
            </div>
          ))}
        </section>

        <section className={styles.block} aria-labelledby="sec-lines">
          <h2 id="sec-lines">가격 행 {lines.length}줄</h2>
          <p className={form.small}>
            스타일 전체 특가에 종료를 넣으면 이전 판매가로 돌아가는 복귀 행을 서버가 함께 만듭니다. 컬러 특가는 복귀 행 없이 끝나면 스타일 판매가로 돌아갑니다.
          </p>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>스타일</th>
                  <th>종류</th>
                  <th>대상</th>
                  <th className={table.num}>금액</th>
                  <th>적용 시작</th>
                  <th>적용 종료</th>
                  <th>사유</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {lines.length === 0 && (
                  <tr>
                    <td colSpan={8} className={table.empty}>
                      스타일을 찾아 [이 스타일에 가격 행 더하기]를 누릅니다.
                    </td>
                  </tr>
                )}
                {lines.map((l) => {
                  const d = all[l.styleId]?.detail;
                  const targets: (readonly [string, string])[] =
                    l.type === "LIST_PRICE" ? [["STYLE", "스타일 전체"]]
                      : l.type === "SALE_PRICE" ? [["STYLE", "스타일 전체"], ...(d?.colors ?? []).map((c) => [String(c.STYLE_COLOR_ID), `컬러 ${c.COLOR_CD} ${c.COLOR_DISPLAY_NM}`] as const)]
                        : (d?.colors ?? []).flatMap((c) => c.SKUS.map((k) => [String(k.SKU_ID), `${k.SKU_NO}`] as const));
                  const p = lineProblem(l);
                  return (
                    <tr key={l.key}>
                      <td className={table.nowrap}>{String(d?.style.STYLE_NO ?? l.styleId)}</td>
                      <td>
                        <select className={form.control} aria-label="종류" value={l.type}
                          onChange={(e) => putLine(l.key, { type: e.target.value, target: e.target.value === "SKU_EXTRA_PRICE" ? "" : "STYLE",
                            reason: e.target.value === "SKU_EXTRA_PRICE" ? "EXTRA_PRICE_CHANGE" : l.reason })}>
                          {types.map(([c, n]) => <option key={c} value={c}>{n}</option>)}
                        </select>
                      </td>
                      <td>
                        <select className={form.control} aria-label="대상" value={l.target} onChange={(e) => putLine(l.key, { target: e.target.value })}>
                          {l.type === "SKU_EXTRA_PRICE" && <option value="">SKU 고르기</option>}
                          {targets.map(([c, n]) => <option key={c} value={c}>{n}</option>)}
                        </select>
                      </td>
                      <td className={table.num}>
                        <input className={`${form.control} ${own.amount}`} inputMode="numeric" aria-label="금액" value={l.amount} placeholder="109000"
                          onChange={(e) => putLine(l.key, { amount: e.target.value.replace(/[^0-9]/g, "") })} />
                      </td>
                      <td>
                        <input type="datetime-local" className={form.control} aria-label="적용 시작" value={l.start} onChange={(e) => putLine(l.key, { start: e.target.value })} />
                      </td>
                      <td>
                        <input type="datetime-local" className={form.control} aria-label="적용 종료" value={l.end} onChange={(e) => putLine(l.key, { end: e.target.value })} />
                      </td>
                      <td>
                        <select className={form.control} aria-label="사유" value={l.reason} onChange={(e) => putLine(l.key, { reason: e.target.value })}>
                          {reasons.map(([c, n]) => <option key={c} value={c}>{n}</option>)}
                        </select>
                        {p && <div className={own.problem}>{p}</div>}
                      </td>
                      <td>
                        <button type="button" className={form.textLink} onClick={() => setLines((ls) => ls.filter((x) => x.key !== l.key))}>
                          지우기
                        </button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </section>

        <section className={styles.block} aria-labelledby="sec-ends">
          <h2 id="sec-ends">종료 변경 {ends.length}줄</h2>
          <p className={form.small}>위 스타일 표에서 예약·반영 중 판매가 행의 [종료 바꾸기]를 누르면 줄이 생깁니다. 연장은 연장 구간 할인율로 결재를 다시 판단합니다.</p>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>대상 행</th>
                  <th>지금 종료</th>
                  <th>새 종료</th>
                  <th>유형</th>
                  <th>사유</th>
                  <th>상세</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {ends.length === 0 && (
                  <tr>
                    <td colSpan={7} className={table.empty}>
                      종료 변경 줄이 없습니다.
                    </td>
                  </tr>
                )}
                {ends.map((e) => {
                  const now = e.row.applyEndAt ? String(e.row.applyEndAt).slice(0, 16) : "";
                  const kind = !now ? "처음 종료 정하기" : !e.newEnd ? "-" : e.newEnd > now ? "연장" : e.newEnd < now ? "앞당기기" : "같음";
                  return (
                    <tr key={e.key}>
                      <td>
                        {String(all[e.styleId]?.detail.style.STYLE_NO ?? "")} · {targetText(e.row)} · {num(e.row.amount)}
                      </td>
                      <td className={table.nowrap}>{now ? shortDateTime(e.row.applyEndAt) : "종료 없음"}</td>
                      <td>
                        <input type="datetime-local" className={form.control} aria-label="새 종료" value={e.newEnd} onChange={(ev) => putEnd(e.key, { newEnd: ev.target.value })} />
                      </td>
                      <td>{kind}</td>
                      <td>
                        <select className={form.control} aria-label="종료 변경 사유" value={e.reason} onChange={(ev) => putEnd(e.key, { reason: ev.target.value })}>
                          {endReasons.map(([c, n]) => <option key={c} value={c}>{n}</option>)}
                        </select>
                      </td>
                      <td>
                        <input className={form.control} aria-label="상세 사유" value={e.cn} placeholder={e.reason === "OTHER" ? "기타면 필수" : ""}
                          maxLength={166} onChange={(ev) => putEnd(e.key, { cn: ev.target.value })} />
                      </td>
                      <td>
                        <button type="button" className={form.textLink} onClick={() => setEnds((es) => es.filter((x) => x.key !== e.key))}>
                          지우기
                        </button>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </section>

        {overlaps.length > 0 && (
          <section className={styles.card} aria-labelledby="sec-overlap">
            <h2 id="sec-overlap">기존 가격 예약과 겹칩니다</h2>
            <p className={form.alert}>스타일마다 어떻게 할지 고른 뒤 [고른 대로 다시 저장]을 누릅니다 (IM-630 A).</p>
            {overlapStyles.map((sid) => {
              const list = overlaps.filter((x) => x.styleId === sid);
              const endOverlap = list.some((x) => x.endChangePriceHistId != null);
              return (
                <fieldset key={sid} className={form.fieldset}>
                  <legend className={form.legend}>{String(all[sid]?.detail.style.STYLE_NO ?? sid)}</legend>
                  <ul className={form.small}>
                    {list.map((x) => (
                      <li key={`${x.existingPriceHistId}-${x.requestedApplyStartAt}`}>
                        기존 예약 #{String(x.existingPriceHistId)} {num(x.existingSalePriceAmt)}원 {shortDateTime(x.existingApplyStartAt)} ~{" "}
                        {x.existingApplyEndAt ? shortDateTime(x.existingApplyEndAt) : "종료 없음"} ↔ 입력 {shortDateTime(x.requestedApplyStartAt)} ~{" "}
                        {x.requestedApplyEndAt ? shortDateTime(x.requestedApplyEndAt) : "종료 없음"}
                      </li>
                    ))}
                  </ul>
                  <div className={styles.checks}>
                    <label className={form.check}>
                      <input type="radio" name={`ov-${sid}`} checked={choices[sid] === "EXCLUDE"} onChange={() => setChoices((c) => ({ ...c, [sid]: "EXCLUDE" }))} />
                      이 스타일 빼기
                    </label>
                    <label className={form.check}>
                      <input type="radio" name={`ov-${sid}`} checked={choices[sid] === "WITHDRAW_EXISTING"} disabled={endOverlap}
                        onChange={() => setChoices((c) => ({ ...c, [sid]: "WITHDRAW_EXISTING" }))} />
                      기존 예약 철회하고 이 요청으로 {endOverlap && "(종료 연장 겹침은 빼기만)"}
                    </label>
                  </div>
                </fieldset>
              );
            })}
          </section>
        )}

        {save.error && !(isApiError(save.error) && save.error.code === "PRICE_SCHEDULE_OVERLAP") && (
          <p className={form.alert} role="alert">
            {errorText(save.error)}
          </p>
        )}
        <div className={styles.buttons}>
          <Link to="/products/price-changes" className={styles.cancel}>
            취소
          </Link>
          <button type="submit" className={styles.ok} disabled={!ok || save.isPending}>
            {save.isPending ? "저장 중…" : overlaps.length ? "고른 대로 다시 저장" : "요청 저장"}
          </button>
        </div>
        {lines.length + ends.length > 0 && (
          <p className={form.small}>
            가격 행 {lines.length}줄 ({[...new Set(lines.map((l) => label(types, l.type)))].join(", ") || "-"}) · 종료 변경 {ends.length}줄
          </p>
        )}
      </form>
    </>
  );
}
