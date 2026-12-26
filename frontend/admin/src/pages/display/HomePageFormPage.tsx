import { useState, type FormEvent } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { MemoField } from "../../components/ui/DialogParts";
import { Loading } from "../../components/ui/Loading";
import { HOME_SECTION } from "../../config/codes";
import { actionOf } from "../../lib/actionView";
import { fetchDisplay, moved, saveDisplay } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { formOfHome, inputOfHome, newHomeSection, wrongOfHome, type HomeForm, type HomePage } from "../../lib/homePages";
import { useSafeAction } from "../../lib/useSafeAction";
import { LeaveGuard, MovedNotice } from "./DisplayParts";
import { HomeSectionEditor } from "./HomeSectionEditor";
import { ImageField } from "./ImagePair";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Display.module.css";

const SECTION_MAX = 30;   // 서버의 상한
const keyOf = (f: HomeForm) => JSON.stringify(inputOfHome(f, null));

// 메인 화면의 판 고치기 (22번, 태그 트리 17의 2장). 작성 상태에서만. 저장은 언제나 임시저장이다
export function HomePageFormPage() {
  const { id = "" } = useParams();
  const { data: d, error } = useQuery({ queryKey: ["display", "home-pages", id], queryFn: () => fetchDisplay<HomePage>("home-pages", id) });
  if (!d) return <><Link to={`/home-pages/${id}`} className={styles.back}>← 메인 화면</Link><h1 className={styles.title}>판 고치기</h1>{error ? <p className={form.alert} role="alert">{errorText(error)}</p> : <Loading />}</>;
  return <View key={id} saved={d} />;
}

function View({ saved }: { saved: HomePage }) {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const [notice, setNotice] = useState((useLocation().state as { notice?: string } | null)?.notice ?? "");
  const [f, setF] = useState(() => formOfHome(saved));
  const [ver, setVer] = useState(saved.rowVersion);
  const [kept, setKept] = useState(() => keyOf(formOfHome(saved)));
  const [open] = useState(() => actionOf(saved.actions, "EDIT").allowed);
  const [uploading, setUploading] = useState(0);
  const id = String(saved.pageId), back = `/home-pages/${id}`;
  const change = (fn: (o: HomeForm) => HomeForm) => { setNotice(""); setF(fn); };
  const put = (x: Partial<HomeForm>) => change((o) => ({ ...o, ...x }));
  const busy = (n: 1 | -1) => setUploading((v) => v + n);
  const now = keyOf(f), dirty = now !== kept;
  const save = useSafeAction(["display", "displays"], async (close: boolean) => { const sent = now; return { close, r: await saveDisplay<HomePage>("home-pages", id, inputOfHome(f, ver)), sent }; }, ({ close, r, sent }) => {
    const text = "임시저장했습니다. 다른 관리자가 승인해야 고객에게 보입니다.";
    qc.setQueryData(["display", "home-pages", id], r);
    setKept(sent);
    setVer(r.rowVersion);
    setNotice(text);
    if (close) navigate(back, { state: { notice: text, saved: true } });
  });
  if (!open) return <><Link to={back} className={styles.back}>← {saved.name}</Link><h1 className={styles.title}>판 고치기</h1><p className={form.notice}>작성 중인 판만 고칠 수 있습니다. 승인한 판은 베껴서 새 판을 만드세요.</p></>;
  const changed = saved.rowVersion !== ver;
  const wrong = wrongOfHome(f);
  const ok = wrong.length === 0 && uploading === 0 && !changed && !save.isPending;
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (ok) save.mutate(((e.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null)?.value === "close");
  };
  return (
    <>
      <Link to={back} className={styles.back}>← {saved.name}</Link>
      <h1 className={styles.title}>판 고치기</h1>
      <form className={sec.stack} onSubmit={submit}>
        <fieldset className={sec.section}>
          <legend>기본</legend>
          <div className={sec.row}>
            <label className={`${form.field} ${sec.wide}`}><span>판 이름 (필수, 고객에게 안 보임)</span><input className={form.control} value={f.name} maxLength={100} autoComplete="off" onChange={(e) => put({ name: e.target.value })} /></label>
            <label className={form.field}><span>시작</span><input type="datetime-local" className={form.control} value={f.startAt} onChange={(e) => put({ startAt: e.target.value })} /></label>
            <label className={form.field}><span>종료 (비우면 정하지 않음)</span><input type="datetime-local" className={form.control} value={f.endAt} onChange={(e) => put({ endAt: e.target.value })} /></label>
          </div>
          <div className={styles.gapTop}><MemoField label="바꾼 내용과 까닭 (승인하는 사람이 봄)" value={f.changeReason} onChange={(changeReason) => put({ changeReason })} maxLength={167} /></div>
        </fieldset>
        <fieldset className={sec.section}>
          <legend>검색과 공유</legend>
          <label className={form.field}><span>검색 제목 (비우면 앱에 정해 둔 것)</span><input className={form.control} value={f.metaTitle} maxLength={100} autoComplete="off" onChange={(e) => put({ metaTitle: e.target.value })} /></label>
          <div className={styles.gapTop}><MemoField label="검색 설명" value={f.metaDescription} onChange={(metaDescription) => put({ metaDescription })} maxLength={200} /></div>
          <div className={styles.gapTop}><ImageField kind="home-pages" label="공유 사진" path={f.shareImage} onPath={(shareImage) => put({ shareImage })} onBusy={busy} /></div>
        </fieldset>
        <fieldset className={sec.section}>
          <legend>구역</legend>
          <div>
            <p className={form.small}>위에 있는 구역부터 고객에게 보입니다. 사진에 글을 넣지 마세요. 작은 화면과 화면 읽기 프로그램에서 읽을 수 없습니다.</p>
            {f.sections.length === 0 && <p className={styles.muted}>구역이 없습니다.</p>}
            <ol className={own.blocks}>{f.sections.map((s, n) => (
              <HomeSectionEditor key={s.key} s={s} no={n} count={f.sections.length} onBusy={busy}
                onChange={(x) => change((o) => ({ ...o, sections: o.sections.map((y) => (y.key === s.key ? { ...y, ...x } : y)) }))}
                onMove={(to) => change((o) => ({ ...o, sections: moved(o.sections, o.sections.findIndex((y) => y.key === s.key), to) }))}
                onRemove={() => change((o) => ({ ...o, sections: o.sections.filter((y) => y.key !== s.key) }))} />
            ))}</ol>
            <div className={own.moves}>{HOME_SECTION.map(([c, n]) => <button key={c} type="button" className={styles.toolSmall} disabled={f.sections.length >= SECTION_MAX} onClick={() => change((o) => ({ ...o, sections: [...o.sections, newHomeSection(c)] }))}>{n} 더하기</button>)}</div>
            {f.sections.length >= SECTION_MAX && <p className={form.small}>구역은 {SECTION_MAX}개까지입니다.</p>}
          </div>
        </fieldset>
        <section className={sec.section} aria-label="저장">
          <p className={form.small}>저장한 뒤 판의 상세에서 미리 볼 수 있습니다. 시작 시각과 바꾼 까닭, 빈 구역은 검수를 요청할 때 알려 줍니다.</p>
          {wrong.length > 0 && <p className={form.small}>저장하기 전에 고칠 것: {wrong.join(", ")}</p>}
          {save.error && <p className={form.alert} role="alert">{errorText(save.error)}</p>}
          {changed && <MovedNotice to={back} onConfirm={() => setVer(saved.rowVersion)} />}
          <p className={form.small} role="status">{notice || (dirty ? "저장하지 않은 내용이 있습니다." : "")}</p>
          <div className={styles.tools}>
            <Link to={back} className={styles.cancel}>그만두기</Link>
            <button type="submit" className={styles.toolSmall} disabled={!ok}>{save.isPending ? "저장 중…" : uploading > 0 ? "사진 올리는 중…" : "임시저장"}</button>
            <button type="submit" className={styles.ok} disabled={!ok} value="close">저장하고 닫기</button>
          </div>
        </section>
      </form>
      <LeaveGuard dirty={dirty} />
    </>
  );
}
