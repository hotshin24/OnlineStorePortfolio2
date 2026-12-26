import { useState, type FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { Loading } from "../../components/ui/Loading";
import { EXHIBITION_TYPE } from "../../config/codes";
import { actionOf } from "../../lib/actionView";
import { blanksOfExhibition, emptyExhibition, fetchCampaigns, fetchDisplay, formOfExhibition, inputOfExhibition, moved, newSection, saveDisplay, useDisplayAction, type Exhibition, type ExhibitionForm, type SectionForm } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { MovedNotice } from "./DisplayParts";
import { ImagePair } from "./ImagePair";
import { Channels, SectionEditor } from "./SectionEditor";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";

// 기획전 쓰기·고치기 (22번, 태그 트리 10 2-3). 규칙은 서버가 보고, 화면은 빈 칸과 숫자 모양만 본다.
const SECTION_MAX = 20;   // 서버 상한

export function ExhibitionNewPage() {
  const [start] = useState(emptyExhibition);
  return <View title="새 기획전" back="/exhibitions" start={start} />;
}

export function ExhibitionEditPage() {
  const { id = "" } = useParams();
  const { data: d, error } = useQuery({ queryKey: ["display", "exhibitions", id], queryFn: () => fetchDisplay<Exhibition>("exhibitions", id) });
  const back = `/exhibitions/${id}`;
  if (!d) return <><Link to={back} className={styles.back}>← 기획전</Link><h1 className={styles.title}>기획전 고치기</h1>{error ? <p className={form.alert} role="alert">{errorText(error)}</p> : <Loading />}</>;
  return <View key={id} title="기획전 고치기" back={back} start={formOfExhibition(d)} saved={d} />;
}

function View({ title, back, start, saved }: { title: string; back: string; start: ExhibitionForm; saved?: Exhibition }) {
  const navigate = useNavigate();
  const [f, setF] = useState(start);
  const [ver, setVer] = useState(saved?.rowVersion ?? null);   // 고치기 시작한 때의 판
  const [open] = useState(() => !saved || actionOf(saved.actions, "EDIT").allowed);   // 고치던 중에 막히면 폼은 두고 저장 때 서버가 알린다
  const [uploading, setUploading] = useState(0);
  const { data: campaigns } = useQuery({ queryKey: ["displayCampaigns", "exhibitions"], queryFn: () => fetchCampaigns("exhibitions") });
  const put = (x: Partial<ExhibitionForm>) => setF((o) => ({ ...o, ...x }));
  const section = (key: string, x: Partial<SectionForm>) => setF((o) => ({ ...o, sections: o.sections.map((s) => (s.key === key ? { ...s, ...x } : s)) }));
  const busy = (n: 1 | -1) => setUploading((v) => v + n);
  const save = useDisplayAction(() => saveDisplay<Exhibition>("exhibitions", saved ? String(saved.exhibitionId) : null, inputOfExhibition(f, ver)),
    (r) => navigate(`/exhibitions/${r.exhibitionId}`, { state: { notice: r.status === "IN_REVIEW" ? "저장했습니다. 검수를 기다리며, 승인할 때까지 고객은 앞 내용을 봅니다." : "저장했습니다. 검수를 요청해야 고객에게 보일 수 있습니다." } }));
  if (!open) return <><Link to={back} className={styles.back}>← 기획전</Link><h1 className={styles.title}>{title}</h1><p className={form.notice}>지금 상태에서는 고칠 수 없거나 고칠 권한이 없습니다.</p></>;

  const changed = !!saved && saved.rowVersion !== ver;
  const missing = blanksOfExhibition(f);
  // 끝난 캠페인은 고를 목록에 없다. 이미 이어져 있으면 그대로 둘 수 있게 보인다
  const list = (campaigns ?? []).map((c): [string, string] => [String(c.campaignId), c.name]);
  if (f.campaignId && !list.some(([c]) => c === f.campaignId)) list.unshift([f.campaignId, `지금 캠페인 (번호 ${f.campaignId})`]);
  const text = (k: "name" | "displayName" | "maxDiscountRt" | "detailPriority", label: string, max: number, numeric = false) => (
    <label className={form.field}><span>{label}</span><input className={form.control} value={f[k]} maxLength={max} inputMode={numeric ? "decimal" : undefined} autoComplete="off" onChange={(e) => put({ [k]: e.target.value })} /></label>
  );
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (missing.length === 0 && uploading === 0 && !changed) save.mutate(undefined);
  };
  return (
    <>
      <Link to={back} className={styles.back}>← {saved ? `기획전 ${saved.exhibitionNo}` : "기획전 목록"}</Link>
      <h1 className={styles.title}>{title}</h1>
      {saved?.status === "PUBLISHED" && <p className={form.notice}>저장하면 바로 검수 대기가 됩니다. 승인할 때까지 고객은 지금 내용을 봅니다.</p>}
      {saved?.visible && <p className={form.small}>고객에게 보이는 동안에는 시작 시각을 바꿀 수 없습니다.</p>}
      <form className={sec.stack} onSubmit={submit}>
        <fieldset className={sec.section}>
          <legend>기본</legend>
          <div className={sec.row}>
            <SelectField label="유형" value={f.type} onChange={(v) => put({ type: v })} list={EXHIBITION_TYPE} disabled={!!saved} />
            <SelectField label="캠페인" value={f.campaignId} onChange={(v) => put({ campaignId: v })} list={list} empty="없음" />
          </div>
          <div className={sec.row}><div className={sec.wide}>{text("name", "관리 이름 (필수, 관리자만 봄)", 100)}</div><div className={sec.wide}>{text("displayName", "고객에게 보일 이름 (필수)", 50)}</div></div>
          <div className={styles.gapTop}><MemoField label="요약" value={f.summary} onChange={(v) => put({ summary: v })} maxLength={167} /></div>
          <div className={styles.gapTop}><MemoField label="혜택과 유의 사항" value={f.benefitNotice} onChange={(v) => put({ benefitNotice: v })} maxLength={667} /></div>
          <div className={sec.row}>{text("maxDiscountRt", "최대 할인율 문구 (%, 비우면 적지 않음)", 5, true)}</div>
          <p className={form.small}>승인할 때 서버가 지금 상품의 실제 할인율과 견줍니다. 실제보다 크면 승인되지 않습니다.</p>
        </fieldset>
        <fieldset className={sec.section}>
          <legend>보이는 때와 곳</legend>
          <div className={sec.row}>
            <label className={form.field}><span>시작 (필수)</span><input type="datetime-local" className={form.control} value={f.startAt} disabled={!!saved?.visible} onChange={(e) => put({ startAt: e.target.value })} /></label>
            <label className={form.field}><span>종료 (비우면 정하지 않음)</span><input type="datetime-local" className={form.control} value={f.endAt} onChange={(e) => put({ endAt: e.target.value })} /></label>
            <Channels name="보일 채널" value={f.channels} onChange={(channels) => put({ channels })} />
          </div>
          <div className={sec.row}>
            <label className={form.check}><input type="checkbox" checked={f.detailPage} onChange={(e) => put({ detailPage: e.target.checked })} />상품 상세에도 보임</label>
            {f.detailPage && text("detailPriority", "상품 상세에 보일 순서 (작을수록 앞)", 4, true)}
          </div>
        </fieldset>
        <fieldset className={sec.section}><legend>대표 이미지</legend><ImagePair name="대표" value={f} onChange={put} onBusy={busy} /></fieldset>
        <fieldset className={sec.section}>
          <legend>탭과 상품</legend>
          <div>
            {f.sections.map((s, n) => (
              <SectionEditor key={s.key} s={s} no={n + 1} count={f.sections.length} onBusy={busy} onChange={(x) => section(s.key, x)} onMove={(to) => put({ sections: moved(f.sections, n, to) })}
                onRemove={() => put({ sections: f.sections.filter((x) => x.key !== s.key) })} />
            ))}
          </div>
          <div className={styles.gapTop}><button type="button" className={styles.toolSmall} disabled={f.sections.length >= SECTION_MAX} onClick={() => put({ sections: [...f.sections, newSection()] })}>탭 더하기</button></div>
        </fieldset>
        <section className={sec.section} aria-label="저장">
          {missing.length > 0 && <p className={form.small}>비었거나 잘못 쓴 칸: {missing.join(", ")}</p>}
          {save.error && <p className={form.alert} role="alert">{errorText(save.error)}</p>}
          {changed && <MovedNotice to={back} onConfirm={() => setVer(saved.rowVersion)} />}
          <div className={styles.tools}>
            <Link to={back} className={styles.cancel}>그만두기</Link>
            <button type="submit" className={styles.ok} disabled={missing.length > 0 || uploading > 0 || changed || save.isPending}>{save.isPending ? "저장 중…" : uploading > 0 ? "이미지 올리는 중…" : "저장"}</button>
          </div>
        </section>
      </form>
    </>
  );
}
