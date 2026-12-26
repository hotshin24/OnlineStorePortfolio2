import { errorText } from "../../lib/errors";
import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { ColorSwatch } from "../../components/ui/ColorSwatch";
import { OwnImage } from "../../components/ui/OwnImage";
import { SelectField } from "../../components/ui/DialogParts";
import { can, useMe } from "../../lib/session";
import { adminList, BRAND_STOP, day, fetchList, fetchOne, mcodes, txt, when, type MasterOptions, type MRow , useMasterOptions } from "../../lib/productMasters";
import { label } from "../../config/codes";
import { Card, EmptyDetail, MasterShell } from "./MasterShell";
import { ConfirmDialog, EditDialog, StopDialog, type Spec } from "./MasterDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import m from "./Masters.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 10 브랜드·라인 (설계 상품마스터 ①, PC-222~PC-233 A, IM-482~IM-485 A). 조회는 브랜드 범위를 보지 않고 수정·중지·재개는 담당 범위 안만(서버).
const USE: [string, string][] = [["Y", "사용"], ["N", "중지"]];

type Open = { k: "create" | "basic" | "notice" | "guide" | "showroom" | "stop" | "resume"; line?: boolean } | null;

function specs(o: MasterOptions | undefined, slugLocked: boolean): Record<string, Spec[]> {
  return {
    basic: [
      { key: "brandNm", label: "이름", type: "text", maxLength: 33, required: true },
      { key: "brandEnglishNm", label: "영문 이름", type: "text", maxLength: 100, required: true },
      { key: "brandShortNm", label: "짧은 이름", type: "text", maxLength: 16 },
      { key: "responsibleAdminUserId", label: "담당 관리자 (로고·고시·안내 책임)", type: "admin", list: adminList(o) },
      { key: "sortSn", label: "정렬", type: "int" },
    ],
    notice: [
      { key: "qualityAssuranceStandardCn", label: "품질보증기준", type: "area", maxLength: 333 },
      { key: "afterServiceManagerNm", label: "A/S 책임자", type: "text", maxLength: 33 },
      { key: "afterServicePhoneNo", label: "A/S 전화번호", type: "text", maxLength: 20 },
    ],
    guide: [
      { key: "afterServiceEmailVal", label: "접수 이메일", type: "text", maxLength: 100 },
      { key: "afterServiceHoursCn", label: "운영시간", type: "text", maxLength: 66 },
      { key: "afterServiceRequestUrl", label: "온라인 접수 경로", type: "text", maxLength: 300 },
      { key: "afterServiceAcceptanceGuideCn", label: "접수 안내", type: "area", maxLength: 333 },
      { key: "qualityAssurancePolicyUrl", label: "품질보증 상세 경로", type: "text", maxLength: 300 },
    ],
    showroom: [
      { key: "brandSlugVal", label: "경로 키 (소문자·숫자·하이픈)", type: "text", maxLength: 50, disabled: slugLocked,
        hint: slugLocked ? "공개된 브랜드라 경로 키를 바꿀 수 없습니다 (IM-484 A)." : "공개 뒤에는 바꿀 수 없고 다시 쓰지 않습니다." },
      { key: "brandTaglineCn", label: "한 줄 소개", type: "text", maxLength: 66 },
      { key: "brandIntroductionCn", label: "소개", type: "area", maxLength: 1000 },
      { key: "brandLaunchDt", label: "최초 공개일", type: "date" },
      { key: "brandLogoUrl", label: "로고", type: "text", maxLength: 300 },
      { key: "brandDarkBackgroundLogoUrl", label: "어두운 배경 로고", type: "text", maxLength: 300 },
      { key: "brandSquareLogoUrl", label: "정사각 로고", type: "text", maxLength: 300 },
      { key: "brandPrimaryColorHexVal", label: "대표 색", type: "hex", maxLength: 7 },
      { key: "defaultStyleMoodCd", label: "기본 무드", type: "select", list: mcodes(o, "PRD_BRAND.DEFAULT_STYLE_MOOD_CD") },
    ],
  };
}

export function BrandPage() {
  const [sp, setSp] = useSearchParams();
  const useYn = sp.get("useYn") ?? "";
  const id = Number(sp.get("id") ?? 0);
  const { data: me } = useMe();
  const write = can(me, "PRD_MASTER", "WRITE");
  const o = useMasterOptions().data;
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const q = new URLSearchParams(useYn ? { useYn } : {});
  const list = useQuery({ queryKey: ["masterList", "brands", q.toString()], queryFn: () => fetchList("brands", q) });
  const one = useQuery({ queryKey: ["masterOne", "brands", id], queryFn: () => fetchOne("brands", id), enabled: id > 0 });
  const b = one.data;
  const all = list.data ?? [];
  const parentChoices = all.filter((x) => x.brandTypeCd === "BRAND" && o?.scopeBrandIds.includes(Number(x.brandId)));
  const pick = (n: number) => setSp((p) => { const x = new URLSearchParams(p); x.set("id", String(n)); return x; });
  const done = (t: string) => { setOpen(null); setNotice(t); };
  const sp2 = specs(o, b?.slugLocked === true);
  const noticeFull = !!b && ["qualityAssuranceStandardCn", "afterServiceManagerNm", "afterServicePhoneNo"].every((k) => b[k]);
  const stopName = (c: unknown) => label(mcodes(o, "PRD_BRAND.BRAND_STOP_REASON_CD"), c);
  const edit = (k: NonNullable<Open>["k"]) => write && b ? <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k })}>편집</button> : null;

  return (
    <>
    <MasterShell
      notice={notice}
      list={
        <>
            {list.error && <p className={form.alert} role="alert">{errorText(list.error)} <button type="button" disabled={list.isFetching} onClick={() => void list.refetch()}>다시 불러오기</button></p>}
          <div className={styles.filters}>
            <div className={styles.filterRow}>
              <SelectField label="사용" value={useYn} onChange={(v) => setSp(v ? { useYn: v } : {})} list={USE} empty="전체" />
              {write && (
                <div className={styles.buttons}>
                  {o?.allBrandScope && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "create" })}>브랜드 만들기</button>}
                  {parentChoices.length > 0 && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "create", line: true })}>라인 만들기</button>}
                </div>
              )}
            </div>
          </div>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr><th>약어</th><th>이름</th><th className={table.nowrap}>구분</th><th>사용</th><th className={table.nowrap}>담당</th></tr>
              </thead>
              <tbody>
                {list.isPending && <LoadingRow cols={5} />}
                  {!list.error && list.data?.length === 0 && <tr><td colSpan={5} className={table.empty}>조건에 맞는 항목이 없습니다.</td></tr>}
                {all.map((r) => (
                  <tr key={String(r.brandId)} className={`${table.clickable} ${Number(r.brandId) === id ? m.selected : ""}`} onClick={() => pick(Number(r.brandId))}
                    aria-selected={Number(r.brandId) === id}>
                    <td className={table.nowrap}>{txt(r.brandCd)}</td>
                    <td className={r.parentBrandId ? m.indent : undefined}>{r.parentBrandId ? "└ " : ""}{txt(r.brandNm)}</td>
                    <td className={table.nowrap}>{r.brandTypeCd === "LINE" ? "라인" : "브랜드"}</td>
                    <td>{r.useYn === "Y" ? "사용" : <span className={table.badge}>중지 · {stopName(r.brandStopReasonCd)}</span>}</td>
                    <td className={table.nowrap}>{txt(r.responsibleAdminNm)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      }
      detail={
        !id ? <EmptyDetail text="목록에서 브랜드나 라인을 고르세요." /> : !b ? (one.isError ? <p className={form.alert} role="alert">{errorText(one.error)} <button type="button" disabled={one.isFetching} onClick={() => void one.refetch()}>다시 불러오기</button></p> : <Loading />) : (
          <>
            <div className={styles.head}>
              <h2 className={styles.title}>
                {txt(b.brandCd)} {txt(b.brandNm)}
                <span className={table.badge}>{label(mcodes(o, "PRD_BRAND.BRAND_TYPE_CD"), b.brandTypeCd)}</span>
                {b.useYn === "Y" ? <span className={table.badge}>사용</span> : <span className={table.badgeStrong}>중지 · {stopName(b.brandStopReasonCd)}</span>}
              </h2>
              <p className={styles.sub}>
                {b.parent ? `상위 ${txt((b.parent as MRow).cd)} ${txt((b.parent as MRow).nm)} · ` : ""}최종 수정 {when(b.updatedAt)}
              </p>
            </div>
            <Card title="식별 (③)" tools={edit("basic")}>
              <dl className={table.dl}>
                <dt>약어</dt><dd>{txt(b.brandCd)} (바꿀 수 없음)</dd>
                <dt>영문 · 짧은 이름</dt><dd>{txt(b.brandEnglishNm)} · {txt(b.brandShortNm)}</dd>
                <dt>담당 관리자</dt><dd>{txt(b.responsibleAdminNm)}</dd>
                <dt>정렬</dt><dd>{txt(b.sortSn)}</dd>
              </dl>
            </Card>
            <Card title={`상품정보제공고시 기본값 · 개정 v${txt(b.noticeDefaultVer)} (④)`} tools={edit("notice")}>
              <dl className={table.dl}>
                <dt>품질보증기준</dt><dd>{txt(b.qualityAssuranceStandardCn)}</dd>
                <dt>A/S 책임자 · 전화</dt><dd>{txt(b.afterServiceManagerNm)} · {txt(b.afterServicePhoneNo)}</dd>
                <dt>개정 일시</dt><dd>{when(b.noticeDefaultChangedAt)}</dd>
              </dl>
              <p className={form.small}>셋 중 하나를 바꾸면 개정 번호가 1 오릅니다. 라인은 상위 값을 물려받지 않습니다 (PC-230 A).</p>
            </Card>
            <Card title="A/S·품질보증 안내 (⑤)" tools={edit("guide")}>
              <dl className={table.dl}>
                <dt>접수 이메일</dt><dd>{txt(b.afterServiceEmailVal)}</dd>
                <dt>운영시간</dt><dd>{txt(b.afterServiceHoursCn)}</dd>
                <dt>온라인 접수</dt><dd>{txt(b.afterServiceRequestUrl)}</dd>
                <dt>접수 안내</dt><dd>{txt(b.afterServiceAcceptanceGuideCn)}</dd>
                <dt>품질보증 상세</dt><dd>{txt(b.qualityAssurancePolicyUrl)}</dd>
              </dl>
            </Card>
            <Card title="브랜드관 (⑥)" tools={edit("showroom")}>
              <dl className={table.dl}>
                <dt>경로 키</dt><dd>{txt(b.brandSlugVal)}{b.slugLocked === true && " (공개 뒤 바꿀 수 없음)"}</dd>
                <dt>한 줄 소개</dt><dd>{txt(b.brandTaglineCn)}</dd>
                <dt>소개</dt><dd>{txt(b.brandIntroductionCn)}</dd>
                <dt>최초 공개일</dt><dd>{day(b.brandLaunchDt)}</dd>
                <dt>로고</dt>
                <dd>
                  {["brandLogoUrl", "brandDarkBackgroundLogoUrl", "brandSquareLogoUrl"].some((k) => b[k])
                    ? ["brandLogoUrl", "brandDarkBackgroundLogoUrl", "brandSquareLogoUrl"].filter((k) => b[k]).map((k) => <OwnImage key={k} url={b[k]} alt={`${String(b.brandNm)} 로고`} className={m.logo} />)
                    : "-"}
                </dd>
                <dt>대표 색 · 무드</dt>
                <dd><ColorSwatch hex={b.brandPrimaryColorHexVal} />{txt(b.brandPrimaryColorHexVal)} · {label(mcodes(o, "PRD_BRAND.DEFAULT_STYLE_MOOD_CD"), b.defaultStyleMoodCd)}</dd>
              </dl>
            </Card>
            <Card title="사용 상태 (⑦)"
              tools={write && (b.useYn === "Y"
                ? <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "stop" })}>사용 중지</button>
                : <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "resume" })} disabled={!noticeFull}>{b.brandStopReasonCd === "PREPARING" ? "사용 시작" : "재개"}</button>)}>
              <dl className={table.dl}>
                <dt>사용</dt><dd>{b.useYn === "Y" ? "사용" : `중지 · ${stopName(b.brandStopReasonCd)}`}</dd>
                <dt>상세 사유</dt><dd>{txt(b.brandStopReasonCn)}</dd>
                <dt>후속 브랜드</dt><dd>{b.successor ? `${txt((b.successor as MRow).cd)} ${txt((b.successor as MRow).nm)}` : "-"}</dd>
                <dt>바뀐 일시</dt><dd>{when(b.useStatusChangedAt)}</dd>
              </dl>
              {b.useYn !== "Y" && !noticeFull && <p className={form.small}>고시 기본값 3개(품질보증기준·A/S 책임자·A/S 전화)를 모두 채워야 열 수 있습니다 (IM-485 A).</p>}
              {b.brandTypeCd === "BRAND" && <p className={form.small}>사용 중인 라인이 있으면 상위 브랜드를 중지할 수 없습니다 (PC-225 A).</p>}
            </Card>
            {Array.isArray(b.lines) && b.lines.length > 0 && (
              <Card title="라인">
                <table className={table.table}>
                  <thead><tr><th>약어</th><th>이름</th><th>사용</th></tr></thead>
                  <tbody>
                    {(b.lines as MRow[]).map((l) => (
                      <tr key={String(l.brandId)} className={table.clickable} onClick={() => pick(Number(l.brandId))}>
                        <td>{txt(l.brandCd)}</td><td>{txt(l.brandNm)}</td><td>{l.useYn === "Y" ? "사용" : `중지 · ${stopName(l.brandStopReasonCd)}`}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </Card>
            )}
            <p className={form.small}>변경 기록: 사용 여부·담당·고시 기본값 3개는 데이터 변경 로그에 남습니다 (⑧, 시스템 SY-69 A).</p>
          </>
        )
      }
    />
    {open?.k === "create" && (
      <EditDialog kind="brands" title={open.line ? "라인 만들기" : "브랜드 만들기"} row={{}} create
        extra={{ brandTypeCd: open.line ? "LINE" : "BRAND" }}
        note={open.line ? "라인은 고른 상위 브랜드가 담당 범위 안일 때 만듭니다. 사용 시작 전으로 만들어집니다 (PC-353 A)." : "새 브랜드는 브랜드 전체 담당 범위가 있는 관리자만 만듭니다. 사용 시작 전으로 만들어집니다 (PC-353 A)."}
        specs={[
          ...(open.line ? [{ key: "parentBrandId", label: "상위 브랜드", type: "admin", required: true,
            list: parentChoices.map((x) => [String(x.brandId), `${String(x.brandCd)} ${String(x.brandNm)}`] as const) } satisfies Spec] : []),
          { key: "brandCd", label: "약어 (영문 대문자·숫자, 바꿀 수 없고 다시 쓰지 않음)", type: "text", upper: true, maxLength: 10, required: true },
          { key: "brandNm", label: "이름", type: "text", maxLength: 33, required: true },
          { key: "brandEnglishNm", label: "영문 이름", type: "text", maxLength: 100, required: true },
        ]}
        onClose={() => setOpen(null)}
        onDone={(t, saved) => { done(t); if (saved?.brandId) pick(Number(saved.brandId)); }}
      />
    )}
    {b && open && ["basic", "notice", "guide", "showroom"].includes(open.k) && (
      <EditDialog kind="brands" row={b} specs={sp2[open.k]} onClose={() => setOpen(null)} onDone={done}
        title={`${String(b.brandCd)} ${{ basic: "식별", notice: "고시 기본값", guide: "A/S·품질보증 안내", showroom: "브랜드관" }[open.k as "basic"]} 편집`}
        note={open.k === "notice" ? "셋 중 하나라도 바뀌면 같은 저장에서 개정 번호가 1 오릅니다." : undefined} />
    )}
    {b && open?.k === "stop" && (
      <StopDialog kind="brands" row={b} title={`${String(b.brandCd)} 사용 중지`} reasons={mcodes(o, "PRD_BRAND.BRAND_STOP_REASON_CD", BRAND_STOP)}
        successorKey="successorBrandId" allowSuccessor={["REBRANDING", "OPERATION_ENDED"]} needSuccessor={[]}
        successors={all.filter((x) => x.brandId !== b.brandId).map((x) => [String(x.brandId), `${String(x.brandCd)} ${String(x.brandNm)}`] as const)}
        note="새 품번 발급과 라인의 새 상위 지정만 막습니다. 이미 있는 상품은 그대로입니다 (PC-225 A)."
        onClose={() => setOpen(null)} onDone={done} />
    )}
    {b && open?.k === "resume" && (
      <ConfirmDialog kind="brands" row={b} action="resume" title={`${String(b.brandCd)} ${b.brandStopReasonCd === "PREPARING" ? "사용 시작" : "재개"}`}
        okText={b.brandStopReasonCd === "PREPARING" ? "사용 시작" : "재개"} done="사용을 시작했습니다." onClose={() => setOpen(null)} onDone={done}>
        <p className={form.small}>라인은 상위 브랜드가 사용 중일 때만 열립니다. 중지 사유·후속 브랜드는 지워집니다.</p>
      </ConfirmDialog>
    )}
    </>
  );
}
