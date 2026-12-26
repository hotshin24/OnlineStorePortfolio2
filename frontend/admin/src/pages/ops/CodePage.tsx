import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchCodeGroup, fetchCodeGroups, groupLocked, type CodeValue } from "../../lib/opsSettings";
import { ATTR_VALUE_TYPE, label, OWNER_DOMAIN, POLICY_EDIT_LOCK, POLICY_UNIT } from "../../config/codes";
import { GroupDialog, PolicyDialog, ValueDialog } from "./CodeDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading } from "../../components/ui/Loading";

// 관리자 13 공통코드·정책값 (설계 운영 화면 ④ 16~20, 구현 IM-698 A·IM-699 A). 왼쪽 그룹 목록 + 오른쪽 상세, 고른 그룹은 ?group=
type Open = { k: "group" } | { k: "add" } | { k: "value"; v: CodeValue } | { k: "policy"; v: CodeValue } | null;

export function CodePage() {
  const [sp, setSp] = useSearchParams();
  const owner = sp.get("owner") ?? "";
  const keyword = sp.get("q") ?? "";
  const policyOnly = sp.get("policy") === "Y";
  const groupCd = sp.get("group") ?? "";
  const [kw, setKw] = useState(keyword);
  const { data: me } = useMe();
  const write = can(me, "SYS_CODE", "WRITE");
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["codeGroups", owner, keyword], queryFn: () => fetchCodeGroups(owner, keyword) });
  const one = useQuery({ queryKey: ["codeGroup", groupCd], queryFn: () => fetchCodeGroup(groupCd), enabled: groupCd !== "" });
  const g = one.data;
  const rows = (list.data ?? []).filter((r) => !policyOnly || r.policyGroupYn === "Y");
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; });
  const done = (t: string) => { setOpen(null); setNotice(t); };
  const policy = g?.policyGroupYn === "Y";
  const locked = g ? groupLocked(g) : true;
  const tool = (text: string, o: Open) => write ? <button type="button" className={styles.toolSmall} onClick={() => setOpen(o)}>{text}</button> : null;

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>공통코드·정책값</h1>
      </div>
      <p className={form.small}>
        업무 CHECK에 쓰는 그룹과 정책 그룹은 값 추가·코드·사용 여부를 Flyway로만 바꾸고, 화면에서는 이름·설명·정렬과 정책값만 고칩니다 (CM-19 A).
        바꾼 값은 데이터 변경 로그에 남고, 앱은 1분 안에 다시 읽습니다 (CM-21 A).
      </p>
      {groupCd === "PAYMENT_POLICY" && <p className={form.notice}>결제 승인·조회·실패 한도와 웹훅 재시도·처리 시간·중복 판정·보관 기간입니다. 현재 서버에 등록된 값과 허용 범위만 표시합니다.</p>}
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <SplitView
        list={
          <>
            <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); set("q", kw.trim()); }}>
              <div className={styles.filterRow}>
                <SelectField label="소유 도메인" value={owner} onChange={(v) => set("owner", v)} list={OWNER_DOMAIN} empty="전체" />
                <label className={form.field}>
                  <span>검색 (그룹 코드·이름)</span>
                  <input className={form.control} value={kw} onChange={(e) => setKw(e.target.value)} maxLength={50} />
                </label>
                <label className={form.check}>
                  <input type="checkbox" checked={policyOnly} onChange={(e) => set("policy", e.target.checked ? "Y" : "")} />
                  정책 그룹만
                </label>
                <div className={styles.buttons}><button type="submit" className={styles.toolSmall}>검색</button></div>
              </div>
            </form>
            <p className={form.small}>{list.isPending ? <Loading inline /> : `${rows.length}개 그룹`}</p>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>그룹 · 이름</th><th className={table.nowrap}>값</th><th className={table.nowrap}>화면 수정</th></tr></thead>
                <tbody>
                  {list.isError && <tr><td colSpan={3} className={table.empty}>{errorText(list.error)}</td></tr>}
                  {rows.map((r) => (
                    <tr key={r.codeGroupCd} className={`${table.clickable} ${r.codeGroupCd === groupCd ? split.selected : ""}`}
                      aria-selected={r.codeGroupCd === groupCd} onClick={() => set("group", r.codeGroupCd)}>
                      <td>{r.codeGroupCd}<br /><span className={styles.muted}>{r.codeGroupNm}</span> {r.useYn !== "Y" && <span className={table.badge}>사용 N</span>}</td>
                      <td className={table.nowrap}>{r.valueCnt}</td>
                      <td className={table.nowrap}>
                        {r.policyGroupYn === "Y" ? <span className={table.badgeStrong}>정책값</span>
                          : r.checkColumnCnt > 0 ? <span className={table.badge} title="업무 CHECK에 쓰여 이름·설명·정렬만">이름만</span> : "값 추가"}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        }
        detail={
          !groupCd ? <p className={styles.muted}>목록에서 그룹을 고르세요.</p> : !g ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : (
            <>
              <div className={styles.head}>
                <h2 className={styles.title}>
                  {g.codeGroupCd} {g.codeGroupNm} {policy && <span className={table.badgeStrong}>정책 그룹</span>}
                  {g.useYn !== "Y" && <span className={table.badge}>사용 N</span>}
                </h2>
                <p className={styles.sub}>{label(OWNER_DOMAIN, g.ownerDomainCd)} · {g.codeGroupEnglishNm}</p>
              </div>
              <SectionCard title="그룹 정보" tools={tool("편집", { k: "group" })}>
                <dl className={table.dl}>
                  <dt>소유 도메인</dt><dd>{label(OWNER_DOMAIN, g.ownerDomainCd)}</dd>
                  <dt>설명</dt><dd>{g.codeGroupDesc ?? "-"}</dd>
                  <dt>화면 수정</dt>
                  <dd>{policy ? "정책값만 (값 추가·사용 여부는 Flyway)" : g.checkColumnCnt > 0 ? `업무 CHECK ${g.checkColumnCnt}곳이 써서 이름·설명·정렬만` : "값 추가·수정 가능 (새 값 번호 900001~)"}</dd>
                </dl>
              </SectionCard>
              {policy ? (
                <SectionCard title={`정책값 (${g.values.length})`}>
                  <div className={table.wrap}>
                    <table className={table.table}>
                      <thead><tr><th>키 · 이름</th><th className={table.nowrap}>값</th><th className={table.nowrap}>허용 범위</th><th></th></tr></thead>
                      <tbody>
                        {g.values.map((v) => (
                          <tr key={v.codeId}>
                            <td>{v.codeCd}<br /><span className={styles.muted}>{v.codeNm}</span></td>
                            <td className={table.nowrap}><b>{v.attr1Val ?? "(미정)"}</b> {label(POLICY_UNIT, v.attr2Val)}</td>
                            <td className={table.nowrap}>{v.attr4Val || v.attr5Val ? `${v.attr4Val ?? ""} ~ ${v.attr5Val ?? ""}` : "-"}</td>
                            <td>
                              {v.adminValueEditYn === "N" ? <span className={form.small}>{label(POLICY_EDIT_LOCK, v.editLockReasonCd) || "화면에서 바꿀 수 없음. 배포로만"}</span>
                                : write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "policy", v })}>수정</button>}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </SectionCard>
              ) : (
                <SectionCard title={`값 (${g.values.length})`} tools={!locked ? tool("값 추가", { k: "add" }) : null}>
                  <div className={table.wrap}>
                    <table className={table.table}>
                      <thead>
                        <tr>
                          <th>코드</th><th>이름</th><th>영문</th><th className={table.nowrap}>정렬</th><th>사용</th>
                          {g.attrs.map((a) => <th key={a.no}>{a.name}</th>)}<th></th>
                        </tr>
                      </thead>
                      <tbody>
                        {g.values.map((v) => (
                          <tr key={v.codeId}>
                            <td>{v.codeCd}</td>
                            <td>{v.codeNm}</td>
                            <td>{v.codeEnglishNm}</td>
                            <td className={table.nowrap}>{v.sortSn}</td>
                            <td>{v.useYn}</td>
                            {g.attrs.map((a) => <td key={a.no}>{(v[`attr${a.no}Val` as keyof CodeValue] as string | null) ?? "-"}</td>)}
                            <td className={table.nowrap}>{write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "value", v })}>수정</button>}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </SectionCard>
              )}
              {g.attrs.length > 0 && (
                <SectionCard title="추가 속성 정의">
                  <table className={table.table}>
                    <thead><tr><th>칸</th><th>이름</th><th>형식</th><th>참조 그룹</th></tr></thead>
                    <tbody>
                      {g.attrs.map((a) => (
                        <tr key={a.no}><td>ATTR{a.no}</td><td>{a.name}</td><td>{label(ATTR_VALUE_TYPE, a.typeCd) || "-"}</td><td>{a.refGroupCd || "-"}</td></tr>
                      ))}
                    </tbody>
                  </table>
                </SectionCard>
              )}
              <SectionCard title={`쓰는 컬럼 (${g.columns.length})`}>
                {g.columns.length === 0 ? <p className={styles.muted}>쓰는 컬럼이 없습니다.</p> : (
                  <table className={table.table}>
                    <thead><tr><th>테이블</th><th>컬럼</th><th>CHECK</th></tr></thead>
                    <tbody>
                      {g.columns.map((c) => (
                        <tr key={`${c.tableNm}.${c.columnNm}`}><td>{c.tableNm}</td><td>{c.columnNm}</td><td>{c.checkConstraintYn}</td></tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </SectionCard>
            </>
          )
        }
      />
      {g && open?.k === "group" && <GroupDialog g={g} onClose={() => setOpen(null)} onDone={done} />}
      {g && open?.k === "add" && <ValueDialog g={g} onClose={() => setOpen(null)} onDone={done} />}
      {g && open?.k === "value" && <ValueDialog g={g} v={open.v} onClose={() => setOpen(null)} onDone={done} />}
      {g && open?.k === "policy" && <PolicyDialog v={open.v} onClose={() => setOpen(null)} onDone={done} />}
    </>
  );
}
