import { useMemo, useState } from "react";
import { useSearchParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions } from "../../components/ui/DialogParts";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { createRole, fetchPermissions, permissionProblem, fetchRole, fetchRoles, roleUse, savePermissions, updateRole, useAccountRefresh, type Role } from "../../lib/adminAccounts";
import { useReason } from "./useReason";
import { PermissionGrid } from "./PermissionGrid";
import { RoleTabs } from "./RoleTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 15 역할·권한 (설계 계정 화면 ③, 구현 IM-445·IM-446, 화면 IM-723 A·IM-725 A). 고른 역할은 ?id=
const FORM = "role-dialog-form";
type Open = { k: "create" } | { k: "edit" } | { k: "use" } | { k: "perms" } | null;
const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));

export function RolePage() {
  const [sp, setSp] = useSearchParams();
  const id = Number(sp.get("id") ?? 0);
  const { data: me } = useMe();
  const write = can(me, "SYS_ADMIN_ROLE", "WRITE");
  const roles = useQuery({ queryKey: ["adminRoles"], queryFn: fetchRoles });
  const perms = useQuery({ queryKey: ["adminPermissions"], queryFn: fetchPermissions, staleTime: 300_000 });
  const one = useQuery({ queryKey: ["adminRole", id], queryFn: () => fetchRole(id), enabled: id > 0 });
  const [o, setO] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const [edit, setEdit] = useState<Set<number> | null>(null);
  const r = one.data?.role;
  const saved = useMemo(() => new Set(one.data?.permissionIds ?? []), [one.data]);
  const ids = edit ?? saved;
  const problem = edit ? permissionProblem(perms.data ?? [], edit) : "";
  const added = edit ? [...edit].filter((x) => !saved.has(x)) : [];
  const removed = edit ? [...saved].filter((x) => !edit.has(x)) : [];
  const pick = (x: number) => { setSp({ id: String(x) }); setEdit(null); setNotice(""); };
  const done = (t: string, newId?: number) => { setO(null); setNotice(t); setEdit(null); if (newId) setSp({ id: String(newId) }); };
  const btn = (text: string, k: Open, off = false) => <button type="button" className={styles.toolSmall} disabled={off} onClick={() => setO(k)}>{text}</button>;
  const toggle = (x: number) => setEdit((p) => { const n = new Set(p ?? saved); if (n.has(x)) n.delete(x); else n.add(x); return n; });

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>역할·권한</h1>
        {write && <div className={styles.buttons}>{btn("역할 만들기", { k: "create" })}</div>}
      </div>
      <RoleTabs />
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <SplitView
        list={
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th>역할</th><th className={table.nowrap}>보유자</th><th className={table.nowrap}>사용</th></tr></thead>
              <tbody>
                {roles.isPending && <LoadingRow cols={3} />}
                {roles.isError && <tr><td colSpan={3} className={table.empty}>{errorText(roles.error)}</td></tr>}
                {(roles.data ?? []).map((x) => (
                  <tr key={x.adminRoleId} className={`${table.clickable} ${x.adminRoleId === id ? split.selected : ""}`} aria-selected={x.adminRoleId === id} onClick={() => pick(x.adminRoleId)}>
                    <td>{x.roleNm}<br /><span className={styles.muted}>{x.roleCd}</span></td>
                    <td className={table.nowrap}>{x.holderCnt}명</td>
                    <td className={table.nowrap}>{x.useYn === "Y" ? "Y" : <span className={table.badge}>중지</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        }
        detail={
          !id ? <p className={styles.muted}>목록에서 역할을 고르세요.</p> : !r ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : (
            <>
              <div className={styles.head}>
                <h2 className={styles.title}>{r.roleNm} {r.useYn !== "Y" && <span className={table.badgeStrong}>사용 중지</span>}</h2>
                <p className={styles.sub}>{r.roleCd} · 보유자 {r.holderCnt}명</p>
              </div>
              <SectionCard title="역할 정보" tools={write ? (
                <>{btn("편집", { k: "edit" })}{btn(r.useYn === "Y" ? "사용 중지" : "다시 사용", { k: "use" }, r.useYn === "Y" && r.holderCnt > 0)}</>
              ) : null}>
                <dl className={table.dl}>
                  <dt>역할 코드</dt><dd>{r.roleCd} <span className={styles.muted}>(수정 불가, 다시 쓰지 않음)</span></dd>
                  <dt>이름</dt><dd>{r.roleNm}</dd>
                  <dt>설명</dt><dd>{s(r.roleDesc)}</dd>
                  <dt>사용 상태 변경</dt><dd>{s(r.useStatusChangedAt).replace("T", " ").slice(0, 16)}</dd>
                </dl>
                {r.useYn === "Y" && r.holderCnt > 0 && <p className={form.small}>보유자가 있는 역할은 사용 중지할 수 없습니다. 먼저 관리자 계정에서 역할을 회수하세요.</p>}
              </SectionCard>
              <SectionCard title="권한 표" tools={write && r.useYn === "Y" ? (edit ? (
                <>
                  <button type="button" className={styles.toolSmall} disabled={(!added.length && !removed.length) || !!problem} onClick={() => setO({ k: "perms" })}>저장…</button>
                  <button type="button" className={styles.toolSmall} onClick={() => setEdit(null)}>취소</button>
                </>
              ) : <button type="button" className={styles.toolSmall} onClick={() => setEdit(new Set(saved))}>권한 바꾸기</button>) : null}>
                <p className={form.small}>"개" = 개인정보를 다루는 권한, "망" = 인터넷망 차단 PC에서만 쓰는 권한. 조회 아닌 동작을 주려면 같은 메뉴의 조회도 있어야 합니다.</p>
                {edit && <p className={form.small}>더함 {added.length} · 뺌 {removed.length}</p>}
                {problem && <p className={form.alert} role="alert">{problem}</p>}
                {perms.data && <PermissionGrid perms={perms.data} ids={ids} onToggle={edit ? toggle : undefined} />}
              </SectionCard>
            </>
          )
        }
      />
      {o?.k === "create" && <CreateDialog onClose={() => setO(null)} onDone={done} />}
      {r && o?.k === "edit" && <EditDialog r={r} onClose={() => setO(null)} onDone={done} />}
      {r && o?.k === "use" && <UseDialog r={r} onClose={() => setO(null)} onDone={done} />}
      {r && edit && o?.k === "perms" && <PermsDialog r={r} ids={[...edit]} added={added.length} removed={removed.length} onClose={() => setO(null)} onDone={done} />}
    </>
  );
}

type Done = (t: string, id?: number) => void;

function CreateDialog({ onClose, onDone }: { onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const [cd, setCd] = useState("");
  const [nm, setNm] = useState("");
  const [desc, setDesc] = useState("");
  const reason = useReason("PERMISSION_STRUCTURE_CHANGED");
  const codeOk = /^[A-Z][A-Z0-9_]{1,29}$/.test(cd);
  const m = useMutation({ mutationFn: () => createRole({ roleCd: cd, roleNm: nm.trim(), roleDesc: desc.trim() || null, ...reason.value }), onSettled: refresh,
    onSuccess: (x) => onDone(`${x.roleNm} 역할을 만들었습니다. 권한 표에서 권한을 고르세요.`, x.adminRoleId) });
  return (
    <Dialog title="역할 만들기" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={codeOk && nm.trim() !== "" && reason.ok} okText="만들기" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <label className={form.field}><span>역할 코드 (영문 대문자·숫자·_, 다시 쓸 수 없음)</span>
          <input className={form.control} value={cd} onChange={(e) => setCd(e.target.value.toUpperCase())} /></label>
        {cd && !codeOk && <p className={form.small}>영문 대문자로 시작하는 2~30자(대문자·숫자·_)로 쓰세요.</p>}
        <label className={form.field}><span>이름</span><input className={form.control} value={nm} onChange={(e) => setNm(e.target.value)} /></label>
        <label className={form.field}><span>설명</span><input className={form.control} value={desc} onChange={(e) => setDesc(e.target.value)} /></label>
        {reason.fields}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

function EditDialog({ r, onClose, onDone }: { r: Role; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const [nm, setNm] = useState(r.roleNm);
  const [desc, setDesc] = useState(r.roleDesc ?? "");
  const m = useMutation({ mutationFn: () => updateRole(r.adminRoleId, nm.trim(), desc.trim() || null), onSettled: refresh, onSuccess: () => onDone("역할 정보를 바꿨습니다.") });
  return (
    <Dialog title={`${r.roleCd} 편집`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={nm.trim() !== "" && (nm !== r.roleNm || desc !== (r.roleDesc ?? ""))} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <label className={form.field}><span>이름</span><input className={form.control} value={nm} onChange={(e) => setNm(e.target.value)} /></label>
        <label className={form.field}><span>설명</span><input className={form.control} value={desc} onChange={(e) => setDesc(e.target.value)} /></label>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

function UseDialog({ r, onClose, onDone }: { r: Role; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const stop = r.useYn === "Y";
  const reason = useReason("PERMISSION_STRUCTURE_CHANGED");
  const m = useMutation({ mutationFn: () => roleUse(r.adminRoleId, stop, reason.value), onSettled: refresh, onSuccess: () => onDone(stop ? "역할 사용을 중지했습니다." : "역할을 다시 씁니다.") });
  return (
    <Dialog title={`${r.roleNm} ${stop ? "사용 중지" : "다시 사용"}`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={reason.ok} okText={stop ? "사용 중지" : "다시 사용"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>{stop ? "사용 중지한 역할은 새로 부여할 수 없고 권한 표를 바꿀 수 없습니다." : "다시 쓰면 권한 변경 이력에 역할 사용 재개가 남습니다."}</p>
        {reason.fields}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

function PermsDialog({ r, ids, added, removed, onClose, onDone }: { r: Role; ids: number[]; added: number; removed: number; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const reason = useReason("PERMISSION_STRUCTURE_CHANGED");
  const m = useMutation({ mutationFn: () => savePermissions(r.adminRoleId, ids, reason.value), onSettled: refresh,
    onSuccess: (x) => onDone(`권한 표를 저장했습니다 (더함 ${x.added.length}, 뺌 ${x.removed.length}).`) });
  return (
    <Dialog title={`${r.roleNm} 권한 표 저장`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={reason.ok} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p>권한 {added}개를 더하고 {removed}개를 뺍니다. 이 역할을 가진 관리자 {r.holderCnt}명에게 바로 적용됩니다.</p>
        {reason.fields}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
