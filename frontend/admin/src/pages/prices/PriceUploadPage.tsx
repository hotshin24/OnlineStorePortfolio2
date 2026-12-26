import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { adminDownload } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import {
  PRICE_UPLOAD_TEMPLATE, checkPriceUpload, savePriceUpload,
  type UploadCheck, type UploadChoices,
} from "../../lib/prices";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import local from "./Prices.module.css";

// 관리자 21 가격 변경 엑셀 업로드 (새 쪽 IM-782 A, 백엔드 IM-773~IM-781).
// 파일 → [검사](저장 안 함) → 겹치면 품번마다 골라 다시 검사(IM-783 A) → 판정을 본 뒤 [요청 저장]. 파일·제목·선택을 바꾸면 다시 검사해야 저장된다.
// 할인율·결재 필요·겹침은 서버가 정한다. 화면은 응답을 보일 뿐이다(IM-629 A와 같음).
export function PriceUploadPage() {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const [title, setTitle] = useState("");
  const [desc, setDesc] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [choices, setChoices] = useState<UploadChoices>({});
  const [result, setResult] = useState<UploadCheck | null>(null);
  const [stale, setStale] = useState(false);   // 검사 뒤 파일·제목·선택이 바뀜

  const check = useMutation({
    mutationFn: () => checkPriceUpload(file as File, title.trim(), choices),
    onSuccess: (r) => { setResult(r); setStale(false); },
  });
  const save = useMutation({
    mutationFn: () => savePriceUpload(file as File, title.trim(), desc.trim(), choices),
    onSuccess: (r) => {
      void qc.invalidateQueries({ queryKey: ["priceRequests"] });
      navigate(`/products/price-changes/${r.created.requestNo}`, { state: { notice: `엑셀 ${num(r.lineCnt)}줄로 요청을 만들었습니다. 원본 파일은 이 요청에 보관합니다.` } });
    },
  });
  const changed = (f: () => void) => { f(); setStale(true); save.reset(); };

  const overlapNos = [...new Set((result?.overlaps ?? []).map((o) => o.styleNo))];
  const allChosen = overlapNos.every((no) => choices[no]);
  const judged = !!result && result.errors.length === 0 && !result.problem && result.overlaps.length === 0 && result.approvalRequired != null;
  const canSave = !!file && !!title.trim() && judged && !stale;

  return (
    <>
      <Link to="/products/price-changes" className={styles.back}>← 요청 목록</Link>
      <div className={styles.pageHead}><h1 className={styles.title}>엑셀로 가격 변경 요청 만들기</h1></div>
      <p className={styles.sub}>
        파일 하나가 요청 하나가 됩니다. 가격 행(정가·판매가·SKU 추가 금액)만 받고, 종료 변경은 [새 요청] 화면에서 합니다. 한 줄이라도 틀리면 파일 전체를 받지 않습니다.
      </p>

      <div className={local.stack}>
      <form className={styles.card} onSubmit={(e) => { e.preventDefault(); if (file) check.mutate(); }} aria-labelledby="sec-file">
        <h2 id="sec-file">1. 파일</h2>
        <p className={form.small}>
          열 8개: 행 종류 · 품번 · 컬러 코드 · SKU 코드 · 금액 · 적용 시작 · 적용 종료 · 사유 코드. 일시는 yyyy-MM-dd HH:mm (한국 시각).{" "}
          <button type="button" className={form.textLink} onClick={() => void adminDownload(PRICE_UPLOAD_TEMPLATE)}>양식 받기</button>
        </p>
        <label className={form.field}>
          <span>제목 (필수)</span>
          <input className={form.control} value={title} maxLength={66} placeholder="26FW 연말 할인 (엑셀)" onChange={(e) => changed(() => setTitle(e.target.value))} required />
        </label>
        <label className={form.field}>
          <span>설명</span>
          <textarea className={form.control} rows={2} value={desc} maxLength={167} onChange={(e) => { setDesc(e.target.value); save.reset(); }} />
        </label>
        <label className={form.field}>
          <span>엑셀 파일 (.xlsx)</span>
          <input className={form.control} type="file" accept=".xlsx"
            onChange={(e) => changed(() => { setFile(e.target.files?.[0] ?? null); setChoices({}); setResult(null); })} />
        </label>
        <div className={styles.tools}>
          <button type="submit" className={styles.tool} disabled={!file || check.isPending}>
            {check.isPending ? "검사 중…" : result && overlapNos.length ? "고른 대로 다시 검사" : "검사"}
          </button>
          {stale && result && <span className={form.small}>바꾼 내용이 있어 다시 검사해야 저장할 수 있습니다.</span>}
        </div>
        {check.error && <p className={form.alert} role="alert">{errorText(check.error)}</p>}
      </form>

      {result && <CheckResult r={result} />}

      {result && overlapNos.length > 0 && (
        <section className={styles.card} aria-labelledby="sec-overlap">
          <h2 id="sec-overlap">3. 기존 가격 예약과 겹칩니다</h2>
          <p className={form.alert}>품번마다 어떻게 할지 고른 뒤 [고른 대로 다시 검사]를 누릅니다 (IM-783 A).</p>
          {overlapNos.map((no) => (
            <fieldset key={no} className={form.fieldset}>
              <legend className={form.legend}>{no}</legend>
              <ul className={form.small}>
                {result.overlaps.filter((o) => o.styleNo === no).map((o, i) => {
                  const x = o.detail;
                  return (
                    <li key={i}>
                      기존 예약 #{String(x.existingPriceHistId)} {num(x.existingSalePriceAmt)}원 {shortDateTime(x.existingApplyStartAt)} ~{" "}
                      {x.existingApplyEndAt ? shortDateTime(x.existingApplyEndAt) : "종료 없음"} ↔ 파일 {shortDateTime(x.requestedApplyStartAt)} ~{" "}
                      {x.requestedApplyEndAt ? shortDateTime(x.requestedApplyEndAt) : "종료 없음"}
                    </li>
                  );
                })}
              </ul>
              <div className={styles.checks}>
                <label className={form.check}>
                  <input type="radio" name={`ov-${no}`} checked={choices[no] === "EXCLUDE"} onChange={() => changed(() => setChoices((c) => ({ ...c, [no]: "EXCLUDE" })))} />
                  이 품번 빼기
                </label>
                <label className={form.check}>
                  <input type="radio" name={`ov-${no}`} checked={choices[no] === "WITHDRAW_EXISTING"} onChange={() => changed(() => setChoices((c) => ({ ...c, [no]: "WITHDRAW_EXISTING" })))} />
                  기존 예약 철회하고 이 파일로
                </label>
              </div>
            </fieldset>
          ))}
          {!allChosen && <p className={form.small}>아직 고르지 않은 품번이 있습니다.</p>}
        </section>
      )}

      </div>

      {save.error && <p className={form.alert} role="alert">{errorText(save.error)}</p>}
      <div className={styles.buttons}>
        <Link to="/products/price-changes" className={styles.cancel}>취소</Link>
        <button type="button" className={styles.ok} disabled={!canSave || save.isPending} onClick={() => save.mutate()}>
          {save.isPending ? "저장 중…" : "요청 저장"}
        </button>
      </div>
    </>
  );
}

/** 검사 결과 (IM-784 A): 요약 + 틀린 줄 + 품번별 할인율·한도 */
function CheckResult({ r }: { r: UploadCheck }) {
  const errors = r.errors.length > 0;
  return (
    <section className={styles.card} aria-labelledby="sec-check" aria-live="polite">
      <h2 id="sec-check">2. 검사 결과</h2>
      <dl className={table.dl}>
        <dt>줄 · 품번</dt>
        <dd>{num(r.lineCnt)}줄 · {num(r.styleCnt)}개</dd>
        <dt>결재 필요</dt>
        <dd>{r.approvalRequired == null ? "-" : r.approvalRequired ? <b>필요 (특별 할인 {num(r.overLimitStyleNos.length)}개)</b> : "불필요"}</dd>
        <dt>요청 최대 할인율</dt>
        <dd>{r.maxRequestedDiscountRt == null ? "-" : `${num(r.maxRequestedDiscountRt)}%`}</dd>
      </dl>
      {errors && <p className={form.alert} role="alert">틀린 줄 {num(r.errors.length)}개. 고친 파일로 다시 검사하세요. 파일 전체를 받지 않습니다.</p>}
      {r.problem && <p className={form.alert} role="alert">{r.problem}</p>}
      {errors && (
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th className={table.num}>줄</th><th>내용</th></tr></thead>
            <tbody>{r.errors.map((e) => <tr key={e.rowNo + e.message}><td className={`${table.num} ${table.nowrap}`}>{e.rowNo}</td><td>{e.message}</td></tr>)}</tbody>
          </table>
        </div>
      )}
      {r.styles.length > 0 && (
        <div className={table.wrap}>
          <table className={table.table}>
            <thead><tr><th>품번</th><th className={table.num}>최대 할인율</th><th className={table.num}>한도</th><th>특별 할인</th></tr></thead>
            <tbody>
              {r.styles.map((s) => (
                <tr key={s.styleNo}>
                  <td className={table.nowrap}>{s.styleNo}</td>
                  <td className={table.num}>{s.maxDiscountRt == null ? "-" : `${num(s.maxDiscountRt)}%`}</td>
                  <td className={table.num}>{num(s.limitRt)}%</td>
                  <td>{s.overLimit ? <span className={table.badgeStrong}>초과 · 결재</span> : "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {r.approvalRequired != null && !errors && <p className={form.small}>저장하면 이 판정대로 요청이 만들어집니다. 화면의 %는 표시용이고 서버는 금액을 정수 곱셈으로 비교합니다 (PC-280 A).</p>}
    </section>
  );
}
