import { useState } from "react";
import { useLocation, useSearchParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { isApiError } from "../../lib/api";
import {
  createPg, deletePg, fetchPgSetting, fetchPgSettings, PG_STATE, PG_TABS, pgCodes, toLocal, toServer, updatePg, usePgOptions, usePgRefresh,
  type PgOptions, type PgRow, type PgSaved, type PgType,
} from "../../lib/pgSettings";
import { label, type CodeList } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";

// 관리자 25 PG 설정 (메뉴 PAY_PG_SETTING, AD-54 A, 백엔드 IM-878~IM-880): 따로 메뉴(IM-886 A), 유형마다 탭과 목록 열(IM-887 A),
// 코드 대응을 저장하면 채운 결제·완료한 예외 수를 쪽 위 안내로(IM-888 A), 마지막 라우팅은 서버가 막으면 같은 창에서 "그래도 저장"(IM-889 A).

const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));
const when = (v: unknown) => (typeof v === "string" ? v.replace("T", " ").slice(0, 16) : "-");
const STARTED_KEYS = ["useYn", "prioritySn", "applyEndAt", "merchantDisplayNm", "settingMemoCn"];   // 적용이 시작된 행에서 고칠 수 있는 칸 (IM-878 A)
const MAPPING_EDIT = ["standardCodeVal", "outboundUseYn", "useYn", "settingMemoCn"];
const started = (r: PgRow) => r.pgSettingTypeCd !== "CODE_MAPPING" && r.state !== "SCHEDULED";

type Open = { k: "create" } | { k: "edit" } | { k: "delete" } | null;

export function PgSettingPage() {
  const loc = useLocation();
  const tab = PG_TABS.find((t) => t.path === loc.pathname) ?? PG_TABS[0];
  const type = tab.type;
  const [sp, setSp] = useSearchParams();
  const pgCd = sp.get("pg") ?? "";
  const method = sp.get("method") ?? "";
  const state = sp.get("state") ?? "";
  const id = Number(sp.get("id") ?? 0);
  const { data: me } = useMe();
  const write = can(me, "PAY_PG_SETTING", "WRITE");
  const o = usePgOptions().data;
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["pgSettings", type, pgCd, method, state], queryFn: () => fetchPgSettings(type, pgCd, method, state) });
  const one = useQuery({ queryKey: ["pgSetting", id], queryFn: () => fetchPgSetting(id), enabled: id > 0 });
  const r = one.data && one.data.pgSettingTypeCd === type ? one.data : undefined;
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; });
  const pgs: CodeList = (o?.pgs ?? []).map((p) => [p.code, p.name] as const);
  const done = (t: string, saved?: PgSaved) => {
    setOpen(null);
    const filled = saved && (saved.filledPaymentCnt > 0 || saved.resolvedExceptionCnt > 0)
      ? ` 결제 ${saved.filledPaymentCnt}건의 카드사 코드를 채우고 예외 ${saved.resolvedExceptionCnt}건을 완료했습니다.` : "";
    setNotice(t + filled);
    if (saved) set("id", String(saved.setting.pgSettingId));
  };
  const name = (col: string, v: unknown) => (v === null || v === undefined ? "-" : label(pgCodes(o, col), v) || String(v));
  const pgName = (v: unknown) => (v ? `${label(pgs, v) || String(v)}` : "-");
  const stateBadge = (st: string) => <span className={st === "ACTIVE" ? table.badge : table.badgeStrong}>{label(PG_STATE, st)}</span>;
  const btn = (text: string, k: Open) => <button type="button" className={styles.toolSmall} onClick={() => setOpen(k)}>{text}</button>;
  const head: Record<PgType, string[]> = {
    ROUTING: ["범위 · 수단", "PG · MID", "순위", "기간", "상태"],
    CARD_CONTRACT: ["카드사", "정산 방식 · 가맹점 번호", "기간", "상태"],
    CODE_MAPPING: ["PG · 코드 그룹", "PG 값 → 표준 코드", "보낼 때", "사용"],
  };
  const cells = (x: PgRow) =>
    type === "ROUTING" ? (
      <>
        <td>{name("ROUTING_SCOPE_CD", x.routingScopeCd)}<br /><span className={styles.muted}>{x.paymentMethodCd ? name("PAYMENT_METHOD_CD", x.paymentMethodCd) : "통합 결제창"}{x.easyPayProviderCd ? ` · ${name("EASY_PAY_PROVIDER_CD", x.easyPayProviderCd)}` : ""}</span></td>
        <td>{pgName(x.pgCd)}<br /><span className={styles.muted}>{s(x.pgMidVal)}</span></td>
        <td className={table.num}>{s(x.prioritySn)}</td>
        <td className={table.nowrap}>{when(x.applyStartAt)}<br />~ {x.applyEndAt ? when(x.applyEndAt) : "(끝 없음)"}</td>
        <td className={table.nowrap}>{stateBadge(x.state)}{x.useYn !== "Y" && <span className={table.badge}>사용 안 함</span>}</td>
      </>
    ) : type === "CARD_CONTRACT" ? (
      <>
        <td className={table.nowrap}>{name("CARD_COMPANY_CD", x.cardCompanyCd)}</td>
        <td>{name("SETTLEMENT_METHOD_CD", x.settlementMethodCd)}<br /><span className={styles.muted}>{s(x.cardMerchantNo)}</span></td>
        <td className={table.nowrap}>{when(x.applyStartAt)}<br />~ {x.applyEndAt ? when(x.applyEndAt) : "(끝 없음)"}</td>
        <td className={table.nowrap}>{stateBadge(x.state)}{x.useYn !== "Y" && <span className={table.badge}>사용 안 함</span>}</td>
      </>
    ) : (
      <>
        <td>{pgName(x.pgCd)}<br /><span className={styles.muted}>{name("PG_CODE_GROUP_CD", x.pgCodeGroupCd)}</span></td>
        <td className={table.nowrap}>{s(x.pgCodeRawVal)} → {label(o?.standardCodes[String(x.pgCodeGroupCd)] ?? [], x.standardCodeVal) || s(x.standardCodeVal)}</td>
        <td className={table.nowrap}>{x.outboundUseYn === "Y" ? "씀" : "-"}</td>
        <td className={table.nowrap}>{x.useYn === "Y" ? "Y" : <span className={table.badge}>사용 안 함</span>}</td>
      </>
    );

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>PG 설정</h1>
        {write && <div className={styles.buttons}>{btn(`새 ${tab.text}`, { k: "create" })}</div>}
      </div>
      <LinkTabs label="PG 설정 유형" tabs={PG_TABS.map((t) => ({ to: t.path, text: t.text }))} />
      <p className={form.small}>
        {type === "ROUTING" ? "결제를 시작할 때 범위·수단마다 우선순위가 가장 높은 사용 중인 행의 PG·MID로 보냅니다. 시작한 행은 사용·우선순위·종료·표시 이름·메모만 고치고, PG나 MID를 바꾸려면 끝내고 새 행을 만듭니다."
          : type === "CARD_CONTRACT" ? "카드사와 직접 맺은 가맹점 계약입니다. 1차 결제는 이 행을 읽지 않고 정산 대사에 씁니다."
            : "PG가 준 코드(카드사·실패 사유 등)를 우리 표준 코드로 바꾸는 행입니다. 카드사 대응을 더하면 같은 원래 값으로 남은 결제를 채우고 그 예외를 함께 완료합니다."}
      </p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <SplitView
        list={
          <>
            <div className={styles.filters}>
              <div className={styles.filterRow}>
                {type !== "CARD_CONTRACT" && <SelectField label="PG" value={pgCd} onChange={(v) => set("pg", v)} list={pgs} empty="전체" />}
                {type === "ROUTING" && <SelectField label="결제 수단" value={method} onChange={(v) => set("method", v)} list={pgCodes(o, "PAYMENT_METHOD_CD")} empty="전체" />}
                {type !== "CODE_MAPPING" && <SelectField label="상태" value={state} onChange={(v) => set("state", v)} list={PG_STATE} empty="전체" />}
              </div>
            </div>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr>{head[type].map((h) => <th key={h}>{h}</th>)}</tr></thead>
                <tbody>
                  {list.isPending && <LoadingRow cols={head[type].length} />}
                  {list.isError && <tr><td colSpan={head[type].length} className={table.empty}>{errorText(list.error)}</td></tr>}
                  {list.data?.length === 0 && <tr><td colSpan={head[type].length} className={table.empty}>조건에 맞는 행이 없습니다.</td></tr>}
                  {(list.data ?? []).map((x) => (
                    <tr key={x.pgSettingId} className={`${table.clickable} ${x.pgSettingId === id ? split.selected : ""}`} aria-selected={x.pgSettingId === id}
                      onClick={() => set("id", String(x.pgSettingId))}>
                      {cells(x)}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        }
        detail={
          !id || (one.data && !r) ? <p className={styles.muted}>목록에서 행을 고르세요.</p> : !r ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : (
            <>
              <div className={styles.head}>
                <h2 className={styles.title}>{tab.text} #{r.pgSettingId} {type !== "CODE_MAPPING" && stateBadge(r.state)} {r.useYn !== "Y" && <span className={table.badge}>사용 안 함</span>}</h2>
                <p className={styles.sub}>등록 {when(r.createdAt)} · 최종 수정 {when(r.updatedAt ?? r.createdAt)}</p>
              </div>
              <SectionCard title="설정" tools={write ? <>{btn("편집", { k: "edit" })}{btn("삭제", { k: "delete" })}</> : null}>
                <dl className={table.dl}>
                  {type === "ROUTING" && <>
                    <dt>적용 범위</dt><dd>{name("ROUTING_SCOPE_CD", r.routingScopeCd)}</dd>
                    <dt>결제 수단</dt><dd>{r.paymentMethodCd ? name("PAYMENT_METHOD_CD", r.paymentMethodCd) : "(통합 결제창)"}{r.easyPayProviderCd ? ` · ${name("EASY_PAY_PROVIDER_CD", r.easyPayProviderCd)}` : ""}</dd>
                    <dt>PG · MID</dt><dd>{pgName(r.pgCd)} · {s(r.pgMidVal)} <span className={styles.muted}>({name("MID_PURPOSE_CD", r.midPurposeCd)})</span></dd>
                    <dt>우선순위</dt><dd>{s(r.prioritySn)} <span className={styles.muted}>(작을수록 먼저)</span></dd>
                    <dt>명세서 표시 이름</dt><dd>{s(r.merchantDisplayNm)}</dd>
                  </>}
                  {type === "CARD_CONTRACT" && <>
                    <dt>카드사</dt><dd>{name("CARD_COMPANY_CD", r.cardCompanyCd)}</dd>
                    <dt>정산 방식</dt><dd>{name("SETTLEMENT_METHOD_CD", r.settlementMethodCd)}</dd>
                    <dt>카드사 가맹점 번호</dt><dd>{s(r.cardMerchantNo)}</dd>
                  </>}
                  {type === "CODE_MAPPING" && <>
                    <dt>PG · 코드 그룹</dt><dd>{pgName(r.pgCd)} · {name("PG_CODE_GROUP_CD", r.pgCodeGroupCd)}</dd>
                    <dt>PG 쪽 값 → 표준 코드</dt><dd>{s(r.pgCodeRawVal)} → {label(o?.standardCodes[String(r.pgCodeGroupCd)] ?? [], r.standardCodeVal) || s(r.standardCodeVal)}</dd>
                    <dt>보낼 때 쓰는 값</dt><dd>{r.outboundUseYn === "Y" ? "예 (우리 코드를 PG 값으로 바꿔 보낼 때도 씀)" : "아니오"}</dd>
                  </>}
                  {type !== "CODE_MAPPING" && <><dt>적용 기간</dt><dd>{when(r.applyStartAt)} ~ {r.applyEndAt ? when(r.applyEndAt) : "(끝 없음)"}</dd></>}
                  <dt>사용</dt><dd>{r.useYn === "Y" ? "사용" : "사용 안 함"}</dd>
                  <dt>메모</dt><dd>{s(r.settingMemoCn)}</dd>
                </dl>
                {started(r) && <p className={form.small}>적용이 시작된 행입니다. 사용·우선순위·종료·표시 이름·메모만 고칠 수 있습니다 (IM-878 A).</p>}
              </SectionCard>
            </>
          )
        }
      />
      {open?.k === "create" && <PgDialog o={o} type={type} pgs={pgs} onClose={() => setOpen(null)} onDone={done} />}
      {r && open?.k === "edit" && <PgDialog o={o} type={type} pgs={pgs} r={r} onClose={() => setOpen(null)} onDone={done} />}
      {r && open?.k === "delete" && <DeleteDialog r={r} what={`${tab.text} #${r.pgSettingId}`} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); set("id", ""); }} />}
    </>
  );
}

const FORM = "pg-setting-form";
const KEYS: Record<PgType, string[]> = {
  ROUTING: ["routingScopeCd", "paymentMethodCd", "easyPayProviderCd", "pgCd", "pgMidVal", "prioritySn", "applyStartAt", "applyEndAt", "merchantDisplayNm", "useYn", "settingMemoCn"],
  CARD_CONTRACT: ["cardCompanyCd", "settlementMethodCd", "cardMerchantNo", "applyStartAt", "applyEndAt", "useYn", "settingMemoCn"],
  CODE_MAPPING: ["pgCd", "pgCodeGroupCd", "pgCodeRawVal", "standardCodeVal", "outboundUseYn", "useYn", "settingMemoCn"],
};
const TIME_KEYS = ["applyStartAt", "applyEndAt"];

/** 마지막 라우팅 경고 (서버 409 PG_ROUTING_LAST, IM-889 A) */
function LastRoute({ error, confirm, setConfirm }: { error: unknown; confirm: boolean; setConfirm: (v: boolean) => void }) {
  if (!isApiError(error) || error.code !== "PG_ROUTING_LAST") return null;
  return (
    <div className={form.alert} role="alert">
      <p>{error.detail}</p>
      <label className={form.check}><input type="checkbox" checked={confirm} onChange={(e) => setConfirm(e.target.checked)} />알고 그래도 저장합니다</label>
    </div>
  );
}

/** 등록(r 없음)·편집: 편집은 바뀐 칸만 보냄, 시작한 행은 고칠 수 있는 칸만 열림 */
function PgDialog({ o, type, pgs, r, onClose, onDone }: {
  o?: PgOptions; type: PgType; pgs: CodeList; r?: PgRow; onClose: () => void; onDone: (t: string, saved?: PgSaved) => void;
}) {
  const refresh = usePgRefresh();
  const create = !r;
  const init = (k: string) => {
    const v = r?.[k];
    if (v === null || v === undefined) return k === "useYn" ? "Y" : k === "outboundUseYn" ? "N" : "";
    return TIME_KEYS.includes(k) ? toLocal(v) : String(v);
  };
  const [vals, setVals] = useState<Record<string, string>>(() => Object.fromEntries(KEYS[type].map((k) => [k, init(k)])));
  const [confirm, setConfirm] = useState(false);
  const put = (k: string) => (x: string) => setVals((p) => ({ ...p, [k]: x }));
  const editable = (k: string) => create || (type === "CODE_MAPPING" ? MAPPING_EDIT.includes(k) : !started(r!) || STARTED_KEYS.includes(k));
  const changed = KEYS[type].filter((k) => vals[k] !== init(k));
  const window_ = vals.routingScopeCd === "PG_WINDOW";
  const easy = vals.paymentMethodCd === "EASY_PAY";
  const direct = vals.settlementMethodCd === "CARD_DIRECT";
  const need = type === "ROUTING" ? ["routingScopeCd", "pgCd", "pgMidVal", "prioritySn", "applyStartAt", ...(window_ ? [] : ["paymentMethodCd"]), ...(easy ? ["easyPayProviderCd"] : [])]
    : type === "CARD_CONTRACT" ? ["cardCompanyCd", "settlementMethodCd", "applyStartAt", ...(direct ? ["cardMerchantNo"] : [])]
      : ["pgCd", "pgCodeGroupCd", "pgCodeRawVal", "standardCodeVal"];
  const ok = need.every((k) => vals[k].trim() !== "") && (create || changed.length > 0);
  const m = useMutation({
    mutationFn: () => {
      const body: Record<string, unknown> = {};
      for (const k of create ? KEYS[type] : changed) {
        const t = vals[k].trim();
        // 통합 결제창이면 수단·간편결제사를, 간편결제가 아니면 간편결제사를, PG 정산이면 가맹점 번호를 비워 보냄
        const blank = (k === "paymentMethodCd" && window_) || (k === "easyPayProviderCd" && (window_ || !easy)) || (k === "cardMerchantNo" && !direct);
        body[k] = blank || t === "" ? null : TIME_KEYS.includes(k) ? toServer(t) : k === "prioritySn" ? Number(t) : t;
      }
      return create ? createPg(type, { ...body, ...(confirm ? { confirmLastRoute: true } : {}) }) : updatePg(r, body, confirm);
    },
    onSuccess: (saved) => { refresh(); onDone(create ? "등록했습니다." : "저장했습니다.", saved); },
    onError: (e) => { if (isApiError(e) && e.code === "MASTER_CHANGED") refresh(); },
  });
  const sel = (k: string, l: string, list: CodeList, empty?: string) => <SelectField label={l} value={vals[k]} onChange={put(k)} list={list} empty={empty ?? "고르세요"} disabled={!editable(k)} />;
  const text = (k: string, l: string, extra: Record<string, string> = {}) => (
    <label className={form.field}><span>{l}</span><input className={form.control} value={vals[k]} onChange={(e) => put(k)(e.target.value)} disabled={!editable(k)} {...extra} /></label>
  );
  const yn = (k: string, l: string) => (
    <label className={form.check}><input type="checkbox" checked={vals[k] === "Y"} disabled={!editable(k)} onChange={(e) => put(k)(e.target.checked ? "Y" : "N")} />{l}</label>
  );
  const tabName = PG_TABS.find((t) => t.type === type)!.text;
  return (
    <Dialog title={create ? `새 ${tabName}` : `${tabName} #${r.pgSettingId} 편집`} open onClose={onClose} wide
      actions={<DialogActions busy={m.isPending} ok={ok} okText={create ? "등록" : "저장"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {type === "ROUTING" && <>
          <div className={styles.pair}>
            {sel("routingScopeCd", "적용 범위", pgCodes(o, "ROUTING_SCOPE_CD"))}
            {!window_ && sel("paymentMethodCd", "결제 수단", pgCodes(o, "PAYMENT_METHOD_CD"))}
          </div>
          {!window_ && easy && sel("easyPayProviderCd", "간편결제사", pgCodes(o, "EASY_PAY_PROVIDER_CD"))}
          <div className={styles.pair}>{sel("pgCd", "PG", pgs)}{text("pgMidVal", "상점 아이디 (MID, 50자)", { maxLength: "50" })}</div>
          <div className={styles.pair}>{text("prioritySn", "우선순위 (1~99, 작을수록 먼저)", { inputMode: "numeric" })}{text("merchantDisplayNm", "명세서 표시 이름 (34자)", { maxLength: "34" })}</div>
        </>}
        {type === "CARD_CONTRACT" && <>
          <div className={styles.pair}>{sel("cardCompanyCd", "카드사", pgCodes(o, "CARD_COMPANY_CD"))}{sel("settlementMethodCd", "정산 방식", pgCodes(o, "SETTLEMENT_METHOD_CD"))}</div>
          {direct && text("cardMerchantNo", "카드사 가맹점 번호 (20자)", { maxLength: "20" })}
        </>}
        {type === "CODE_MAPPING" && <>
          <div className={styles.pair}>{sel("pgCd", "PG", pgs)}{sel("pgCodeGroupCd", "대응 코드 그룹", pgCodes(o, "PG_CODE_GROUP_CD"))}</div>
          <div className={styles.pair}>
            {text("pgCodeRawVal", "PG 쪽 값 (20자)", { maxLength: "20" })}
            {sel("standardCodeVal", "표준 코드", o?.standardCodes[vals.pgCodeGroupCd] ?? [])}
          </div>
          {yn("outboundUseYn", "보낼 때도 이 값을 씀 (우리 코드 → PG 값)")}
        </>}
        {type !== "CODE_MAPPING" && (
          <div className={styles.pair}>
            <label className={form.field}><span>적용 시작</span><input type="datetime-local" className={form.control} value={vals.applyStartAt} disabled={!editable("applyStartAt")} onChange={(e) => put("applyStartAt")(e.target.value)} /></label>
            <label className={form.field}><span>적용 종료 (비우면 끝 없음)</span><input type="datetime-local" className={form.control} value={vals.applyEndAt} disabled={!editable("applyEndAt")} onChange={(e) => put("applyEndAt")(e.target.value)} /></label>
          </div>
        )}
        {yn("useYn", "사용")}
        <MemoField label="메모" value={vals.settingMemoCn} onChange={put("settingMemoCn")} maxLength={333} />
        <LastRoute error={m.error} confirm={confirm} setConfirm={setConfirm} />
        {m.isError && !(isApiError(m.error) && m.error.code === "PG_ROUTING_LAST") && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

function DeleteDialog({ r, what, onClose, onDone }: { r: PgRow; what: string; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = usePgRefresh();
  const [confirm, setConfirm] = useState(false);
  const m = useMutation({ mutationFn: () => deletePg(r, confirm), onSuccess: () => { refresh(); onDone(`${what}을(를) 지웠습니다.`); } });
  return (
    <Dialog title={`${what} 삭제`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok okText="삭제" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>목록에서 빠집니다. 지난 결제는 그때 값을 복사해 두어 영향이 없습니다.</p>
        <LastRoute error={m.error} confirm={confirm} setConfirm={setConfirm} />
        {m.isError && !(isApiError(m.error) && m.error.code === "PG_ROUTING_LAST") && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
