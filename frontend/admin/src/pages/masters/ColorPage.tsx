import { errorText } from "../../lib/errors";
import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { ColorSwatch } from "../../components/ui/ColorSwatch";
import { OwnImage } from "../../components/ui/OwnImage";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { adminList, COLOR_STOP, day, fetchList, fetchOne, mcodes, txt, when, type MasterOptions, type MRow , useMasterOptions } from "../../lib/productMasters";
import { label } from "../../config/codes";
import { Card, EmptyDetail, MasterShell } from "./MasterShell";
import { ConfirmDialog, EditDialog, StopDialog, type Spec } from "./MasterDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import m from "./Masters.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 10 컬러 (설계 상품마스터 ③ 17~23, PC-250~PC-264 A, PC-354 A, IM-487·IM-488 A).
// 승인·반려는 (PRD_MASTER, APPROVE)를 가진 관리자 중 초안을 등록한 사람이 아닌 사람만 (서버 409 MASTER_SELF_APPROVAL).
const USE: [string, string][] = [["Y", "사용"], ["N", "중지·승인 대기"]];

type Open = { k: "create" | "name" | "standard" | "swatch" | "approve" | "reject" | "stop" | "resume" } | null;

const draft = (r: MRow) => !r.colorApprovedAt && r.colorStopReasonCd === "PREPARING";

function specs(o: MasterOptions | undefined, used: boolean): Record<string, Spec[]> {
  const c = (col: string) => mcodes(o, `PRD_COLOR.${col}`);
  return {
    name: [
      { key: "colorCd", label: "코드 (대문자·숫자 2~4자)", type: "text", upper: true, maxLength: 4, disabled: used,
        hint: used ? "첫 사용 뒤에는 코드를 바꿀 수 없습니다 (PC-263 A)." : "바꾸면 옛 코드는 다시 쓰지 않습니다 (IM-488 A)." },
      { key: "colorNm", label: "표준 이름", type: "text", maxLength: 16, required: true },
      { key: "colorEnglishNm", label: "영문 이름", type: "text", maxLength: 50, required: true },
      { key: "colorFamilyCd", label: "계열", type: "select", list: c("COLOR_FAMILY_CD"), required: true },
      { key: "colorPaletteTypeCd", label: "팔레트", type: "select", list: c("COLOR_PALETTE_TYPE_CD") },
      { key: "colorLightnessBandCd", label: "밝기", type: "select", list: c("COLOR_LIGHTNESS_BAND_CD") },
      { key: "colorSaturationBandCd", label: "채도", type: "select", list: c("COLOR_SATURATION_BAND_CD") },
      { key: "colorUndertoneCd", label: "기조", type: "select", list: c("COLOR_UNDERTONE_CD") },
      { key: "colorSearchAliasJson", label: "검색 별칭", type: "chips", max: 10, maxLength: 30 },
      { key: "colorSelectionCriteriaCn", label: "선택 기준", type: "area", maxLength: 333 },
      { key: "responsibleAdminUserId", label: "담당 관리자", type: "admin", list: adminList(o) },
      { key: "sortSn", label: "정렬", type: "int" },
      { key: "dyeTransferCautionYn", label: "이염 주의 (스타일 등록 때 세탁 주의 문구를 한 번 복사)", type: "yn" },
      { key: "metamerismCheckYn", label: "광원 확인", type: "yn" },
    ],
    standard: [
      { key: "colorHexVal", label: "HEX", type: "hex", maxLength: 7 },
      { key: "externalColorStandardCd", label: "외부 색 기준", type: "select", list: c("EXTERNAL_COLOR_STANDARD_CD") },
      { key: "externalColorReferenceNo", label: "외부 기준 번호", type: "text", maxLength: 30 },
      { key: "referenceCielabLVal", label: "Lab L", type: "dec" },
      { key: "referenceCielabAVal", label: "Lab a", type: "dec" },
      { key: "referenceCielabBVal", label: "Lab b", type: "dec" },
      { key: "colorMeasurementConditionCd", label: "측정 조건", type: "select", list: c("COLOR_MEASUREMENT_CONDITION_CD") },
    ],
    swatch: [
      { key: "referenceSwatchImageUrl", label: "견본 사진 경로", type: "text", maxLength: 300 },
      { key: "referenceSwatchStorageLocationCn", label: "보관 위치", type: "text", maxLength: 66 },
      { key: "referenceSwatchVerifiedAt", label: "확인 일시", type: "datetime" },
      { key: "referenceSwatchReviewDueDt", label: "다음 검토 예정일", type: "date" },
    ],
  };
}

export function ColorPage() {
  const [sp, setSp] = useSearchParams();
  const useYn = sp.get("useYn") ?? "";
  const familyCd = sp.get("familyCd") ?? "";
  const qWord = sp.get("q") ?? "";
  const draftsOnly = sp.get("drafts") === "true";
  const id = Number(sp.get("id") ?? 0);
  const { data: me } = useMe();
  const write = can(me, "PRD_MASTER", "WRITE");
  const approve = can(me, "PRD_MASTER", "APPROVE");
  const o = useMasterOptions().data;
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const [word, setWord] = useState(qWord);
  const q = new URLSearchParams(Object.entries({ useYn, familyCd, q: qWord }).filter(([, v]) => v));
  const list = useQuery({ queryKey: ["masterList", "colors", q.toString()], queryFn: () => fetchList("colors", q) });
  const one = useQuery({ queryKey: ["masterOne", "colors", id], queryFn: () => fetchOne("colors", id), enabled: id > 0 });
  const c = one.data;
  const rows = (list.data ?? []).filter((r) => !draftsOnly || draft(r));
  const family = mcodes(o, "PRD_COLOR.COLOR_FAMILY_CD");
  const stopName = (v: unknown) => label(mcodes(o, "PRD_COLOR.COLOR_STOP_REASON_CD"), v);
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); x.delete("id"); return x; });
  const pick = (n: number) => setSp((p) => { const x = new URLSearchParams(p); x.set("id", String(n)); return x; });
  const done = (t: string) => { setOpen(null); setNotice(t); };
  const isDraft = !!c && draft(c);
  const mine = !!c && c.createdByAdminId === me?.adminUserId;
  const sp2 = specs(o, !!c?.firstUsedAt);
  const status = (r: MRow) => (draft(r) ? <span className={table.badgeStrong}>승인 대기</span> : r.useYn === "Y" ? "사용"
    : <span className={table.badge}>중지 · {stopName(r.colorStopReasonCd)}{r.successorColorCd ? ` → ${String(r.successorColorCd)}` : ""}</span>);
  const edit = (k: "name" | "standard" | "swatch") => (write && c ? <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k })}>편집</button> : null);

  return (
    <>
      <MasterShell
        notice={notice}
        list={
          <>
            {list.error && <p className={form.alert} role="alert">{errorText(list.error)} <button type="button" disabled={list.isFetching} onClick={() => void list.refetch()}>다시 불러오기</button></p>}
            <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); set("q", word.trim()); }}>
              <div className={styles.filterRow}>
                <SelectField label="사용" value={useYn} onChange={(v) => set("useYn", v)} list={USE} empty="전체" />
                <SelectField label="계열" value={familyCd} onChange={(v) => set("familyCd", v)} list={family} empty="전체" />
                <label className={form.field}>
                  <span>찾기 (코드·이름·별칭)</span>
                  <input className={form.control} value={word} onChange={(e) => setWord(e.target.value)} placeholder="예: 와인" />
                </label>
              </div>
              <div className={styles.filterRow}>
                <div className={styles.checks}>
                  <label className={form.check}>
                    <input type="checkbox" checked={draftsOnly} onChange={(e) => set("drafts", e.target.checked ? "true" : "")} />
                    승인 대기만
                  </label>
                </div>
                <div className={styles.buttons}>
                  <button type="submit" className={styles.search}>검색</button>
                  {write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "create" })}>새 컬러</button>}
                </div>
              </div>
            </form>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>코드</th><th>이름</th><th>계열</th><th>상태</th><th>첫 사용</th></tr></thead>
                <tbody>
                  {list.isPending && <LoadingRow cols={5} />}
                  {!list.isPending && !list.error && rows.length === 0 && <tr><td colSpan={5} className={table.empty}>맞는 컬러가 없습니다.</td></tr>}
                  {rows.map((r) => (
                    <tr key={String(r.colorId)} className={`${table.clickable} ${Number(r.colorId) === id ? m.selected : ""}`} onClick={() => pick(Number(r.colorId))}
                      aria-selected={Number(r.colorId) === id}>
                      <td className={table.nowrap}><ColorSwatch hex={r.colorHexVal} label={String(r.colorNm)} />{txt(r.colorCd)}</td>
                      <td className={table.nowrap}>{txt(r.colorNm)}</td>
                      <td className={table.nowrap}>{label(family, r.colorFamilyCd)}</td>
                      <td>{status(r)}</td>
                      <td className={table.nowrap}>{day(r.firstUsedAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        }
        detail={
          !id ? <EmptyDetail text="목록에서 컬러를 고르세요." /> : !c ? (one.isError ? <p className={form.alert} role="alert">{errorText(one.error)} <button type="button" disabled={one.isFetching} onClick={() => void one.refetch()}>다시 불러오기</button></p> : <Loading />) : (
            <>
              <div className={styles.head}>
                <h2 className={styles.title}>
                  <ColorSwatch hex={c.colorHexVal} label={String(c.colorNm)} />
                  {txt(c.colorCd)} {txt(c.colorNm)} {status(c)}
                </h2>
                <p className={styles.sub}>
                  등록 {txt(c.createdByAdminNm)} · {when(c.createdAt)}
                  {c.colorApprovedAt ? ` · 승인 ${txt(c.colorApprovedByAdminNm)} · ${when(c.colorApprovedAt)}` : ""}
                </p>
              </div>
              {isDraft && (
                <Card title="승인 (⑲)"
                  tools={approve && !mine && <>
                    <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "approve" })}>승인</button>
                    <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "reject" })}>반려</button>
                  </>}>
                  <p className={form.small}>
                    {mine ? "등록한 관리자는 승인·반려할 수 없습니다. 승인 권한이 있는 다른 관리자가 합니다 (PC-354 A)."
                      : approve ? "승인하면 사용이 시작됩니다. 반려하면 초안을 지우고 코드는 다시 쓰지 않습니다."
                        : "승인 권한이 있는 관리자가 승인합니다."}
                  </p>
                </Card>
              )}
              <Card title="이름·분류 (⑱)" tools={edit("name")}>
                <dl className={table.dl}>
                  <dt>코드</dt><dd>{txt(c.colorCd)}{c.firstUsedAt ? ` (첫 사용 ${day(c.firstUsedAt)}, 바꿀 수 없음)` : ""}</dd>
                  <dt>영문</dt><dd>{txt(c.colorEnglishNm)}</dd>
                  <dt>계열 · 팔레트</dt><dd>{label(family, c.colorFamilyCd)} · {label(mcodes(o, "PRD_COLOR.COLOR_PALETTE_TYPE_CD"), c.colorPaletteTypeCd)}</dd>
                  <dt>밝기 · 채도 · 기조</dt>
                  <dd>{label(mcodes(o, "PRD_COLOR.COLOR_LIGHTNESS_BAND_CD"), c.colorLightnessBandCd)} · {label(mcodes(o, "PRD_COLOR.COLOR_SATURATION_BAND_CD"), c.colorSaturationBandCd)} · {label(mcodes(o, "PRD_COLOR.COLOR_UNDERTONE_CD"), c.colorUndertoneCd)}</dd>
                  <dt>검색 별칭</dt><dd>{txt(c.colorSearchAliasJson)}</dd>
                  <dt>선택 기준</dt><dd>{txt(c.colorSelectionCriteriaCn)}</dd>
                  <dt>담당 · 정렬</dt><dd>{txt(c.responsibleAdminNm)} · {txt(c.sortSn)}</dd>
                  <dt>품질 주의 (㉒)</dt><dd>이염 주의 {c.dyeTransferCautionYn === "Y" ? "☑" : "☐"} · 광원 확인 {c.metamerismCheckYn === "Y" ? "☑" : "☐"}</dd>
                </dl>
                <p className={form.small}>다른 컬러의 이름·별칭과 겹치면 저장하지 않습니다 (공백·대소문자 무시, IM-487 A).</p>
              </Card>
              <Card title={`표준 기준 · 개정 v${txt(c.colorStandardVer)} (⑳)`} tools={edit("standard")}>
                <dl className={table.dl}>
                  <dt>HEX</dt><dd><ColorSwatch hex={c.colorHexVal} />{txt(c.colorHexVal)}</dd>
                  <dt>외부 기준</dt><dd>{label(mcodes(o, "PRD_COLOR.EXTERNAL_COLOR_STANDARD_CD"), c.externalColorStandardCd)} {txt(c.externalColorReferenceNo)}</dd>
                  <dt>Lab</dt><dd>{txt(c.referenceCielabLVal)} · {txt(c.referenceCielabAVal)} · {txt(c.referenceCielabBVal)}</dd>
                  <dt>측정 조건</dt><dd>{label(mcodes(o, "PRD_COLOR.COLOR_MEASUREMENT_CONDITION_CD"), c.colorMeasurementConditionCd)}</dd>
                  <dt>개정 일시</dt><dd>{when(c.colorStandardChangedAt)}</dd>
                </dl>
                <p className={form.small}>승인된 컬러는 기준이 바뀌면 개정 번호가 1 오릅니다 (PC-254 A).</p>
              </Card>
              <Card title="기준 견본 (㉑)" tools={edit("swatch")}>
                <dl className={table.dl}>
                  <dt>견본 사진</dt><dd>{c.referenceSwatchImageUrl ? <OwnImage url={c.referenceSwatchImageUrl} alt={`${String(c.colorNm)} 견본`} className={m.logo} /> : "-"}</dd>
                  <dt>보관 위치</dt><dd>{txt(c.referenceSwatchStorageLocationCn)}</dd>
                  <dt>확인 일시</dt><dd>{when(c.referenceSwatchVerifiedAt)}</dd>
                  <dt>다음 검토</dt><dd>{day(c.referenceSwatchReviewDueDt)}</dd>
                </dl>
              </Card>
              {!isDraft && c.colorCd !== "NONE" && (
                <Card title="사용 상태 (㉓)"
                  tools={write && (c.useYn === "Y"
                    ? <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "stop" })}>사용 중지</button>
                    : <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "resume" })}>재개</button>)}>
                  <dl className={table.dl}>
                    <dt>사용</dt><dd>{c.useYn === "Y" ? "사용" : `중지 · ${stopName(c.colorStopReasonCd)}`}</dd>
                    <dt>상세 사유</dt><dd>{txt(c.colorStopReasonCn)}</dd>
                    <dt>후속 컬러</dt><dd>{c.successor ? `${txt((c.successor as MRow).cd)} ${txt((c.successor as MRow).nm)}` : "-"}</dd>
                    <dt>바뀐 일시</dt><dd>{when(c.useStatusChangedAt)}</dd>
                  </dl>
                  <p className={form.small}>중지는 새 선택만 막고, 이미 이 컬러를 쓰는 스타일 컬러는 옮기지 않습니다 (PC-252 A).</p>
                </Card>
              )}
              <p className={form.small}>변경 기록: 이름·코드·기준·사용 여부는 데이터 변경 로그에 남습니다.</p>
            </>
          )
        }
      />
      {open?.k === "create" && (
        <EditDialog kind="colors" title="새 컬러" row={{}} create onClose={() => setOpen(null)}
          onDone={(t, saved) => { done("초안을 저장했습니다. 다른 관리자가 승인하면 사용이 시작됩니다."); void t; if (saved?.colorId) pick(Number(saved.colorId)); }}
          note="초안은 사용 시작 전(승인 대기)으로 저장되고, 등록한 사람이 아닌 승인 권한자가 승인합니다 (PC-250 A, PC-354 A)."
          specs={[sp2.name[0], sp2.name[1], sp2.name[2], sp2.name[3], sp2.name[4], sp2.standard[0], sp2.name[8]].map((s) => ({ ...s, disabled: false, hint: undefined, required: s.required || s.key === "colorCd" }))} />
      )}
      {c && open && (open.k === "name" || open.k === "standard" || open.k === "swatch") && (
        <EditDialog kind="colors" row={c} specs={sp2[open.k]} onClose={() => setOpen(null)} onDone={done}
          title={`${String(c.colorCd)} ${{ name: "이름·분류", standard: "표준 기준", swatch: "기준 견본" }[open.k]} 편집`} />
      )}
      {c && open?.k === "approve" && (
        <ConfirmDialog kind="colors" row={c} action="approve" title={`${String(c.colorCd)} ${String(c.colorNm)} 승인`} okText="승인" done="승인했습니다. 이제 상품 등록에서 고를 수 있습니다."
          onClose={() => setOpen(null)} onDone={done}>
          <p className={form.small}>승인하면 사용이 시작되고 승인 일시·관리자가 남습니다.</p>
        </ConfirmDialog>
      )}
      {c && open?.k === "reject" && (
        <ConfirmDialog kind="colors" row={c} action="reject" title={`${String(c.colorCd)} ${String(c.colorNm)} 반려`} okText="반려" done={`반려했습니다. 코드 ${String(c.colorCd)}는 다시 쓰지 않습니다.`}
          onClose={() => setOpen(null)} onDone={(t) => { done(t); setSp((p) => { const x = new URLSearchParams(p); x.delete("id"); return x; }); }}>
          <p className={form.small}>초안을 지우고 코드 {String(c.colorCd)}는 다시 쓰지 않습니다 (PC-250 A).</p>
        </ConfirmDialog>
      )}
      {c && open?.k === "stop" && (
        <StopDialog kind="colors" row={c} title={`${String(c.colorCd)} 사용 중지`} reasons={mcodes(o, "PRD_COLOR.COLOR_STOP_REASON_CD", COLOR_STOP)}
          successorKey="successorColorId" allowSuccessor={["DUPLICATE_MERGED", "PALETTE_RETIRED"]} needSuccessor={["DUPLICATE_MERGED"]}
          successors={(list.data ?? []).filter((r) => r.colorId !== c.colorId && r.useYn === "Y").map((r) => [String(r.colorId), `${String(r.colorCd)} ${String(r.colorNm)}`] as const)}
          note="중복 통합이면 후속 컬러(승인된 사용 중 컬러)를 꼭 고릅니다 (PC-252 A)." onClose={() => setOpen(null)} onDone={done} />
      )}
      {c && open?.k === "resume" && (
        <ConfirmDialog kind="colors" row={c} action="resume" title={`${String(c.colorCd)} 재개`} okText="재개" done="컬러를 다시 열었습니다." onClose={() => setOpen(null)} onDone={done}>
          <p className={form.small}>승인된 컬러만 다시 엽니다. 중지 사유·후속 컬러는 지워집니다.</p>
        </ConfirmDialog>
      )}
    </>
  );
}
