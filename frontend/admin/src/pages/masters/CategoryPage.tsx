import { errorText } from "../../lib/errors";
import { useMemo, useState, type ReactNode } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../../lib/session";
import { adminList, CATEGORY_STOP, day, fetchList, fetchOne, mcodes, txt, when, type MasterOptions, type MRow , useMasterOptions } from "../../lib/productMasters";
import { label } from "../../config/codes";
import { Card, EmptyDetail, MasterShell } from "./MasterShell";
import { ConfirmDialog, EditDialog, ReviewDialog, StopDialog, type Spec } from "./MasterDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import m from "./Masters.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 10 관리 분류 (설계 상품마스터 ② 14~16, PC-209~PC-221 A). 행 추가·코드·품번 약어·고시 품목군·사이즈 체계는 Flyway만 (PC-211 A).
type Open = { k: "criteria" | "attrs" | "review" | "stop" | "resume" } | null;

function specs(o: MasterOptions | undefined): Record<string, Spec[]> {
  return {
    criteria: [
      { key: "classificationCriteriaCn", label: "포함 기준", type: "area", maxLength: 333 },
      { key: "classificationExclusionCn", label: "제외·혼동 안내", type: "area", maxLength: 333 },
      { key: "responsibleAdminUserId", label: "담당 관리자", type: "admin", list: adminList(o) },
      { key: "sortSn", label: "정렬", type: "int" },
    ],
    attrs: [
      { key: "sizeMeasurementPartJson", label: "실측 부위 (측정 부위 코드)", type: "chips", upper: true, maxLength: 40 },
      { key: "requiredDetailAttributeJson", label: "필수 상세 속성 키", type: "chips", upper: true, maxLength: 40 },
      { key: "defaultBoxSizeCd", label: "기본 박스 규격", type: "select", list: mcodes(o, "PRD_CATEGORY.DEFAULT_BOX_SIZE_CD") },
    ],
  };
}

type Node = { row: MRow; children: Node[] };

function buildTree(rows: MRow[]): Node[] {
  const byKey = new Map<string, Node>();
  for (const r of rows) byKey.set(String(r.categoryPathKeyVal), { row: r, children: [] });
  const roots: Node[] = [];
  for (const n of byKey.values()) {
    const p = n.row.parentCategoryPathKeyVal ? byKey.get(String(n.row.parentCategoryPathKeyVal)) : undefined;
    (p ? p.children : roots).push(n);
  }
  return roots;
}

/** 이름 찾기: 맞는 분류와 그 상위를 남김 */
function filterTree(nodes: Node[], word: string): Node[] {
  if (!word) return nodes;
  return nodes.flatMap((n) => {
    const kids = filterTree(n.children, word);
    return String(n.row.categoryNm).includes(word) || kids.length ? [{ ...n, children: kids }] : [];
  });
}

export function CategoryPage() {
  const [sp, setSp] = useSearchParams();
  const reviewDue = sp.get("reviewDue") === "true";
  const id = Number(sp.get("id") ?? 0);
  const { data: me } = useMe();
  const write = can(me, "PRD_MASTER", "WRITE");
  const o = useMasterOptions().data;
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const [word, setWord] = useState("");
  const [shut, setShut] = useState<Set<string>>(new Set());
  const q = new URLSearchParams(reviewDue ? { reviewDue: "true" } : {});
  const list = useQuery({ queryKey: ["masterList", "categories", q.toString()], queryFn: () => fetchList("categories", q) });
  const one = useQuery({ queryKey: ["masterOne", "categories", id], queryFn: () => fetchOne("categories", id), enabled: id > 0 });
  const c = one.data;
  const tree = useMemo(() => (reviewDue ? (list.data ?? []).map((row) => ({ row, children: [] })) : buildTree(list.data ?? [])), [list.data, reviewDue]);
  const shown = filterTree(tree, word.trim());
  const pick = (n: number) => setSp((p) => { const x = new URLSearchParams(p); x.set("id", String(n)); return x; });
  const done = (t: string) => { setOpen(null); setNotice(t); };
  const small = c && Number(c.categoryLevelVal) === 3;
  const stopName = (v: unknown) => label(mcodes(o, "PRD_CATEGORY.CATEGORY_STOP_REASON_CD"), v);
  const parentOn = (() => {
    if (!c?.parentCategoryPathKeyVal) return true;
    return (list.data ?? []).find((r) => r.categoryPathKeyVal === c.parentCategoryPathKeyVal)?.useYn !== "N";
  })();
  const sameLevel = (list.data ?? []).filter((r) => c && r.categoryLevelVal === c.categoryLevelVal && r.categoryId !== c.categoryId && r.useYn === "Y");
  const edit = (k: "criteria" | "attrs") => (write && c ? <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k })}>편집</button> : null);

  const renderNodes = (nodes: Node[]): ReactNode =>
    nodes.map((n) => {
      const key = String(n.row.categoryPathKeyVal);
      const closed = !word && shut.has(key);
      const on = Number(n.row.categoryId) === id;
      return (
        <li key={key} role="treeitem" aria-expanded={n.children.length ? !closed : undefined} aria-selected={on}>
          <div className={m.node}>
            {n.children.length > 0 ? (
              <button type="button" className={m.toggle} aria-label={closed ? "펼치기" : "접기"}
                onClick={() => setShut((s) => { const x = new Set(s); if (x.has(key)) x.delete(key); else x.add(key); return x; })}>
                {closed ? "▸" : "▾"}
              </button>
            ) : <span className={m.toggle} aria-hidden="true" />}
            <button type="button" className={`${m.nodeButton} ${n.row.useYn === "N" ? m.off : ""}`} aria-current={on} onClick={() => pick(Number(n.row.categoryId))}>
              {txt(n.row.categoryNm)}
            </button>
            {n.row.useYn === "N" && <span className={table.badge}>{stopName(n.row.categoryStopReasonCd)}</span>}
            {reviewDue && <span className={styles.muted}>{String(n.row.categoryPathKeyVal)} · 예정 {day(n.row.nextReviewDueDt)}</span>}
          </div>
          {n.children.length > 0 && !closed && <ul role="group">{renderNodes(n.children)}</ul>}
        </li>
      );
    });

  return (
    <>
      <MasterShell
        notice={notice}
        list={
          <>
            {list.error && <p className={form.alert} role="alert">{errorText(list.error)} <button type="button" disabled={list.isFetching} onClick={() => void list.refetch()}>다시 불러오기</button></p>}
            <div className={styles.filters}>
              <div className={styles.filterRow}>
                <label className={form.field}>
                  <span>이름 찾기</span>
                  <input className={form.control} value={word} onChange={(e) => setWord(e.target.value)} placeholder="예: 재킷" />
                </label>
                <div className={styles.checks}>
                  <label className={form.check}>
                    <input type="checkbox" checked={reviewDue} onChange={(e) => setSp(e.target.checked ? { reviewDue: "true" } : {})} />
                    검토 예정일이 지난 분류만
                  </label>
                </div>
              </div>
            </div>
            {list.isPending ? <Loading /> : list.error ? null : shown.length === 0 ? <p className={styles.muted}>맞는 분류가 없습니다.</p> : (
              <ul className={m.tree} role="tree" aria-label="관리 분류">{renderNodes(shown)}</ul>
            )}
          </>
        }
        detail={
          !id ? <EmptyDetail text="트리에서 분류를 고르세요." /> : !c ? (one.isError ? <p className={form.alert} role="alert">{errorText(one.error)} <button type="button" disabled={one.isFetching} onClick={() => void one.refetch()}>다시 불러오기</button></p> : <Loading />) : (
            <>
              <div className={styles.head}>
                <h2 className={styles.title}>
                  {txt(c.categoryNm)} <span className={table.badge}>{["", "대분류", "중분류", "소분류"][Number(c.categoryLevelVal)]}</span>
                  {c.useYn === "Y" ? <span className={table.badge}>사용</span> : <span className={table.badgeStrong}>중지 · {stopName(c.categoryStopReasonCd)}</span>}
                </h2>
                <p className={styles.sub}>경로 키 {txt(c.categoryPathKeyVal)} · 영문 {txt(c.categoryEnglishNm)} · 최종 수정 {when(c.updatedAt)}</p>
              </div>
              <Card title="고정 값 (⑭)">
                <dl className={table.dl}>
                  <dt>품번 약어</dt><dd>{txt(c.styleNoItemCd)}</dd>
                  <dt>고시 품목군</dt><dd>{label(mcodes(o, "PRD_CATEGORY.ITEM_NOTICE_GROUP_CD"), c.itemNoticeGroupCd)}</dd>
                  <dt>사이즈 체계</dt><dd>{label(mcodes(o, "PRD_CATEGORY.SIZE_SYSTEM_CD"), c.sizeSystemCd)}</dd>
                </dl>
                <p className={form.small}>행 추가와 이 칸들은 Flyway 시드로만 바꿉니다 (PC-211 A).</p>
              </Card>
              <Card title="분류 기준 (⑮)" tools={edit("criteria")}>
                <dl className={table.dl}>
                  <dt>포함 기준</dt><dd>{txt(c.classificationCriteriaCn)}</dd>
                  <dt>제외·혼동 안내</dt><dd>{txt(c.classificationExclusionCn)}</dd>
                  <dt>담당</dt><dd>{txt(c.responsibleAdminNm)}</dd>
                  <dt>정렬</dt><dd>{txt(c.sortSn)}</dd>
                </dl>
              </Card>
              {small && (
                <Card title="소분류 속성 (⑮)" tools={edit("attrs")}>
                  <dl className={table.dl}>
                    <dt>실측 부위</dt><dd>{txt(c.sizeMeasurementPartJson)}</dd>
                    <dt>필수 상세 속성</dt><dd>{txt(c.requiredDetailAttributeJson)}</dd>
                    <dt>기본 박스 규격</dt><dd>{label(mcodes(o, "PRD_CATEGORY.DEFAULT_BOX_SIZE_CD"), c.defaultBoxSizeCd)}</dd>
                  </dl>
                  <p className={form.small}>바꿔도 이미 등록한 스타일은 고치지 않습니다. 기본 박스 규격은 등록 때 스타일에 복사됩니다 (PC-219 A, PC-220 A).</p>
                </Card>
              )}
              <Card title="기준 검토 (⑯)" tools={write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "review" })}>검토 완료</button>}>
                <dl className={table.dl}>
                  <dt>마지막 검토</dt><dd>{when(c.lastReviewedAt)} {c.lastReviewedByAdminNm ? `· ${String(c.lastReviewedByAdminNm)}` : ""}</dd>
                  <dt>다음 검토 예정</dt><dd>{day(c.nextReviewDueDt)}</dd>
                </dl>
              </Card>
              <Card title="사용 상태 (⑮)"
                tools={write && (c.useYn === "Y"
                  ? <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "stop" })}>사용 중지</button>
                  : <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "resume" })} disabled={!parentOn}>{c.categoryStopReasonCd === "PREPARING" ? "사용 시작" : "재개"}</button>)}>
                <dl className={table.dl}>
                  <dt>사용</dt><dd>{c.useYn === "Y" ? "사용" : `중지 · ${stopName(c.categoryStopReasonCd)}`}</dd>
                  <dt>상세 사유</dt><dd>{txt(c.categoryStopReasonCn)}</dd>
                  <dt>후속 분류</dt><dd>{c.successor ? `${txt((c.successor as MRow).nm)} (${txt((c.successor as MRow).cd)})` : "-"}</dd>
                  <dt>바뀐 일시</dt><dd>{when(c.useStatusChangedAt)}</dd>
                </dl>
                {c.useYn !== "Y" && !parentOn && <p className={form.small}>상위 분류가 중지되어 있어 열 수 없습니다 (IM-485 A).</p>}
                <p className={form.small}>사용 중인 하위가 있으면 상위를 중지할 수 없습니다. 중지는 새 배정만 막고 기존 스타일은 옮기지 않습니다 (PC-212 C, PC-214 A).</p>
              </Card>
            </>
          )
        }
      />
      {c && open && (open.k === "criteria" || open.k === "attrs") && (
        <EditDialog kind="categories" row={c} specs={specs(o)[open.k]} onClose={() => setOpen(null)} onDone={done}
          title={`${String(c.categoryNm)} ${open.k === "criteria" ? "분류 기준" : "소분류 속성"} 편집`} />
      )}
      {c && open?.k === "review" && <ReviewDialog row={c} onClose={() => setOpen(null)} onDone={done} />}
      {c && open?.k === "stop" && (
        <StopDialog kind="categories" row={c} title={`${String(c.categoryNm)} 사용 중지`} reasons={mcodes(o, "PRD_CATEGORY.CATEGORY_STOP_REASON_CD", CATEGORY_STOP)}
          successorKey="successorCategoryId" allowSuccessor={["MERGED"]} needSuccessor={["MERGED"]}
          successors={sameLevel.map((r) => [String(r.categoryId), `${String(r.categoryNm)} (${String(r.categoryPathKeyVal)})`] as const)}
          note="통합이면 같은 단계의 사용 중인 후속 분류를 고릅니다 (PC-214 A)." onClose={() => setOpen(null)} onDone={done} />
      )}
      {c && open?.k === "resume" && (
        <ConfirmDialog kind="categories" row={c} action="resume" title={`${String(c.categoryNm)} ${c.categoryStopReasonCd === "PREPARING" ? "사용 시작" : "재개"}`}
          okText={c.categoryStopReasonCd === "PREPARING" ? "사용 시작" : "재개"} done="분류를 열었습니다." onClose={() => setOpen(null)} onDone={done}>
          <p className={form.small}>상위 분류가 사용 중일 때만 열립니다. 중지 사유·후속 분류는 지워집니다.</p>
        </ConfirmDialog>
      )}
    </>
  );
}
