import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { DISPLAY_GENDER, MENU_INCLUSION, MENU_RULE, MENU_SORT, MENU_STOP } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { fetchMenuOptions, formOfMenuItem, formOfRule, inputOfMenuItem, inputOfRule, newRule, previewRules, useMenuAction, type MenuDetail, type MenuItemForm, type MenuOptions, type MenuRow, type RuleForm } from "../../lib/displayMenus";
import { StyleSearch } from "./StyleSearch";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Display.module.css";

type Props = { menus: MenuRow[]; onClose: () => void; onDone: (text: string, menuId?: number) => void };
const useOptions = () => useQuery({ queryKey: ["displayMenuOptions"], queryFn: fetchMenuOptions });

/** 창을 연 때의 판으로 저장한다. 그사이 남이 고쳤으면 확인을 받은 뒤에만 덮어쓴다 */
function useSeen(menu: MenuDetail) {
  const [seen, setSeen] = useState(menu.rowVersion);
  const stale = seen !== menu.rowVersion;
  const notice = stale && (
    <div className={form.alert} role="alert">
      <p>창을 연 사이 다른 관리자가 이 메뉴를 고쳤습니다. 내가 쓴 값은 그대로 있습니다. 저장하면 앞사람이 고친 내용이 사라질 수 있으니 창을 닫고 바뀐 내용을 먼저 확인하세요.</p>
      <button type="button" className={styles.toolSmall} onClick={() => setSeen(menu.rowVersion)}>확인했고, 내가 쓴 값으로 저장하겠습니다</button>
    </div>
  );
  return { seen, stale, notice };
}
const NEW = { rowVersion: 0 } as MenuDetail;

export function MenuDialog({ menu, parent, menus, onClose, onDone }: Props & { menu?: MenuDetail; parent?: MenuDetail }) {
  const { data: options } = useOptions();
  const v = useSeen(menu ?? NEW);
  const [under, setUnder] = useState(parent && parent.level < 3 && parent.used ? parent.path : "");
  const [code, setCode] = useState("");
  const [f, setF] = useState({ name: menu?.name ?? "", nameEn: menu?.nameEn ?? "", sort: String(menu?.sort ?? 0), defaultSort: menu?.defaultSort ?? "NEW", admin: menu?.responsibleAdminUserId ? String(menu.responsibleAdminUserId) : "" });
  const put = (x: Partial<typeof f>) => setF((o) => ({ ...o, ...x }));
  const m = useMenuAction((d) => onDone(menu ? "고쳤습니다. 고객 화면에 바로 보입니다." : "메뉴를 만들었습니다. 넣는 조건을 정해야 상품이 보입니다.", d.menuId));
  const admins = (options?.admins ?? []).map((a): [string, string] => [String(a.id), a.name]);
  if (f.admin && !admins.some(([c]) => c === f.admin)) admins.unshift([f.admin, menu?.responsibleAdminName ?? `관리자 ${f.admin}`]);
  const ok = f.name.trim() !== "" && f.nameEn.trim() !== "" && /^\d{1,5}$/.test(f.sort) && !v.stale && (!!menu || /^[a-z0-9-]{2,20}$/.test(code));
  const body = { name: f.name.trim(), nameEn: f.nameEn.trim(), sort: Number(f.sort), defaultSort: f.defaultSort, responsibleAdminUserId: f.admin ? Number(f.admin) : null };
  return (
    <FormDialog id="menu-form" title={menu ? "메뉴 고치기" : "메뉴 더하기"} okText={menu ? "저장" : "만들기"} ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate(menu ? { method: "PUT", tail: `/${menu.menuId}`, body: { ...body, rowVersion: v.seen } } : { method: "POST", body: { ...body, parentPath: under || null, code } })}>
      {v.notice}
      {!menu && <SelectField label="어느 메뉴 아래에" value={under} onChange={setUnder} list={menus.filter((x) => x.used && x.level < 3).map((x): [string, string] => [x.path, `${x.name} · ${x.path}`])} empty="맨 위 메뉴" />}
      {!menu && <label className={form.field}><span>주소 (영문 소문자, 숫자, 하이픈 2~20자. 만든 뒤 바꿀 수 없음)</span><input className={form.control} value={code} maxLength={20} autoComplete="off" onChange={(e) => setCode(e.target.value)} /></label>}
      <label className={form.field}><span>이름 (관리자용, 필수)</span><input className={form.control} value={f.name} maxLength={34} autoComplete="off" onChange={(e) => put({ name: e.target.value })} /></label>
      <label className={form.field}><span>영문 이름 (고객에게 보임, 필수)</span><input className={form.control} value={f.nameEn} maxLength={50} autoComplete="off" onChange={(e) => put({ nameEn: e.target.value })} /></label>
      <label className={form.field}><span>차례 (작은 수가 앞)</span><input className={form.control} inputMode="numeric" value={f.sort} maxLength={5} onChange={(e) => put({ sort: e.target.value })} /></label>
      <SelectField label="기본 정렬" value={f.defaultSort} onChange={(defaultSort) => put({ defaultSort })} list={MENU_SORT} />
      <SelectField label="담당" value={f.admin} onChange={(admin) => put({ admin })} list={admins} empty="없음" />
    </FormDialog>
  );
}

export function RulesDialog({ menu, onClose, onDone }: Props & { menu: MenuDetail }) {
  const { data: options, error } = useOptions();
  const v = useSeen(menu);
  const [rules, setRules] = useState(() => menu.rules.map(formOfRule));
  const [sure, setSure] = useState(false);
  const now = JSON.stringify(rules.map(inputOfRule));
  // 미리 본 조건과 저장할 조건이 같아야 저장된다
  const look = useMutation({ mutationFn: async () => ({ sent: now, ...(await previewRules(menu.menuId, rules)) }) });
  const m = useMenuAction((d) => onDone(`조건을 바꿨습니다. 지금 보이는 상품은 ${num(d.productCnt)}개입니다.`));
  const seen = look.data?.sent === now ? look.data : null;
  const wrong = rules.flatMap((r, n) => [...(r.target ? [] : [`조건 ${n + 1}의 대상`]), ...(r.inclusion === "EXCLUDE" && !r.reason.trim() ? [`조건 ${n + 1}의 빼는 까닭`] : []), ...(r.startAt && r.endAt && r.startAt >= r.endAt ? [`조건 ${n + 1}의 기간`] : []), ...(rules.findIndex((x) => x.type === r.type && x.target === r.target) < n ? [`조건 ${n + 1}이 앞의 조건과 같음`] : [])]);
  const put = (key: string, x: Partial<RuleForm>) => { setSure(false); setRules((o) => o.map((r) => (r.key === key ? { ...r, ...x } : r))); };
  return (
    <FormDialog id="menu-rules" title={`${menu.name}의 조건`} okText="저장" wide ok={!!seen && !v.stale && wrong.length === 0 && (seen.productCnt > 0 || sure)} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate({ method: "PUT", tail: `/${menu.menuId}/rules`, body: { rowVersion: v.seen, rules: rules.map(inputOfRule) } })}>
      {v.notice}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <p className={form.small}>같은 종류끼리는 하나만 맞아도 되고, 다른 종류는 모두 맞아야 합니다.</p>
      {rules.length === 0 && <p className={styles.muted}>조건이 없습니다.</p>}
      <ol className={own.blocks}>{rules.map((r, n) => (
        <li key={r.key} className={`${own.tab} ${own.part}`} aria-label={`조건 ${n + 1}`}>
          <div className={own.line}><h3>조건 {n + 1}</h3><button type="button" className={styles.toolSmall} aria-label={`조건 ${n + 1} 지우기`} onClick={() => { setSure(false); setRules((o) => o.filter((x) => x.key !== r.key)); }}>지우기</button></div>
          <div className={sec.row}>
            <SelectField label="넣기·빼기" value={r.inclusion} onChange={(inclusion) => put(r.key, { inclusion })} list={MENU_INCLUSION} />
            <SelectField label="무엇으로" value={r.type} onChange={(type) => put(r.key, { type, target: "" })} list={MENU_RULE} />
            <SelectField label="대상 (필수)" value={r.target} onChange={(target) => put(r.key, { target })} list={targets(options, r, menu)} empty="고르세요" />
            <label className={form.field}><span>시작 (비우면 바로)</span><input type="datetime-local" className={form.control} value={r.startAt} onChange={(e) => put(r.key, { startAt: e.target.value })} /></label>
            <label className={form.field}><span>종료 (비우면 계속)</span><input type="datetime-local" className={form.control} value={r.endAt} onChange={(e) => put(r.key, { endAt: e.target.value })} /></label>
            <label className={form.check}><input type="checkbox" checked={r.on} onChange={(e) => put(r.key, { on: e.target.checked })} />켜기</label>
          </div>
          <label className={form.field}><span>까닭{r.inclusion === "EXCLUDE" && " (필수)"}</span><input className={form.control} value={r.reason} maxLength={167} autoComplete="off" onChange={(e) => put(r.key, { reason: e.target.value })} /></label>
        </li>
      ))}</ol>
      <div className={own.moves}>
        <button type="button" className={styles.toolSmall} disabled={rules.length >= 50} onClick={() => setRules((o) => [...o, newRule()])}>조건 더하기</button>
        <button type="button" className={styles.toolSmall} disabled={wrong.length > 0 || look.isPending} onClick={() => look.mutate()}>{look.isPending ? "세는 중…" : "상품 수 미리 보기"}</button>
      </div>
      {wrong.length > 0 && <p className={form.small}>고칠 것: {wrong.join(", ")}</p>}
      {look.error && <p className={form.alert} role="alert">{errorText(look.error)}</p>}
      <p role="status" className={form.small}>{seen ? `지금 ${num(menu.productCnt)}개 → 저장하면 ${num(seen.productCnt)}개${seen.styleNos.length ? ` (${seen.styleNos.slice(0, 5).join(", ")}${seen.productCnt > 5 ? " 등" : ""})` : ""}` : "상품 수를 미리 보아야 저장할 수 있습니다."}</p>
      {seen?.productCnt === 0 && <div className={form.alert}><label className={form.check}><input type="checkbox" checked={sure} onChange={(e) => setSure(e.target.checked)} />고객에게 빈 메뉴가 보이는 것을 확인했습니다.</label></div>}
    </FormDialog>
  );
}
function targets(o: MenuOptions | undefined, r: RuleForm, menu: MenuDetail): [string, string][] {
  if (r.type === "GENDER") return DISPLAY_GENDER.map(([c, n]) => [c, n]);
  const list = (r.type === "CATEGORY" ? o?.categories.map((c): [string, string] => [String(c.id), `${c.name} · ${c.path}`]) : (r.type === "BRAND" ? o?.brands : o?.seasons)?.map((x): [string, string] => [String(x.id), x.name])) ?? [];
  // 사용을 멈춘 분류나 브랜드는 고를 값에 없다. 이미 고른 것은 이름을 잃지 않게 둔다
  return !r.target || list.some(([c]) => c === r.target) ? list : [[r.target, menu.rules.find((x) => x.type === r.type && String(x.targetId) === r.target)?.targetName ?? `번호 ${r.target}`], ...list];
}

export function ItemsDialog({ menu, onClose, onDone }: Props & { menu: MenuDetail }) {
  const v = useSeen(menu);
  const [items, setItems] = useState(() => menu.items.map(formOfMenuItem));
  const m = useMenuAction((d) => onDone(`상품을 바꿨습니다. 지금 보이는 상품은 ${num(d.productCnt)}개입니다.`));
  const put = (id: number, x: Partial<MenuItemForm>) => setItems((o) => o.map((i) => (i.styleId === id ? { ...i, ...x } : i)));
  const wrong = items.flatMap((i) => [...(i.inclusion === "INCLUDE" && i.pin.trim() && !(/^\d{1,2}$/.test(i.pin.trim()) && Number(i.pin) >= 1 && Number(i.pin) <= 20) ? [`${i.styleNo}의 고정 자리(1~20)`] : []), ...(i.inclusion === "EXCLUDE" && !i.reason.trim() ? [`${i.styleNo}의 빼는 까닭`] : []), ...(i.pin && i.pinStartAt && i.pinEndAt && i.pinStartAt >= i.pinEndAt ? [`${i.styleNo}의 고정 기간`] : [])]);
  return (
    <FormDialog id="menu-items" title={`${menu.name}에 직접 고른 상품`} okText="저장" wide ok={!v.stale && wrong.length === 0} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate({ method: "PUT", tail: `/${menu.menuId}/items`, body: { rowVersion: v.seen, items: items.map(inputOfMenuItem) } })}>
      {v.notice}
      <StyleSearch kind="display-menus" label="상품 찾기" anyColor onlyStyle taken={(h) => items.some((i) => i.styleId === h.styleId)} onPick={(h) => setItems((o) => [...o, { styleId: h.styleId, styleNo: h.styleNo, styleName: h.styleName, inclusion: "INCLUDE", pin: "", pinStartAt: "", pinEndAt: "", endAt: "", reason: "" }])} />
      {items.length === 0 && <p className={styles.muted}>직접 고른 상품이 없습니다.</p>}
      <ul className={own.blocks}>{items.map((i) => (
        <li key={i.styleId} className={`${own.tab} ${own.part}`} aria-label={i.styleNo}>
          <div className={own.line}><h3>{i.styleName} <span className={styles.muted}>{i.styleNo}</span></h3><button type="button" className={styles.toolSmall} aria-label={`${i.styleNo} 지우기`} onClick={() => setItems((o) => o.filter((x) => x.styleId !== i.styleId))}>지우기</button></div>
          <div className={sec.row}>
            <SelectField label="넣기·빼기" value={i.inclusion} onChange={(inclusion) => put(i.styleId, { inclusion })} list={MENU_INCLUSION} />
            {i.inclusion === "INCLUDE" && <label className={form.field}><span>맨 앞 고정 자리 (1~20, 비우면 안 함)</span><input className={form.control} inputMode="numeric" value={i.pin} maxLength={2} onChange={(e) => put(i.styleId, { pin: e.target.value })} /></label>}
            {i.inclusion === "INCLUDE" && i.pin.trim() && <label className={form.field}><span>고정 시작</span><input type="datetime-local" className={form.control} value={i.pinStartAt} onChange={(e) => put(i.styleId, { pinStartAt: e.target.value })} /></label>}
            {i.inclusion === "INCLUDE" && i.pin.trim() && <label className={form.field}><span>고정 끝</span><input type="datetime-local" className={form.control} value={i.pinEndAt} onChange={(e) => put(i.styleId, { pinEndAt: e.target.value })} /></label>}
            <label className={form.field}><span>이 처리의 끝 (비우면 계속)</span><input type="datetime-local" className={form.control} value={i.endAt} onChange={(e) => put(i.styleId, { endAt: e.target.value })} /></label>
          </div>
          <label className={form.field}><span>까닭{i.inclusion === "EXCLUDE" && " (필수)"}</span><input className={form.control} value={i.reason} maxLength={167} autoComplete="off" onChange={(e) => put(i.styleId, { reason: e.target.value })} /></label>
        </li>
      ))}</ul>
      {wrong.length > 0 && <p className={form.small}>고칠 것: {wrong.join(", ")}</p>}
    </FormDialog>
  );
}

export function StopDialog({ menu, menus, onClose, onDone }: Props & { menu: MenuDetail }) {
  const v = useSeen(menu);
  const [reason, setReason] = useState("");
  const [detail, setDetail] = useState("");
  const [next, setNext] = useState("");
  const m = useMenuAction(() => onDone("중지했습니다. 고객 메뉴에서 사라졌습니다."));
  return (
    <FormDialog id="menu-stop" title="메뉴 중지" okText="중지" ok={reason !== "" && (reason !== "OTHER" || detail.trim() !== "") && !v.stale} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate({ method: "POST", tail: `/${menu.menuId}/stop`, body: { rowVersion: v.seen, reason, detail: detail.trim() || null, successorId: next ? Number(next) : null } })}>
      {v.notice}
      <p className={form.alert}>고객 메뉴에서 바로 사라집니다. 아래에 쓰는 메뉴가 있으면 그것부터 중지해야 합니다.</p>
      <SelectField label="까닭 (필수)" value={reason} onChange={setReason} list={MENU_STOP} empty="고르세요" />
      <MemoField label={reason === "OTHER" ? "자세한 까닭 (필수)" : "자세한 까닭"} value={detail} onChange={setDetail} maxLength={167} />
      <SelectField label="대신 열 메뉴" value={next} onChange={setNext} list={menus.filter((x) => x.used && x.menuId !== menu.menuId).map((x): [string, string] => [String(x.menuId), `${x.name} · ${x.path}`])} empty="정하지 않음" />
      <p className={form.small}>옛 주소로 들어온 고객은 고른 메뉴로 갑니다.</p>
    </FormDialog>
  );
}

export function ResumeDialog({ menu, onClose, onDone }: Props & { menu: MenuDetail }) {
  const v = useSeen(menu);
  const m = useMenuAction(() => onDone("다시 씁니다. 고객 메뉴에 보입니다."));
  return (
    <FormDialog id="menu-resume" title="메뉴 다시 쓰기" okText="다시 쓰기" ok={!v.stale} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate({ method: "POST", tail: `/${menu.menuId}/resume`, body: { rowVersion: v.seen } })}>
      {v.notice}
      <p>{menu.name} 메뉴가 고객에게 바로 보입니다. 지금 조건에 맞는 상품은 {num(menu.productCnt)}개입니다.</p>
    </FormDialog>
  );
}
