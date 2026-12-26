import { ExternalMediaPanel } from "./ExternalMediaPanel";
import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { useStyleRefresh } from "../../lib/useStyleRefresh";
import {
  approveMedia, byMe, columnCodes, deleteMedia, mediaSrc, rejectMedia, resumeMedia, stopMedia, toLocal, updateMedia, uploadMedia, type ColorRow,
  type MediaMeta, type StyleOptions,
} from "../../lib/products";
import type { Row } from "../../lib/orders";
import { label } from "../../config/codes";
import { dateTime } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Products.module.css";

// 관리자 08 이미지·영상 (설계 관리자_상품_화면.pdf ⑧, 구현 IM-197 A~IM-200 A, 화면 IM-612 A·IM-613 A).
// 컬러별 묶음(공통 → 컬러 순) 카드 격자. 검수 대기만 체크 상자와 [선택 통과]. 통과·반려는 올린 사람이 아닌 승인 권한자 (IM-198 A, 최종 판단은 서버).
const FORM = "media-dialog-form";

type Open =
  | { k: "upload"; replaces?: Row }
  | { k: "info"; media: Row }
  | { k: "reject"; media: Row }
  | { k: "stop"; media: Row }
  | { k: "delete"; media: Row }
  | null;

const num = (v: string): number | null => (v.trim() === "" ? null : Number(v));

export function MediaPanel({ options: o, styleId, colors, media, canWrite, canApprove, me, onDone }: {
  options: StyleOptions | undefined; styleId: number; colors: ColorRow[]; media: Row[]; canWrite: boolean; canApprove: boolean;
  me: number | undefined; onDone: (text: string) => void;
}) {
  const refresh = useStyleRefresh();
  const [open, setOpen] = useState<Open>(null);
  const [picked, setPicked] = useState<number[]>([]);
  const types = columnCodes(o, "PRD_STYLE_MEDIA.MEDIA_TYPE_CD");
  const reviews = columnCodes(o, "PRD_STYLE_MEDIA.FILE_REVIEW_STATUS_CD");
  const pendingIds = media.filter((x) => x.FILE_REVIEW_STATUS_CD === "PENDING" && !byMe(x.CREATED_BY_TYPE_CD, x.CREATED_BY, me)).map((x) => Number(x.STYLE_MEDIA_ID));
  const approve = useMutation({
    mutationFn: () => approveMedia(picked),
    onSuccess: () => (refresh(), setPicked([]), onDone(`${picked.length}장을 검수 통과했습니다. 고객 화면 표시 내용이 바뀌었으면 새 표시 버전이 만들어집니다.`)),
    onError: refresh,
  });
  const resume = useMutation({ mutationFn: (id: number) => resumeMedia(id), onSuccess: () => (refresh(), onDone("다시 쓰도록 했습니다.")), onError: refresh });
  const groups: { key: string; title: string; rows: Row[] }[] = [
    { key: "common", title: "공통 (컬러 없음)", rows: media.filter((x) => !x.STYLE_COLOR_ID) },
    ...colors.map((c) => ({ key: String(c.STYLE_COLOR_ID), title: `${c.COLOR_CD} ${c.COLOR_DISPLAY_NM}`, rows: media.filter((x) => String(x.STYLE_COLOR_ID) === String(c.STYLE_COLOR_ID)) })),
  ].filter((g) => g.rows.length > 0);
  const sort = (a: Row, b: Row) => Number(a.SORT_SN ?? 0) - Number(b.SORT_SN ?? 0) || Number(a.STYLE_MEDIA_ID) - Number(b.STYLE_MEDIA_ID);
  const done = (text: string) => (setOpen(null), onDone(text));

  return (
    <section className={styles.block} aria-labelledby="sec-media">
      <div className={styles.countRow}>
        <h2 id="sec-media">
          이미지·영상 {media.length}개 <span className={styles.muted}>검수 대기 {media.filter((x) => x.FILE_REVIEW_STATUS_CD === "PENDING").length}</span>
        </h2>
        <div className={styles.rowTools}>
          {canApprove && pendingIds.length > 0 && (
            <>
              <button type="button" className={form.textLink} onClick={() => setPicked(picked.length === pendingIds.length ? [] : pendingIds)}>
                {picked.length === pendingIds.length ? "선택 풀기" : "검수 대기 모두 고르기"}
              </button>
              <button type="button" className={styles.toolSmall} disabled={picked.length === 0 || approve.isPending} onClick={() => approve.mutate()}>
                선택 통과 ({picked.length})
              </button>
            </>
          )}
          {canWrite && (
            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "upload" })}>
              올리기
            </button>
          )}
        </div>
      </div>
      {approve.error && (
        <p className={form.alert} role="alert">
          {errorText(approve.error)}
        </p>
      )}
      {media.length === 0 && <p className={form.small}>아직 이미지·영상이 없습니다. 올린 파일은 검수를 통과해야 고객 화면에 나옵니다.</p>}
      {groups.map((g) => (
        <div key={g.key} className={own.mediaGroup}>
          <h3 className={own.groupTitle}>{g.title}</h3>
          <ul className={own.mediaGrid}>
            {[...g.rows].sort(sort).map((x) => {
              const id = Number(x.STYLE_MEDIA_ID);
              const pending = x.FILE_REVIEW_STATUS_CD === "PENDING";
              const mine = byMe(x.CREATED_BY_TYPE_CD, x.CREATED_BY, me);
              const stopped = !!x.USAGE_STOPPED_AT;
              return (
                <li key={id} className={own.mediaCard}>
                  {x.MEDIA_KIND_CD === "VIDEO" ? (
                    <video className={own.mediaThumb} src={mediaSrc(x.MEDIA_URL)} muted preload="metadata" aria-label={String(x.MEDIA_TITLE_NM ?? "")} />
                  ) : (
                    <img className={own.mediaThumb} src={mediaSrc(x.MEDIA_URL)} alt={String(x.ALTERNATIVE_TEXT_CN ?? x.MEDIA_TITLE_NM ?? "")} loading="lazy" />
                  )}
                  <div className={own.mediaBody}>
                    <div>
                      <span className={pending ? table.badgeStrong : table.badge}>{label(reviews, x.FILE_REVIEW_STATUS_CD)}</span>
                      {stopped && <span className={table.badgeStrong}>사용 중지</span>}
                      {x.REPLACED_STYLE_MEDIA_ID && <span className={table.badge}>교체본 (#{x.REPLACED_STYLE_MEDIA_ID})</span>}
                    </div>
                    <p className={own.mediaTitle}>{String(x.MEDIA_TITLE_NM ?? "-")}</p>
                    <p className={styles.muted}>
                      {x.MEDIA_TYPE_CD ? label(types, x.MEDIA_TYPE_CD) : "광고·SNS 전용"} · 순서 {String(x.SORT_SN ?? "-")} · #{id}
                    </p>
                    {x.FILE_REVIEW_FAILURE_REASON_CN && <p className={styles.muted}>반려: {String(x.FILE_REVIEW_FAILURE_REASON_CN)}</p>}
                    {pending && canApprove && !mine && (
                      <label className={form.check}>
                        <input type="checkbox" checked={picked.includes(id)} onChange={(e) => setPicked(e.target.checked ? [...picked, id] : picked.filter((p) => p !== id))} />
                        통과할 것으로 고르기
                      </label>
                    )}
                    {pending && mine && <p className={styles.muted}>올린 사람은 검수할 수 없습니다</p>}
                    <div className={styles.rowTools}>
                      {pending && canApprove && !mine && (
                        <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "reject", media: x })}>
                          반려
                        </button>
                      )}
                      {canWrite && (
                        <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "info", media: x })}>
                          정보 편집
                        </button>
                      )}
                      {canWrite && x.FILE_REVIEW_STATUS_CD === "PASSED" && !stopped && (
                        <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "stop", media: x })}>
                          사용 중지
                        </button>
                      )}
                      {canWrite && stopped && (
                        <button type="button" className={styles.toolSmall} disabled={resume.isPending} onClick={() => resume.mutate(id)}>
                          재개
                        </button>
                      )}
                      {canWrite && !pending && (
                        <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "upload", replaces: x })}>
                          교체본 올리기
                        </button>
                      )}
                      {canWrite && (
                        <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "delete", media: x })}>
                          삭제
                        </button>
                      )}
                    </div>
                  </div>
                </li>
              );
            })}
          </ul>
        </div>
      ))}
      {resume.error && (
        <p className={form.alert} role="alert">
          {errorText(resume.error)}
        </p>
      )}
      <ExternalMediaPanel styleId={styleId} canWrite={canWrite} />
      {open?.k === "upload" && <UploadDialog options={o} styleId={styleId} colors={colors} replaces={open.replaces} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "info" && <InfoDialog options={o} media={open.media} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "reject" && <ReasonDialog title="미디어 반려" media={open.media} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "stop" && <StopDialog options={o} media={open.media} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "delete" && <DeleteMediaDialog media={open.media} onClose={() => setOpen(null)} onDone={done} />}
    </section>
  );
}

type Close = { onClose: () => void; onDone: (text: string) => void };

function Problem({ error, text }: { error?: unknown; text?: string | null }) {
  const t = error ? errorText(error) : text;
  return t ? (
    <p className={form.alert} role="alert">
      {t}
    </p>
  ) : null;
}

function Input({ label: l, value, onChange, type = "text", placeholder }: { label: string; value: string; onChange: (v: string) => void; type?: string; placeholder?: string }) {
  return (
    <label className={form.field}>
      <span>{l}</span>
      <input type={type} className={form.control} value={value} onChange={(e) => onChange(e.target.value)} placeholder={placeholder} />
    </label>
  );
}

/** 올리기 (IM-612 A): 기본 칸 + "더 보기". 교체본이면 컬러·배치 유형·채널을 옛 파일에서 가져옴 */
function UploadDialog({ options: o, styleId, colors, replaces: r, onClose, onDone }: Close & {
  options: StyleOptions | undefined; styleId: number; colors: ColorRow[]; replaces?: Row;
}) {
  const refresh = useStyleRefresh();
  const [file, setFile] = useState<File | null>(null);
  const [color, setColor] = useState(String(r?.STYLE_COLOR_ID ?? ""));
  const [title, setTitle] = useState(r ? `${String(r.MEDIA_TITLE_NM ?? "")} 교체본` : "");
  const [type, setType] = useState(String(r?.MEDIA_TYPE_CD ?? ""));
  const [channel, setChannel] = useState(String(r?.MALL_DISPLAY_CHANNEL_CD ?? ""));
  const [alt, setAlt] = useState(String(r?.ALTERNATIVE_TEXT_CN ?? ""));
  const [sort, setSort] = useState(String(r?.SORT_SN ?? ""));
  const [seconds, setSeconds] = useState("");
  const [more, setMore] = useState(false);
  const [captured, setCaptured] = useState("");
  const [from, setFrom] = useState("");
  const [until, setUntil] = useState("");
  const [rights, setRights] = useState("");
  const [source, setSource] = useState("");
  const [derivative, setDerivative] = useState("");
  const [fps, setFps] = useState("");
  const [audio, setAudio] = useState(false);
  const [fx, setFx] = useState("");
  const [fy, setFy] = useState("");
  const video = !!file && file.type.startsWith("video/");
  const meta = (): MediaMeta => ({
    styleColorId: color === "" ? null : Number(color), mediaTitleNm: title.trim(), mediaTypeCd: type || null, mallDisplayChannelCd: type ? channel || null : null,
    alternativeTextCn: alt.trim() || null, sortSn: num(sort), capturedAt: captured || null, usageValidFromAt: from || null, usageValidToAt: until || null,
    usageRightsNoteCn: rights.trim() || null, sourceStyleMediaId: num(source), derivativeTypeCd: source ? derivative || null : null,
    replacedStyleMediaId: r ? Number(r.STYLE_MEDIA_ID) : null, videoDurationSecondVal: video ? num(seconds) : null, videoFramePerSecondVal: video ? num(fps) : null,
    videoHasAudioYn: video ? (audio ? "Y" : "N") : null, focalXRatioVal: num(fx), focalYRatioVal: num(fy),
  });
  const m = useMutation({
    mutationFn: () => uploadMedia(styleId, file!, meta()),
    onSuccess: () => (refresh(), onDone("올렸습니다. 올린 사람이 아닌 승인 권한자가 검수를 통과시키면 고객 화면에 나옵니다.")),
    onError: refresh,
  });
  let problem: string | null = null;
  if (type === "SWATCH" && color === "") problem = "컬러칩은 컬러를 골라야 합니다.";
  else if (video && type !== "" && type !== "VIDEO_GALLERY") problem = "영상은 상세 영상 자리에만 놓습니다.";
  else if (!video && file && type === "VIDEO_GALLERY") problem = "상세 영상 자리에는 영상만 놓습니다.";
  else if (video && seconds === "") problem = "영상은 재생 시간이 필요합니다.";
  else if (source !== "" && derivative === "") problem = "편집 원천을 적으면 편집 유형도 고릅니다.";
  const ok = !!file && title.trim() !== "" && !problem;
  return (
    <Dialog title={r ? `교체본 올리기 (#${r.STYLE_MEDIA_ID})` : "이미지·영상 올리기"} open wide onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={ok} okText="올리기" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} text={problem} />
        {r && <p className={form.notice}>교체본이 검수를 통과하면 옛 파일(#{String(r.STYLE_MEDIA_ID)})은 쓰지 않게 되고, 보존 기간 뒤 지워집니다.</p>}
        <label className={form.field}>
          <span>파일 (이미지 20MB·영상 200MB까지, JPG·PNG·WebP·GIF·MP4 등)</span>
          <input type="file" className={form.control} accept="image/*,video/*" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
        </label>
        <div className={styles.pair}>
          <SelectField label="컬러" value={color} onChange={setColor} list={colors.map((c) => [String(c.STYLE_COLOR_ID), `${c.COLOR_CD} ${c.COLOR_DISPLAY_NM}`] as const)} empty="공통 (컬러 없음)" />
          <Input label="관리 제목 (필수)" value={title} onChange={setTitle} placeholder="예: 네이비 착용 정면" />
          <SelectField label="쇼핑몰 배치 유형" value={type} onChange={setType} list={columnCodes(o, "PRD_STYLE_MEDIA.MEDIA_TYPE_CD")} empty="없음 (광고·SNS 전용)" />
          {type !== "" && (
            <SelectField label="쇼핑몰 노출 채널" value={channel} onChange={setChannel} list={columnCodes(o, "PRD_STYLE_MEDIA.MALL_DISPLAY_CHANNEL_CD")} empty="모든 채널" />
          )}
          <Input label="대체 텍스트" value={alt} onChange={setAlt} placeholder="화면 낭독기가 읽는 설명" />
          <Input label="정렬 순서" value={sort} onChange={(v) => setSort(v.replace(/[^0-9]/g, ""))} />
          {video && <Input label="재생 시간 (초, 필수)" value={seconds} onChange={(v) => setSeconds(v.replace(/[^0-9]/g, ""))} />}
        </div>
        <button type="button" className={form.textLink} onClick={() => setMore(!more)} aria-expanded={more}>
          {more ? "더 보기 접기" : "더 보기 (촬영 일시, 사용 허용 기간, 권리 메모, 편집 원천, 크롭 기준점, 영상 정보)"}
        </button>
        {more && (
          <div className={styles.pair}>
            <Input label="촬영 일시" type="datetime-local" value={captured} onChange={setCaptured} />
            <span />
            <Input label="사용 허용 시작" type="datetime-local" value={from} onChange={setFrom} />
            <Input label="사용 허용 끝" type="datetime-local" value={until} onChange={setUntil} />
            <Input label="편집 원천 미디어 번호" value={source} onChange={(v) => setSource(v.replace(/[^0-9]/g, ""))} placeholder="예: 7084" />
            <SelectField label="편집 유형" value={derivative} onChange={setDerivative} list={columnCodes(o, "PRD_STYLE_MEDIA.DERIVATIVE_TYPE_CD")} empty="없음" />
            <Input label="크롭 기준 가로 (0~1)" value={fx} onChange={setFx} placeholder="0.5" />
            <Input label="크롭 기준 세로 (0~1)" value={fy} onChange={setFy} placeholder="0.3" />
            {video && <Input label="초당 프레임" value={fps} onChange={setFps} placeholder="30" />}
            {video && (
              <label className={form.check}>
                <input type="checkbox" checked={audio} onChange={(e) => setAudio(e.target.checked)} />
                소리 있음
              </label>
            )}
          </div>
        )}
        {more && <MemoField label="사용 권리 메모" value={rights} onChange={setRights} maxLength={334} />}
      </form>
    </Dialog>
  );
}

/** 정보 편집 (서버가 고칠 수 있는 칸, PC-171 A) */
function InfoDialog({ options: o, media: x, onClose, onDone }: Close & { options: StyleOptions | undefined; media: Row }) {
  const refresh = useStyleRefresh();
  const [title, setTitle] = useState(String(x.MEDIA_TITLE_NM ?? ""));
  const [channel, setChannel] = useState(String(x.MALL_DISPLAY_CHANNEL_CD ?? ""));
  const [alt, setAlt] = useState(String(x.ALTERNATIVE_TEXT_CN ?? ""));
  const [sort, setSort] = useState(String(x.SORT_SN ?? ""));
  const [from, setFrom] = useState(toLocal(x.USAGE_VALID_FROM_AT));
  const [until, setUntil] = useState(toLocal(x.USAGE_VALID_TO_AT));
  const [rights, setRights] = useState(String(x.USAGE_RIGHTS_NOTE_CN ?? ""));
  const [fx, setFx] = useState(String(x.FOCAL_X_RATIO_VAL ?? ""));
  const [fy, setFy] = useState(String(x.FOCAL_Y_RATIO_VAL ?? ""));
  const m = useMutation({
    mutationFn: () =>
      updateMedia(Number(x.STYLE_MEDIA_ID), {
        mediaTitleNm: title.trim(), mallDisplayChannelCd: x.MEDIA_TYPE_CD ? channel || null : null, alternativeTextCn: alt.trim() || null, sortSn: num(sort),
        usageValidFromAt: from || null, usageValidToAt: until || null, usageRightsNoteCn: rights.trim() || null, focalXRatioVal: num(fx), focalYRatioVal: num(fy),
      }),
    onSuccess: () => (refresh(), onDone("미디어 정보를 저장했습니다.")),
    onError: refresh,
  });
  return (
    <Dialog title={`미디어 정보 #${x.STYLE_MEDIA_ID}`} open wide onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={title.trim() !== ""} okText="저장" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} />
        <p className={form.small}>파일과 배치 유형은 바꿀 수 없습니다. 바꾸려면 교체본을 올립니다. 올린 일시 {dateTime(x.CREATED_AT)}</p>
        <div className={styles.pair}>
          <Input label="관리 제목" value={title} onChange={setTitle} />
          {!!x.MEDIA_TYPE_CD && (
            <SelectField label="쇼핑몰 노출 채널" value={channel} onChange={setChannel} list={columnCodes(o, "PRD_STYLE_MEDIA.MALL_DISPLAY_CHANNEL_CD")} empty="모든 채널" />
          )}
          <Input label="대체 텍스트" value={alt} onChange={setAlt} />
          <Input label="정렬 순서" value={sort} onChange={(v) => setSort(v.replace(/[^0-9]/g, ""))} />
          <Input label="사용 허용 시작" type="datetime-local" value={from} onChange={setFrom} />
          <Input label="사용 허용 끝" type="datetime-local" value={until} onChange={setUntil} />
          <Input label="크롭 기준 가로 (0~1)" value={fx} onChange={setFx} />
          <Input label="크롭 기준 세로 (0~1)" value={fy} onChange={setFy} />
        </div>
        <MemoField label="사용 권리 메모" value={rights} onChange={setRights} maxLength={334} />
      </form>
    </Dialog>
  );
}

function ReasonDialog({ title, media: x, onClose, onDone }: Close & { title: string; media: Row }) {
  const refresh = useStyleRefresh();
  const [reason, setReason] = useState("");
  const m = useMutation({
    mutationFn: () => rejectMedia(Number(x.STYLE_MEDIA_ID), reason.trim()),
    onSuccess: () => (refresh(), onDone("반려했습니다. 올린 사람이 고쳐 교체본을 올립니다.")),
    onError: refresh,
  });
  return (
    <Dialog title={title} open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={reason.trim() !== ""} okText="반려" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} />
        <p className={styles.lead}>
          #{String(x.STYLE_MEDIA_ID)} {String(x.MEDIA_TITLE_NM ?? "")}
        </p>
        <MemoField label="반려 사유 (필수)" value={reason} onChange={setReason} maxLength={334} />
      </form>
    </Dialog>
  );
}

function StopDialog({ options: o, media: x, onClose, onDone }: Close & { options: StyleOptions | undefined; media: Row }) {
  const refresh = useStyleRefresh();
  const reasons = columnCodes(o, "PRD_STYLE_MEDIA.USAGE_STOP_REASON_CD");
  const [reason, setReason] = useState(reasons[0]?.[0] ?? "");
  const m = useMutation({
    mutationFn: () => stopMedia(Number(x.STYLE_MEDIA_ID), reason),
    onSuccess: () => (refresh(), onDone("사용 중지했습니다. 고객 화면과 광고에서 빠지고, 재개하면 다시 씁니다.")),
    onError: refresh,
  });
  return (
    <Dialog title="미디어 사용 중지" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok={reason !== ""} okText="사용 중지" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} />
        <p className={styles.lead}>
          #{String(x.STYLE_MEDIA_ID)} {String(x.MEDIA_TITLE_NM ?? "")}
        </p>
        <SelectField label="중지 사유" value={reason} onChange={setReason} list={reasons} />
      </form>
    </Dialog>
  );
}

function DeleteMediaDialog({ media: x, onClose, onDone }: Close & { media: Row }) {
  const refresh = useStyleRefresh();
  const m = useMutation({
    mutationFn: () => deleteMedia(Number(x.STYLE_MEDIA_ID)),
    onSuccess: () => (refresh(), onDone("삭제했습니다. 고객에게 보였던 파일은 표시 기록 보존 기간까지 남습니다.")),
    onError: refresh,
  });
  return (
    <Dialog title="미디어 삭제" open onClose={onClose} actions={<DialogActions formId={FORM} busy={m.isPending} ok okText="삭제" onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <Problem error={m.error} />
        <p className={styles.lead}>
          #{String(x.STYLE_MEDIA_ID)} {String(x.MEDIA_TITLE_NM ?? "")}을(를) 삭제합니다. 다시 쓰지 않을 파일만 지우고, 잠시 내릴 때는 사용 중지를 쓰세요.
        </p>
      </form>
    </Dialog>
  );
}
