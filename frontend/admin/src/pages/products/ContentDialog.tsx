import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import {
  columnCodes, groupCodes, parseJson, requestRevision, REVISION_SENT, revisionMode, styleEditable, toRevisionColumns, updateContent, type StyleOptions,
} from "../../lib/products";
import { RevisionNotice } from "./StyleDialogs";
import type { Row } from "../../lib/orders";
import { label } from "../../config/codes";
import { useStyleRefresh } from "../../lib/useStyleRefresh";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Products.module.css";

// 관리자 07 상세 콘텐츠 창 (설계 관리자_상품_화면.pdf ⑦, 구현 IM-597 A: JSON 칸도 칸별 폼). 저장은 PUT /styles/{id}/content 한 번.
// 고시 항목 이름은 품목군마다 처음 줄을 채워 주고 줄을 더하거나 지울 수 있다. 실측은 소분류의 측정 부위 × 이 스타일 SKU 사이즈 표.
// 목록에 없는 기존 값(데이터에 있던 다른 키·기호)은 지우지 않고 그대로 보인다.
const FORM = "content-dialog-form";

/** 품목군별 처음 고시 항목 (상품정보제공 고시 별표의 의류·구두·가방·패션잡화 항목 중 다른 칸에서 오지 않는 것, 반영 해석).
 *  제조자·수입자·제조국·제조연월은 아래 칸, 품질보증 기준·A/S는 브랜드 기본값 */
const NOTICE_TEMPLATE: Record<string, string[]> = {
  CLOTHING: ["소재", "색상", "치수", "세탁방법", "취급 시 주의사항"],
  SHOES: ["소재", "색상", "치수", "굽 높이", "취급 시 주의사항"],
  BAG: ["종류", "소재", "색상", "크기", "취급 시 주의사항"],
  FASHION_ACCESSORY: ["종류", "소재", "치수", "취급 시 주의사항"],
};

/** 자주 쓰는 제조국 (ISO 3166-1 alpha-2). 국가 공통코드 그룹(COUNTRY)은 파일 적재 예정이라 화면 목록 + 직접 입력 (반영 해석) */
const COUNTRIES: [string, string][] = [
  ["KR", "대한민국"], ["CN", "중국"], ["VN", "베트남"], ["IT", "이탈리아"], ["PT", "포르투갈"], ["IN", "인도"],
  ["BD", "방글라데시"], ["ID", "인도네시아"], ["TR", "튀르키예"], ["JP", "일본"], ["FR", "프랑스"], ["US", "미국"],
];

/** AI 초안을 넣을 수 있는 칸: 문구만. 고시·인증·실측 같은 사실 값은 사람이 직접 적는다 */
const AI_FIELDS = ["SUMMARY_DESC", "DESIGNER_NOTE_CN", "STYLING_TIP_CN", "META_TITLE_NM", "META_DESC"];

type Kv = { key: string; value: string };

function toRows(obj: Record<string, unknown>, template: string[]): Kv[] {
  const keys = [...template, ...Object.keys(obj).filter((k) => !template.includes(k))];
  return keys.map((k) => ({ key: k, value: obj[k] === undefined || obj[k] === null ? "" : String(obj[k]) }));
}

function KvEditor({ legend, rows, onChange, required = [], keyLabel = "항목", disabled }: {
  legend: string; rows: Kv[]; onChange: (r: Kv[]) => void; required?: string[]; keyLabel?: string; disabled?: boolean;
}) {
  const put = (i: number, p: Partial<Kv>) => onChange(rows.map((r, j) => (j === i ? { ...r, ...p } : r)));
  return (
    <fieldset className={form.fieldset}>
      <legend className={form.legend}>{legend}</legend>
      <div className={table.wrap}>
        <table className={table.table}>
          <thead>
            <tr>
              <th>{keyLabel}</th>
              <th>값</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {rows.map((r, i) => (
              <tr key={i}>
                <td>
                  <input className={`${form.control} ${own.cellInput}`} value={r.key} aria-label={`${keyLabel} ${i + 1}`} onChange={(e) => put(i, { key: e.target.value })}
                    disabled={disabled || required.includes(r.key)} />
                  {required.includes(r.key) && <div className={styles.muted}>필수</div>}
                </td>
                <td>
                  <input className={`${form.control} ${own.cellInput}`} value={r.value} aria-label={`${r.key || keyLabel} 값`} onChange={(e) => put(i, { value: e.target.value })} disabled={disabled} />
                </td>
                <td>
                  {!required.includes(r.key) && !disabled && (
                    <button type="button" className={form.textLink} onClick={() => onChange(rows.filter((_, j) => j !== i))}>
                      지우기
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {!disabled && (
        <button type="button" className={styles.tool} onClick={() => onChange([...rows, { key: "", value: "" }])}>
          줄 더하기
        </button>
      )}
    </fieldset>
  );
}

function fromRows(rows: Kv[]): Record<string, string> | null {
  const o: Record<string, string> = {};
  for (const r of rows) if (r.key.trim() !== "" && r.value.trim() !== "") o[r.key.trim()] = r.value.trim();
  return Object.keys(o).length ? o : null;
}

/** 태그: Enter·쉼표로 더하고 × 로 지움 (# 없이 저장) */
function TagInput({ value, onChange, disabled }: { value: string[]; onChange: (v: string[]) => void; disabled?: boolean }) {
  const [text, setText] = useState("");
  const add = () => {
    const t = text.replace(/^#/, "").trim();
    if (t !== "" && !value.includes(t)) onChange([...value, t]);
    setText("");
  };
  return (
    <div className={form.field}>
      <span>태그</span>
      <div className={styles.rowTools}>
        {value.map((t) => (
          <span key={t} className={table.badge}>
            #{t}
            {!disabled && (
              <button type="button" className={form.textLink} aria-label={`${t} 태그 지우기`} onClick={() => onChange(value.filter((x) => x !== t))}>
                ×
              </button>
            )}
          </span>
        ))}
      </div>
      {!disabled && (
        <input className={form.control} value={text} placeholder="태그를 쓰고 Enter" aria-label="태그 입력" onChange={(e) => setText(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === "Enter" || e.key === ",") {
              e.preventDefault();
              add();
            }
          }}
          onBlur={add} />
      )}
    </div>
  );
}

export function ContentDialog({ options: o, style: s, content: c, names, sizes, draft, onClose, onDone }: {
  options: StyleOptions | undefined; style: Row; content: Record<string, unknown>; names: Row; sizes: string[];
  /** AI 초안에서 "이 칸에 넣기"로 연 칸 하나 (IM-1003 A). 창을 채우기만 하고 저장은 사람이 누른다 */
  draft?: { field: string; value: string };
  onClose: () => void; onDone: (text: string) => void;
}) {
  const refresh = useStyleRefresh();
  const revising = revisionMode(s);
  const locked = !styleEditable(s) && !revising;
  const drafted = draft && AI_FIELDS.includes(draft.field) ? draft : undefined;
  const str = (k: string) => (drafted?.field === k ? drafted.value : c[k] === null || c[k] === undefined ? "" : String(c[k]));
  const ai = (k: string, name: string) => (drafted?.field === k ? `${name} · AI 제안 (확정 전)` : name);
  const group = String(names.ITEM_NOTICE_GROUP_CD ?? "CLOTHING");
  const parts = parseJson<string[]>(names.SIZE_MEASUREMENT_PART_JSON, []);
  const requiredAttrs = parseJson<string[]>(names.REQUIRED_DETAIL_ATTRIBUTE_JSON, []);
  const partNames = groupCodes(o, "MEASUREMENT_PART");

  const [maker, setMaker] = useState(str("MANUFACTURER_NM"));
  const [importer, setImporter] = useState(str("IMPORTER_NM"));
  const [countries, setCountries] = useState<string[]>(parseJson<string[]>(c.MANUFACTURING_COUNTRY_JSON, []));
  const [countryText, setCountryText] = useState("");
  const [madeYm, setMadeYm] = useState(str("EARLIEST_STOCK_MANUFACTURED_YM"));
  const [notice, setNotice] = useState<Kv[]>(toRows(parseJson<Record<string, unknown>>(c.ITEM_NOTICE_JSON, {}), NOTICE_TEMPLATE[group] ?? []));
  const [care, setCare] = useState<string[]>(parseJson<string[]>(c.CARE_SYMBOL_JSON, []));
  const [measure, setMeasure] = useState<Record<string, Record<string, unknown>>>(parseJson(c.SIZE_MEASUREMENT_JSON, {}));
  const [certType, setCertType] = useState(str("CERTIFICATION_TYPE_CD"));
  const [certNo, setCertNo] = useState(str("CERTIFICATION_NO"));
  const [certEnd, setCertEnd] = useState(str("CERTIFICATION_VALID_TO_DT").slice(0, 10));
  const [fit, setFit] = useState(str("FIT_CD"));
  const [mood, setMood] = useState(str("STYLE_MOOD_CD"));
  const [mood2, setMood2] = useState(str("SECONDARY_STYLE_MOOD_CD"));
  const [thick, setThick] = useState(str("THICKNESS_CD"));
  const [stretch, setStretch] = useState(str("STRETCH_CD"));
  const [sheer, setSheer] = useState(str("SHEERNESS_CD"));
  const [lining, setLining] = useState(str("LINING_CD"));
  const [sf, setSf] = useState(c.SPRING_FALL_WEARING_YN === "Y");
  const [summer, setSummer] = useState(c.SUMMER_WEARING_YN === "Y");
  const [winter, setWinter] = useState(c.WINTER_WEARING_YN === "Y");
  const [attrs, setAttrs] = useState<Kv[]>(toRows(parseJson<Record<string, unknown>>(c.DETAIL_ATTRIBUTE_JSON, {}), requiredAttrs));
  const [summary, setSummary] = useState(str("SUMMARY_DESC"));
  const [note, setNote] = useState(str("DESIGNER_NOTE_CN"));
  const [tip, setTip] = useState(str("STYLING_TIP_CN"));
  const [tags, setTags] = useState<string[]>(parseJson<string[]>(c.TAG_JSON, []));
  const [metaTitle, setMetaTitle] = useState(str("META_TITLE_NM"));
  const [metaDesc, setMetaDesc] = useState(str("META_DESC"));

  // 실측 열: 소분류 측정 부위 + 데이터에 있던 다른 부위
  const extraParts = [...new Set(Object.values(measure).flatMap((v) => Object.keys(v ?? {})))].filter((p) => !parts.includes(p));
  const cols = [...parts, ...extraParts];
  const rowsSizes = [...sizes, ...Object.keys(measure).filter((z) => !sizes.includes(z))];
  const setCell = (size: string, part: string, v: string) =>
    setMeasure((m) => {
      const row = { ...(m[size] ?? {}) };
      if (v === "") delete row[part];
      else row[part] = Number(v);
      const next = { ...m, [size]: row };
      if (Object.keys(row).length === 0) delete next[size];
      return next;
    });
  const careCodes = groupCodes(o, "CARE_SYMBOL");
  const careAll = [...careCodes, ...care.filter((x) => !careCodes.some(([cd]) => cd === x)).map((x) => [x, x] as const)];
  const abroad = countries.some((x) => x !== "KR");
  const missingAttrs = requiredAttrs.filter((k) => !attrs.some((r) => r.key === k && r.value.trim() !== ""));

  const m = useMutation({
    mutationFn: async () => {
      const b = {
        rowVer: Number(c.ROW_VER), manufacturerNm: maker.trim() || null, importerNm: importer.trim() || null,
        manufacturingCountry: countries.length ? countries : null, earliestStockManufacturedYm: madeYm || null, itemNotice: fromRows(notice),
        careSymbol: care.length ? care : null, sizeMeasurement: Object.keys(measure).length ? measure : null, certificationTypeCd: certType || null,
        certificationNo: certNo.trim() || null, certificationValidToDt: certEnd || null, fitCd: fit || null, styleMoodCd: mood || null,
        secondaryStyleMoodCd: mood2 || null, thicknessCd: thick || null, stretchCd: stretch || null, sheernessCd: sheer || null,
        liningCd: lining || null, springFallWearingYn: sf ? "Y" : "N", summerWearingYn: summer ? "Y" : "N", winterWearingYn: winter ? "Y" : "N",
        detailAttribute: fromRows(attrs), summaryDesc: summary.trim() || null, designerNoteCn: note.trim() || null, stylingTipCn: tip.trim() || null,
        tags: tags.length ? tags : null, metaTitleNm: metaTitle.trim() || null, metaDesc: metaDesc.trim() || null,
      };
      if (revising) await requestRevision(Number(s.STYLE_ID), { content: toRevisionColumns(b), contentRowVersionNo: Number(c.ROW_VER) });
      else await updateContent(Number(s.STYLE_ID), b);
    },
    onSuccess: () => (refresh(), onDone(revising ? REVISION_SENT : "상세 콘텐츠를 저장했습니다.")),
    onError: refresh,
  });
  const ymOk = madeYm === "" || /^\d{6}$/.test(madeYm);
  const sel = (col: string) => columnCodes(o, `PRD_STYLE_CONTENT.${col}`);

  return (
    <Dialog title={revising ? "상세 콘텐츠 수정 요청" : "상세 콘텐츠"} open wide onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={!locked && ymOk} okText={revising ? "수정 심사 요청" : "저장"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        {(m.error || !ymOk) && (
          <p className={form.alert} role="alert">
            {m.error ? errorText(m.error) : "제조연월은 숫자 6자리(YYYYMM)입니다."}
          </p>
        )}
        <RevisionNotice style={s} />
        {draft && (
          <p className={form.notice} role="status">
            {drafted ? "AI가 제안한 문구를 아래 문구 칸에 넣었습니다. 내용을 확인하고 저장해야 반영됩니다." : "이 창에 넣을 수 없는 칸의 제안입니다. 필요하면 직접 적어 주세요."}
          </p>
        )}

        <fieldset className={form.fieldset}>
          <legend className={form.legend}>제조·수입</legend>
          <div className={styles.pair}>
            <label className={form.field}>
              <span>제조자</span>
              <input className={form.control} value={maker} onChange={(e) => setMaker(e.target.value)} disabled={locked} maxLength={66} />
            </label>
            <label className={form.field}>
              <span>수입자{abroad ? " (국외 제조라 필수)" : ""}</span>
              <input className={form.control} value={importer} onChange={(e) => setImporter(e.target.value)} disabled={locked} maxLength={66} />
            </label>
            <label className={form.field}>
              <span>최초 입고분 제조연월 (YYYYMM)</span>
              <input className={form.control} inputMode="numeric" value={madeYm} onChange={(e) => setMadeYm(e.target.value.replace(/[^0-9]/g, "").slice(0, 6))} disabled={locked} />
            </label>
          </div>
          <div className={form.field}>
            <span>제조국 (생산 차수마다 다르면 모두)</span>
            <div className={own.checkWrap}>
              {[...COUNTRIES, ...countries.filter((x) => !COUNTRIES.some(([cd]) => cd === x)).map((x) => [x, x] as [string, string])].map(([cd, nm]) => (
                <label key={cd} className={form.check}>
                  <input type="checkbox" checked={countries.includes(cd)} disabled={locked}
                    onChange={(e) => setCountries(e.target.checked ? [...countries, cd] : countries.filter((x) => x !== cd))} />
                  {nm}
                </label>
              ))}
            </div>
            {!locked && (
              <div className={styles.zip}>
                <input className={form.control} value={countryText} aria-label="다른 제조국 코드" placeholder="다른 나라 코드 (예: MM)"
                  onChange={(e) => setCountryText(e.target.value.toUpperCase().replace(/[^A-Z]/g, "").slice(0, 2))} />
                <button type="button" className={styles.cancel} disabled={countryText.length !== 2 || countries.includes(countryText)}
                  onClick={() => (setCountries([...countries, countryText]), setCountryText(""))}>
                  더하기
                </button>
              </div>
            )}
          </div>
        </fieldset>

        <KvEditor legend={`상품정보제공 고시 (${label(groupCodes(o, "ITEM_NOTICE_GROUP"), group)})`} rows={notice} onChange={setNotice} disabled={locked} />

        <fieldset className={form.fieldset}>
          <legend className={form.legend}>세탁·취급 기호</legend>
          <div className={own.checkWrap}>
            {careAll.map(([cd, nm]) => (
              <label key={cd} className={form.check}>
                <input type="checkbox" checked={care.includes(cd)} disabled={locked} onChange={(e) => setCare(e.target.checked ? [...care, cd] : care.filter((x) => x !== cd))} />
                {nm}
              </label>
            ))}
          </div>
        </fieldset>

        <fieldset className={form.fieldset}>
          <legend className={form.legend}>실측 (cm, 소분류 측정 부위 × SKU 사이즈)</legend>
          {rowsSizes.length === 0 || cols.length === 0 ? (
            <p className={form.small}>{rowsSizes.length === 0 ? "SKU를 먼저 더하면 사이즈마다 실측 칸이 생깁니다." : "이 소분류에는 측정 부위가 없습니다."}</p>
          ) : (
            <div className={table.wrap}>
              <table className={table.table}>
                <thead>
                  <tr>
                    <th>사이즈</th>
                    {cols.map((p) => (
                      <th key={p} className={table.num}>
                        {label(partNames, p)}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {rowsSizes.map((z) => (
                    <tr key={z}>
                      <td>
                        {z}
                        {!sizes.includes(z) && <div className={styles.muted}>SKU 없음</div>}
                      </td>
                      {cols.map((p) => (
                        <td key={p} className={table.num}>
                          <input className={`${form.control} ${styles.qty}`} inputMode="decimal" aria-label={`${z} ${label(partNames, p)}`} disabled={locked}
                            value={measure[z]?.[p] === undefined ? "" : String(measure[z][p])}
                            onChange={(e) => setCell(z, p, e.target.value.replace(/[^0-9.]/g, ""))} />
                        </td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </fieldset>

        <fieldset className={form.fieldset}>
          <legend className={form.legend}>속성</legend>
          <div className={styles.pair}>
            <SelectField label="핏" value={fit} onChange={setFit} list={sel("FIT_CD")} empty="없음" />
            <SelectField label="두께감" value={thick} onChange={setThick} list={sel("THICKNESS_CD")} empty="없음" />
            <SelectField label="무드" value={mood} onChange={setMood} list={sel("STYLE_MOOD_CD")} empty="없음" />
            <SelectField label="보조 무드" value={mood2} onChange={setMood2} list={sel("SECONDARY_STYLE_MOOD_CD")} empty="없음" />
            <SelectField label="신축성" value={stretch} onChange={setStretch} list={sel("STRETCH_CD")} empty="없음" />
            <SelectField label="비침" value={sheer} onChange={setSheer} list={sel("SHEERNESS_CD")} empty="없음" />
            <SelectField label="안감" value={lining} onChange={setLining} list={sel("LINING_CD")} empty="없음" />
          </div>
          <div className={styles.checks}>
            <label className={form.check}>
              <input type="checkbox" checked={sf} onChange={(e) => setSf(e.target.checked)} disabled={locked} />봄·가을
            </label>
            <label className={form.check}>
              <input type="checkbox" checked={summer} onChange={(e) => setSummer(e.target.checked)} disabled={locked} />여름
            </label>
            <label className={form.check}>
              <input type="checkbox" checked={winter} onChange={(e) => setWinter(e.target.checked)} disabled={locked} />겨울
            </label>
          </div>
        </fieldset>

        <KvEditor legend={`상세 속성${missingAttrs.length ? ` (필수 빠짐: ${missingAttrs.join(", ")})` : ""}`} keyLabel="속성 키" rows={attrs} onChange={setAttrs}
          required={requiredAttrs} disabled={locked} />

        <fieldset className={form.fieldset}>
          <legend className={form.legend}>안전 인증</legend>
          <div className={styles.pair}>
            <SelectField label="인증 유형" value={certType} onChange={setCertType} list={sel("CERTIFICATION_TYPE_CD")} empty="없음" />
            <label className={form.field}>
              <span>인증 번호</span>
              <input className={form.control} value={certNo} onChange={(e) => setCertNo(e.target.value)} disabled={locked} />
            </label>
            <label className={form.field}>
              <span>유효 종료일</span>
              <input type="date" className={form.control} value={certEnd} onChange={(e) => setCertEnd(e.target.value)} disabled={locked} />
            </label>
          </div>
        </fieldset>

        <fieldset className={form.fieldset}>
          <legend className={form.legend}>문구</legend>
          <MemoField label={ai("SUMMARY_DESC", "요약 설명")} value={summary} onChange={setSummary} maxLength={333} />
          <MemoField label={ai("DESIGNER_NOTE_CN", "디자이너 노트")} value={note} onChange={setNote} maxLength={1000} />
          <MemoField label={ai("STYLING_TIP_CN", "스타일링 팁")} value={tip} onChange={setTip} maxLength={1000} />
          <TagInput value={tags} onChange={setTags} disabled={locked} />
        </fieldset>

        <fieldset className={form.fieldset}>
          <legend className={form.legend}>검색엔진 표시</legend>
          <label className={form.field}>
            <span>{ai("META_TITLE_NM", "메타 제목")}</span>
            <input className={form.control} value={metaTitle} onChange={(e) => setMetaTitle(e.target.value)} disabled={locked} maxLength={66} />
          </label>
          <MemoField label={ai("META_DESC", "메타 설명")} value={metaDesc} onChange={setMetaDesc} maxLength={166} />
        </fieldset>
      </form>
    </Dialog>
  );
}
