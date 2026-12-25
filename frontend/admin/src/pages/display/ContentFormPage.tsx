import { useEffect, useState, type FormEvent } from "react";
import { Link, useBlocker, useLocation, useNavigate, useParams } from "react-router";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { Loading } from "../../components/ui/Loading";
import { CONTENT_TYPE } from "../../config/codes";
import { actionOf } from "../../lib/actionView";
import { blocksOf, emptyContent, formOfContent, inputOfContent, wrongOfContent, type Content, type ContentForm } from "../../lib/contents";
import { fetchCampaigns, fetchDisplay, saveDisplay } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { useSafeAction } from "../../lib/useSafeAction";
import { BlockEditor } from "./BlockEditor";
import { ContentPreview } from "./ContentPreview";
import { MovedNotice } from "./DisplayParts";
import { ImageField } from "./ImagePair";
import { Channels } from "./SectionEditor";
import form from "../../components/ui/Form.module.css";
import sec from "../../components/ui/FormSections.module.css";
import styles from "../../components/ui/Page.module.css";

// 매거진·룩북 쓰기 (22번, 태그 트리 11 2-3). 저장은 언제나 임시저장이고, 모자란 칸은 서버가 검수를 요청할 때 본다.
export function ContentNewPage() {
  const [start] = useState(emptyContent);
  return <View start={start} />;
}

export function ContentEditPage() {
  const { id = "" } = useParams();
  const { data: d, error } = useQuery({ queryKey: ["display", "display-contents", id], queryFn: () => fetchDisplay<Content>("display-contents", id) });
  if (!d) return <><Link to={`/contents/${id}`} className={styles.back}>← 매거진·룩북</Link><h1 className={styles.title}>고쳐 쓰기</h1>{error ? <p className={form.alert} role="alert">{errorText(error)}</p> : <Loading />}</>;
  return <View key={id} start={formOfContent(d)} saved={d} />;
}

const keyOf = (f: ContentForm) => JSON.stringify(inputOfContent(f, null));

function View({ start, saved }: { start: ContentForm; saved?: Content }) {
  const navigate = useNavigate();
  const qc = useQueryClient();
  const passed = (useLocation().state as { notice?: string } | null)?.notice ?? "";
  const [notice, setNotice] = useState(passed);
  const [f, setF] = useState(start);
  const [ver, setVer] = useState(saved?.rowVersion ?? null);
  const [kept, setKept] = useState(() => keyOf(start));   // 마지막으로 저장한 내용. 달라졌으면 떠나기 전에 묻는다
  const [open] = useState(() => !saved || actionOf(saved.actions, "EDIT").allowed);
  const [uploading, setUploading] = useState(0);
  const [preview, setPreview] = useState(false);
  const { data: campaigns } = useQuery({ queryKey: ["displayCampaigns", "display-contents"], queryFn: () => fetchCampaigns("display-contents") });
  const back = saved ? `/contents/${saved.contentId}` : "/contents";
  const put = (x: Partial<ContentForm>) => { setNotice(""); setF((o) => ({ ...o, ...x })); };
  const busy = (n: 1 | -1) => setUploading((v) => v + n);
  const now = keyOf(f), dirty = now !== kept;
  const save = useSafeAction(["display", "displays", "displayVersions"], async (close: boolean) => { const sent = now; return { close, r: await saveDisplay<Content>("display-contents", saved ? String(saved.contentId) : null, inputOfContent(f, ver)), sent }; }, ({ close, r, sent }) => {
    const text = r.visible ? "임시저장했습니다. 고객은 앞에 승인한 내용을 계속 봅니다." : "임시저장했습니다. 고객에게는 보이지 않습니다.";
    qc.setQueryData(["display", "display-contents", String(r.contentId)], r);
    setKept(sent);
    setVer(r.rowVersion);
    setNotice(text);
    if (close) navigate(`/contents/${r.contentId}`, { state: { notice: text, saved: true } });
    else if (!saved) navigate(`/contents/${r.contentId}/edit`, { replace: true, state: { notice: text, saved: true } });
  });
  // 쓰던 글을 두고 떠날 때 한 번 묻는다. 저장한 뒤의 이동은 묻지 않는다
  const blocker = useBlocker(({ currentLocation, nextLocation }) => dirty && currentLocation.pathname !== nextLocation.pathname && !(nextLocation.state as { saved?: boolean } | null)?.saved);
  useEffect(() => {
    if (!dirty) return;
    const ask = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener("beforeunload", ask);
    return () => window.removeEventListener("beforeunload", ask);
  }, [dirty]);
  if (!open) return <><Link to={back} className={styles.back}>← 매거진·룩북</Link><h1 className={styles.title}>고쳐 쓰기</h1><p className={form.notice}>지금 상태에서는 고칠 수 없거나 고칠 권한이 없습니다.</p></>;

  const changed = !!saved && saved.rowVersion !== ver;
  const wrong = wrongOfContent(f);
  const look = f.type === "LOOK";
  const list = (campaigns ?? []).map((c): [string, string] => [String(c.campaignId), c.name]);
  if (f.campaignId && !list.some(([c]) => c === f.campaignId)) list.unshift([f.campaignId, `지금 캠페인 (번호 ${f.campaignId})`]);
  const ok = wrong.length === 0 && uploading === 0 && !changed && !save.isPending;
  const lock = !saved && save.isPending;   // 처음 저장하면 고치는 쪽으로 옮겨 가므로, 그사이 쓴 글을 잃지 않게 잠근다
  const submit = (e: FormEvent) => {
    e.preventDefault();
    // 어느 단추로 저장했는지. Enter로 보내면 임시저장이다
    if (ok) save.mutate(((e.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null)?.value === "close");
  };
  return (
    <>
      <Link to={back} className={styles.back}>← {saved ? saved.contentNo : "매거진·룩북 목록"}</Link>
      <h1 className={styles.title}>{saved ? "고쳐 쓰기" : "새로 쓰기"}</h1>
      {saved?.visible && <p className={form.notice}>고객에게 보이는 글입니다. 저장해도 다른 관리자가 승인할 때까지 고객은 앞에 승인한 내용을 봅니다.</p>}
      <form className={sec.stack} onSubmit={submit}>
        <fieldset className={sec.section} disabled={lock}>
          <legend>기본</legend>
          <div className={sec.row}>
            <SelectField label="종류" value={f.type} onChange={(v) => put({ type: v })} list={CONTENT_TYPE} disabled={!!saved} />
            <SelectField label="캠페인" value={f.campaignId} onChange={(v) => put({ campaignId: v })} list={list} empty="없음" />
            <label className={`${form.field} ${sec.wide}`}><span>제목 (필수)</span><input className={form.control} value={f.title} maxLength={100} autoComplete="off" onChange={(e) => put({ title: e.target.value })} /></label>
          </div>
          <div className={styles.gapTop}><MemoField label="요약" value={f.summary} onChange={(v) => put({ summary: v })} maxLength={167} /></div>
          <div className={styles.gapTop}><ImageField kind="display-contents" label="목록 사진" path={f.thumbnail} onPath={(thumbnail) => put({ thumbnail })} onBusy={busy} /></div>
          <label className={form.field}><span>목록 사진 설명 (보지 못하는 고객에게 읽어 줌)</span><input className={form.control} value={f.thumbnailAlt} maxLength={167} autoComplete="off" onChange={(e) => put({ thumbnailAlt: e.target.value })} /></label>
          <p className={form.small}>JPG나 PNG, 10MB까지. 사진에 글을 넣지 마세요. 작은 화면과 화면 읽기 프로그램에서 읽을 수 없습니다.</p>
        </fieldset>
        <fieldset className={sec.section} disabled={lock}>
          <legend>게시</legend>
          <div className={sec.row}>
            <label className={form.field}><span>시작</span><input type="datetime-local" className={form.control} value={f.startAt} disabled={!!saved?.visible} onChange={(e) => put({ startAt: e.target.value })} /></label>
            <label className={form.field}><span>종료 (비우면 정하지 않음)</span><input type="datetime-local" className={form.control} value={f.endAt} onChange={(e) => put({ endAt: e.target.value })} /></label>
            <Channels name="보일 채널" value={f.channels} onChange={(channels) => put({ channels })} />
          </div>
          {saved?.visible && <p className={form.small}>고객에게 보이는 동안에는 시작 시각을 바꿀 수 없습니다.</p>}
        </fieldset>
        <fieldset className={sec.section} disabled={lock}>
          <legend>사진 사용과 광고 표시</legend>
          <div className={sec.row}><label className={form.field}><span>사진을 쓸 수 있는 마지막 날 (모델이나 촬영 계약)</span><input type="date" className={form.control} value={f.usageUntil} onChange={(e) => put({ usageUntil: e.target.value })} /></label></div>
          <div className={styles.gapTop}><MemoField label="사용 조건" value={f.usageCondition} onChange={(v) => put({ usageCondition: v })} maxLength={334} /></div>
          <div className={sec.row}>
            <label className={form.check}><input type="checkbox" checked={f.sponsored} onChange={(e) => put({ sponsored: e.target.checked })} />출연자나 작성자에게 돈이나 상품을 주었음</label>
            {f.sponsored && <label className={form.field}><span>고객에게 보일 표시 문구 (예: 광고)</span><input className={form.control} value={f.sponsorText} maxLength={50} autoComplete="off" onChange={(e) => put({ sponsorText: e.target.value })} /></label>}
          </div>
        </fieldset>
        <fieldset className={sec.section} disabled={lock}>
          <legend>본문</legend>
          <div>
            {look && <p className={form.small}>코디는 사진 한 장과 그 속의 상품입니다.{f.blocks.length > blocksOf(f).length && " 다른 덩이는 저장하지 않습니다. 종류를 되돌리면 다시 보입니다."}</p>}
            <BlockEditor look={look} blocks={blocksOf(f)} onBusy={busy} onChange={(fn) => { setNotice(""); setF((o) => { const shown = blocksOf(o), next = fn(shown); return { ...o, blocks: o.type === "LOOK" ? [...next, ...o.blocks.filter((b) => !shown.includes(b))] : next }; }); }} />
          </div>
        </fieldset>
        <details className={styles.card} open={preview} onToggle={(e) => setPreview(e.currentTarget.open)}>
          <summary>미리 보기 (저장하지 않은 내용까지)</summary>
          {preview && <ContentPreview title={f.title} summary={f.summary} sponsorText={f.sponsored ? f.sponsorText : ""} blocks={blocksOf(f)} />}
        </details>
        <section className={sec.section} aria-label="저장">
          <p className={form.small}>임시저장은 빈 칸이 있어도 됩니다. 검수를 요청할 때 모자란 칸을 알려 줍니다.</p>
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
      {blocker.state === "blocked" && (
        <FormDialog id="content-leave" title="저장하지 않고 나갈까요" okText="저장하지 않고 나가기" ok busy={false} error={null} onClose={() => blocker.reset()} onSubmit={() => blocker.proceed()}>
          <p className={styles.lead}>저장하지 않은 내용은 사라집니다. 취소하고 임시저장할 수 있습니다.</p>
        </FormDialog>
      )}
    </>
  );
}
