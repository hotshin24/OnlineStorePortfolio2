import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { isApiError } from "../../lib/api";
import {
  addCodeValue, groupLocked, policyProblem, updateCodeGroup, updateCodeValue, updatePolicy, useCodeRefresh,
  type CodeGroupDetail, type CodeValue,
} from "../../lib/opsSettings";
import { ATTR_VALUE_TYPE, label, POLICY_APPLY_SCOPE, POLICY_UNIT } from "../../config/codes";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 관리자 13 공통코드 처리 창. 성공·실패 모두 그룹을 다시 읽는다 (409 ROW_VERSION_CONFLICT면 최신 값을 보여 줌). 최종 판단은 서버
const FORM = "code-dialog-form";
const YN = [["Y", "Y (사용)"], ["N", "N (사용 중지)"]] as const;

function Text({ label: l, value, set, max, required, disabled }: { label: string; value: string; set: (v: string) => void; max: number; required?: boolean; disabled?: boolean }) {
  return (
    <label className={form.field}>
      <span>{l}</span>
      <input className={form.control} value={value} maxLength={max} required={required} disabled={disabled} onChange={(e) => set(e.target.value)} />
    </label>
  );
}

/** 그룹 이름·영문·설명·사용 여부. CHECK·정책 그룹은 사용 여부 잠금 (CM-19 A) */
export function GroupDialog({ g, onClose, onDone }: { g: CodeGroupDetail; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useCodeRefresh();
  const [nm, setNm] = useState(g.codeGroupNm);
  const [en, setEn] = useState(g.codeGroupEnglishNm);
  const [desc, setDesc] = useState(g.codeGroupDesc ?? "");
  const [use, setUse] = useState(g.useYn);
  const body = { codeGroupNm: nm.trim(), codeGroupEnglishNm: en.trim(), codeGroupDesc: desc.trim() || null, useYn: use };
  const changed = nm.trim() !== g.codeGroupNm || en.trim() !== g.codeGroupEnglishNm || (desc.trim() || null) !== g.codeGroupDesc || use !== g.useYn;
  const m = useMutation({ mutationFn: () => updateCodeGroup(g, body), onSettled: refresh, onSuccess: () => onDone("그룹을 저장했습니다.") });
  return (
    <Dialog title={`그룹 ${g.codeGroupCd} 편집`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={changed && nm.trim() !== "" && en.trim() !== ""} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <Text label="이름" value={nm} set={setNm} max={50} required />
        <Text label="영문 이름" value={en} set={setEn} max={100} required />
        <MemoField label="설명" value={desc} onChange={setDesc} maxLength={1000} />
        <SelectField label="사용 여부" value={use} onChange={setUse} list={YN} disabled={groupLocked(g)} />
        {groupLocked(g) && <p className={form.small}>업무 CHECK에 쓰거나 정책 그룹이라 사용 여부는 Flyway로만 바꿉니다 (CM-19 A).</p>}
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 값 추가(v 없음)·수정. 잠긴 그룹·화면 수정 불가 값은 이름·영문·설명·정렬만 */
export function ValueDialog({ g, v, onClose, onDone }: { g: CodeGroupDetail; v?: CodeValue; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useCodeRefresh();
  const create = !v;
  const locked = groupLocked(g) || v?.adminValueEditYn === "N";
  const [cd, setCd] = useState(v?.codeCd ?? "");
  const [nm, setNm] = useState(v?.codeNm ?? "");
  const [en, setEn] = useState(v?.codeEnglishNm ?? "");
  const [desc, setDesc] = useState(v?.codeDesc ?? "");
  const [sort, setSort] = useState(v ? String(v.sortSn) : "");
  const [use, setUse] = useState(v?.useYn ?? "Y");
  const [attrs, setAttrs] = useState<Record<number, string>>(() =>
    Object.fromEntries(g.attrs.map((a) => [a.no, (v?.[`attr${a.no}Val` as keyof CodeValue] as string | null) ?? ""])));
  const m = useMutation({
    mutationFn: () => {
      const body: Record<string, unknown> = { codeNm: nm.trim(), codeEnglishNm: en.trim(), codeDesc: desc.trim() || null };
      if (sort.trim()) body.sortSn = Number(sort);
      if (!locked) {
        body.useYn = use;
        for (const a of g.attrs) body[`attr${a.no}Val`] = attrs[a.no].trim() || null;
      }
      if (create) return addCodeValue(g.codeGroupCd, { ...body, codeCd: cd.trim() });
      return updateCodeValue(v, body);
    },
    onSettled: refresh,
    onSuccess: () => onDone(create ? `값 ${cd.trim()}을 더했습니다.` : "값을 저장했습니다."),
  });
  const ok = nm.trim() !== "" && en.trim() !== "" && (!create || /^[A-Z0-9][A-Z0-9_]{0,49}$/.test(cd.trim())) && (sort.trim() === "" || /^\d{1,5}$/.test(sort.trim()));
  return (
    <Dialog title={create ? `${g.codeGroupCd}에 값 추가` : `${g.codeGroupCd}.${v.codeCd} 수정`} open onClose={onClose} wide={g.attrs.length > 1}
      actions={<DialogActions busy={m.isPending} ok={ok} okText={create ? "더하기" : "저장"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {create
          ? <Text label="코드 (영문 대문자·숫자·밑줄, 바꿀 수 없음)" value={cd} set={(x) => setCd(x.toUpperCase())} max={50} required />
          : <p className={form.small}>코드 {v.codeCd}는 바꾸지 않습니다. 그룹·값은 지우지 않고 사용 여부로만 멈춥니다 (CM-22 A).</p>}
        <Text label="이름" value={nm} set={setNm} max={50} required />
        <Text label="영문 이름" value={en} set={setEn} max={100} required />
        <MemoField label="설명" value={desc} onChange={setDesc} maxLength={500} />
        <Text label={create ? "정렬 (비우면 마지막 + 10)" : "정렬"} value={sort} set={setSort} max={5} />
        {locked ? (
          <p className={form.small}>업무 CHECK 그룹이거나 화면 수정 불가 값이라 사용 여부·추가 속성은 Flyway로만 바꿉니다 (CM-19 A).</p>
        ) : (
          <>
            <SelectField label="사용 여부" value={use} onChange={setUse} list={YN} />
            {g.attrs.map((a) => (
              <Text key={a.no} label={`${a.name} (ATTR${a.no}, ${label(ATTR_VALUE_TYPE, a.typeCd) || "형식 없음"}${a.refGroupCd ? ` · ${a.refGroupCd}` : ""})`}
                value={attrs[a.no]} set={(x) => setAttrs((s) => ({ ...s, [a.no]: x }))} max={200} />
            ))}
          </>
        )}
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 정책값 수정 (IM-699 A): 지금 값·단위·형식·허용 범위를 보이고 화면에서도 형식·범위를 검사, 400이면 서버 문구 */
export function PolicyDialog({ v, onClose, onDone }: { v: CodeValue; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useCodeRefresh();
  const [value, setValue] = useState(v.attr1Val ?? "");
  const [why, setWhy] = useState("");
  const problem = policyProblem(v.attr3Val, value, v.attr4Val, v.attr5Val);
  const m = useMutation({ mutationFn: () => updatePolicy(v, value.trim(), why.trim()), onSettled: refresh, onSuccess: () => onDone(`${v.codeCd}을 ${value.trim()}(으)로 바꿨습니다.`) });
  const range = isApiError(m.error) && m.error.body ? ` (허용 ${String(m.error.body.min ?? "")} ~ ${String(m.error.body.max ?? "")})` : "";
  return (
    <Dialog title={`정책값 ${v.codeCd}`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={!problem && value.trim() !== (v.attr1Val ?? "") && why.trim() !== ""} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>{v.codeNm}{v.codeDesc ? ` — ${v.codeDesc}` : ""}</p>
        <dl className={table.dl}>
          <dt>지금 값</dt><dd>{v.attr1Val ?? "(미정)"} {label(POLICY_UNIT, v.attr2Val)}</dd>
          <dt>형식</dt><dd>{label(ATTR_VALUE_TYPE, v.attr3Val)}</dd>
          <dt>허용 범위</dt><dd>{v.attr4Val || v.attr5Val ? `${v.attr4Val ?? ""} ~ ${v.attr5Val ?? ""}` : "-"}</dd>
        </dl>
        <Text label={`새 값 (${label(POLICY_UNIT, v.attr2Val) || "단위 없음"})`} value={value} set={setValue} max={200} required />
        {problem && value.trim() !== "" && <p className={form.small} role="status">{problem}</p>}
        <p className={form.notice}>{v.codeCd === "AUTO_PURCHASE_CONFIRM_DAYS" && v.applyScopeCd === "NEW_TRANSACTION" ? "새로 배송 완료되는 상품부터 적용됩니다. 이미 배송 완료된 상품의 확정 예정일은 그대로입니다." : v.applyScopeCd ? label(POLICY_APPLY_SCOPE, v.applyScopeCd) : "언제부터 적용되는지 확인되지 않은 값입니다. 바꾸기 전에 개발 담당에게 확인하세요."}</p>
        <MemoField label="바꾸는 까닭 (필수)" value={why} onChange={setWhy} maxLength={500} />
        <p className={form.small}>바꾸기 전후 값, 담당자, 까닭, 시각이 데이터 변경 로그에 남습니다. 앱은 1분 안에 새 값을 씁니다.</p>
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}{range}</p>}
      </form>
    </Dialog>
  );
}
