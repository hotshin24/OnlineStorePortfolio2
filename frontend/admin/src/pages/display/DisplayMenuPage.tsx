import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { DISPLAY_GENDER, label, MENU_INCLUSION, MENU_RULE, MENU_SORT, MENU_STOP } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import { fetchMenu, fetchMenus, type MenuDetail, type MenuRow } from "../../lib/displayMenus";
import { can, useMe } from "../../lib/session";
import { ItemsDialog, MenuDialog, ResumeDialog, RulesDialog, StopDialog } from "./MenuDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import split from "../../components/ui/Split.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Display.module.css";

const span = (a?: string | null, b?: string | null) => (a || b ? `${a ? dateTime(a) : "처음부터"} ~ ${b ? dateTime(b) : "계속"}` : "언제나");
type Open = "create" | "edit" | "rules" | "items" | "stop" | "resume" | null;

// 고객 메뉴 (22번, 태그 트리 17의 3장): 왼쪽 나무, 오른쪽 상세. 승인 없이 바로 바뀐다
export function DisplayMenuPage() {
  const { data: me } = useMe();
  const write = can(me, "PRM_DISPLAY_CATEGORY", "WRITE");
  const [params, setParams] = useSearchParams();
  const id = params.get("id");
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const { data: menus, error } = useQuery({ queryKey: ["displayMenus"], queryFn: fetchMenus });
  const { data: d, error: detailError } = useQuery({ queryKey: ["displayMenu", id], queryFn: () => fetchMenu(id!), enabled: !!id });
  const close = () => setOpen(null);
  const done = (text: string, menuId?: number) => { setOpen(null); setNotice(text); if (menuId) setParams({ id: String(menuId) }); };
  const props = { menus: menus ?? [], onClose: close, onDone: done };
  return (
    <>
      <div className={styles.countRow}>
        <h1 className={styles.title}>고객 메뉴</h1>
        {write && menus && <button type="button" className={styles.search} onClick={() => setOpen("create")}>메뉴 더하기</button>}
      </div>
      <p className={form.notice}>여기서 바꾼 것은 승인 없이 고객에게 바로 보입니다. 바꾼 사람과 앞뒤 값은 작업 기록에 남습니다.</p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      <SplitView
        list={
          <div className={table.wrap} tabIndex={0} role="region" aria-label="메뉴 나무">
            <table className={table.table}>
              <thead><tr><th>메뉴</th><th>상품</th><th>조건</th></tr></thead>
              <tbody>
                {!menus && !error && <LoadingRow cols={3} />}
                {menus?.length === 0 && <tr><td colSpan={3} className={table.empty}>메뉴가 없습니다. 고객은 앱에 정해 둔 메뉴를 봅니다.</td></tr>}
                {menus?.map((m) => <MenuLine key={m.menuId} m={m} on={String(m.menuId) === id} onPick={() => { setNotice(""); setParams({ id: String(m.menuId) }); }} />)}
              </tbody>
            </table>
          </div>
        }
        detail={!id ? <p className={styles.muted}>왼쪽에서 메뉴를 고르세요.</p> : detailError ? <p className={form.alert} role="alert">{errorText(detailError)}</p> : !d ? <Loading /> : <Detail d={d} write={write} onOpen={setOpen} />}
      />
      {menus && open === "create" && <MenuDialog {...props} parent={d} />}
      {d && open === "edit" && <MenuDialog {...props} menu={d} />}
      {d && open === "rules" && <RulesDialog {...props} menu={d} />}
      {d && open === "items" && <ItemsDialog {...props} menu={d} />}
      {d && open === "stop" && <StopDialog {...props} menu={d} />}
      {d && open === "resume" && <ResumeDialog {...props} menu={d} />}
    </>
  );
}

function MenuLine({ m, on, onPick }: { m: MenuRow; on: boolean; onPick: () => void }) {
  return (
    <tr className={on ? split.selected : undefined} aria-current={on || undefined}>
      <td><div className={m.level === 2 ? own.level2 : m.level === 3 ? own.level3 : undefined}>
        <button type="button" className={styles.toolSmall} onClick={onPick}>{m.name}</button> {!m.used && <span className={table.badge}>중지</span>}
        <div className={styles.muted}>{m.nameEn} · {m.path}</div>
      </div></td>
      <td className={table.nowrap}>{num(m.productCnt)}개{m.used && m.productCnt === 0 && <div><span className={table.badgeStrong}>빈 메뉴</span></div>}</td>
      <td className={table.nowrap}>{num(m.liveRuleCnt)}개</td>
    </tr>
  );
}

function Detail({ d, write, onOpen }: { d: MenuDetail; write: boolean; onOpen: (o: Open) => void }) {
  const tool = (o: Open, text: string) => write && <button type="button" className={styles.toolSmall} onClick={() => onOpen(o)}>{text}</button>;
  const none = !d.rules.some((r) => r.live && r.inclusion === "INCLUDE");
  return (
    <>
      <SectionCard title={d.name} tools={<>{tool("edit", "고치기")}{d.used ? tool("stop", "중지") : tool("resume", "다시 쓰기")}</>}>
        <InfoList rows={[
          ["고객 주소", `/category/${d.path}`], ["영문 이름", d.nameEn], ["차례", String(d.sort)], ["기본 정렬", label(MENU_SORT, d.defaultSort)], ["담당", d.responsibleAdminName ?? "없음"], ["지금 보이는 상품", `${num(d.productCnt)}개`],
          ...(d.used ? [] : [["중지", `${label(MENU_STOP, d.stopReason ?? "")}${d.stopDetail ? ` · ${d.stopDetail}` : ""}${d.statusChangedAt ? ` · ${dateTime(d.statusChangedAt)}` : ""}`], ["옛 주소로 들어오면", d.redirectPath ? `/category/${d.redirectPath}로 감` : "찾을 수 없는 쪽"]] as [string, string][]),
        ]} />
        <p className={form.small}>주소는 바꿀 수 없습니다. 바꾸려면 새로 만들고 이 메뉴를 중지합니다.</p>
      </SectionCard>
      <SectionCard title="넣는 조건과 빼는 조건" tools={tool("rules", "조건 고치기")}>
        <p className={form.small}>같은 종류끼리는 하나만 맞아도 되고, 다른 종류는 모두 맞아야 합니다. 빼는 조건이 넣는 조건보다 앞서고, 직접 넣거나 뺀 상품은 조건보다 앞섭니다.</p>
        {none && <p className={form.notice}>지금 켜진 넣는 조건이 없습니다. 직접 넣은 상품만 보입니다.</p>}
        {d.rules.length > 0 && (
          <div className={table.wrap} tabIndex={0} role="region" aria-label="조건 표">
            <table className={table.table}>
              <thead><tr><th>넣기·빼기</th><th>조건</th><th>기간</th><th>지금</th><th>까닭 / 넣은 사람</th></tr></thead>
              <tbody>{d.rules.map((r) => (
                <tr key={`${r.type}${r.gender ?? r.targetId}`}>
                  <td className={table.nowrap}>{label(MENU_INCLUSION, r.inclusion)}</td>
                  <td>{label(MENU_RULE, r.type)}<div className={styles.muted}>{r.gender ? label(DISPLAY_GENDER, r.gender) : (r.targetName ?? r.targetId)}</div></td>
                  <td className={table.nowrap}>{span(r.startAt, r.endAt)}</td>
                  <td className={table.nowrap}>{r.live ? "켜짐" : r.on ? "기간 밖" : "꺼 둠"}</td>
                  <td>{r.reason ?? "-"}<div className={styles.muted}>{r.registeredByName ?? "-"}</div></td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        )}
      </SectionCard>
      <SectionCard title="직접 고른 상품과 고정" tools={tool("items", "상품 고치기")}>
        {d.items.length === 0 ? <p className={styles.muted}>직접 고른 상품이 없습니다.</p> : (
          <div className={table.wrap} tabIndex={0} role="region" aria-label="직접 고른 상품 표">
            <table className={table.table}>
              <thead><tr><th>상품</th><th>넣기·빼기</th><th>맨 앞 고정</th><th>끝</th><th>지금 메뉴에</th></tr></thead>
              <tbody>{d.items.map((i) => (
                <tr key={i.styleId}>
                  <td>{i.styleName}<div className={styles.muted}>{i.styleNo}{i.reason && ` · ${i.reason}`}</div></td>
                  <td className={table.nowrap}>{label(MENU_INCLUSION, i.inclusion)}</td>
                  <td className={table.nowrap}>{i.pin ? <>{i.pin}번째<div className={styles.muted}>{span(i.pinStartAt, i.pinEndAt)}</div></> : "-"}</td>
                  <td className={table.nowrap}>{i.endAt ? dateTime(i.endAt) : "-"}</td>
                  <td className={table.nowrap}>{i.visible ? "보임" : "안 보임"}</td>
                </tr>
              ))}</tbody>
            </table>
          </div>
        )}
      </SectionCard>
    </>
  );
}
