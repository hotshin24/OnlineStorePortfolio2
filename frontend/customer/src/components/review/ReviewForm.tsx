"use client";

import Image from "next/image";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { mediaSrc } from "@/config/site";
import { fileProblem, shrinkPhoto, WHOLE } from "@/lib/photo";
import {
  DETAILS, FITS, HEIGHT, getMyReview, getWritable, photoErrorText, postReview, reviewErrorText, updateReview,
  type DetailRatings, type Fit, type FormRules, type MyReview, type ReviewError,
} from "@/lib/reviews";
import { day } from "@/lib/day";
import { useAccount } from "@/components/account/AccountShell";
import { useSession } from "@/components/layout/session";
import { useShell } from "@/components/layout/ShellProvider";
import { ChoiceChips } from "@/components/ui/ChoiceChips";
import { ConfirmDialog } from "@/components/ui/ConfirmDialog";
import { Field } from "@/components/ui/Field";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import { Loading } from "@/components/ui/Loading";
import { PhotoPicker } from "@/components/ui/PhotoPicker";
import { RatingInput } from "@/components/ui/RatingInput";
import form from "@/components/ui/Form.module.css";
import account from "@/components/account/Account.module.css";
import { useOwnPhotos } from "./OwnPhoto";
import styles from "./Reviews.module.css";

// 상품평 쓰기·고치기 (R2, IM-1351 A·1353 A). 사진은 JPG·PNG 다섯 장까지, 한 장씩 새 JPEG로 줄여 보낸다(긴 쪽 2,000).
// 쓴 글과 고른 사진은 저장에 실패해도 화면에 그대로 둔다. 안전 검사(형식·크기·위치 정보)는 서버가 다시 한다.

const PHOTO_SIZE = { w: 2000, h: 2000 };
const LIST = "/account/reviews";

type Item = { orderNo: string; orderItemNo: string; productName: string; colorName: string; sizeName: string; imageUrl?: string | null; until: string | null };
type Added = { key: string; url: string; blob: Blob; marketingUse: boolean; error?: string };

/** 쓰기: 주문 상품 하나 */
export function NewReview({ orderNo, orderItemNo }: { orderNo: string; orderItemNo: string }) {
  const [state, setState] = useState<{ item: Item; rules: FormRules } | "none" | "error" | null>(null);
  const [tries, setTries] = useState(0);
  useEffect(() => {
    let on = true;
    getWritable({ orderNo, orderItemNo })
      .then((p) => {
        if (!on) return;
        const w = p.items.find((i) => i.orderNo === orderNo && i.orderItemNo === orderItemNo);
        setState(w ? { item: { ...w, until: w.writableUntil }, rules: { ...w, limits: p.limits } } : "none");
      })
      .catch(() => on && setState("error"));
    return () => {
      on = false;
    };
  }, [orderNo, orderItemNo, tries]);
  if (state === null) return <Loading />;
  if (state === "error") return <Failed onRetry={() => (setState(null), setTries(tries + 1))} />;
  if (state === "none")
    return (
      <>
        <Title text="Write a Review" />
        <p className={form.notice} role="status">
          <strong>You can&apos;t review this item now</strong>
          You may have already reviewed it, the review period may have ended, or it was returned or canceled. <Link href={LIST}>My Reviews</Link>
        </p>
      </>
    );
  return <Editor item={state.item} rules={state.rules} />;
}

/** 고치기 */
export function EditReview({ reviewId }: { reviewId: string }) {
  const [r, setR] = useState<MyReview | null>(null);
  const [failed, setFailed] = useState<ReviewError | null>(null);
  const [tries, setTries] = useState(0);
  useEffect(() => {
    let on = true;
    getMyReview(reviewId)
      .then((v) => on && (setR(v), setFailed(null)))
      .catch((e) => on && setFailed(e));
    return () => {
      on = false;
    };
  }, [reviewId, tries]);
  if (failed)
    return failed.status === 404 ? (
      <>
        <Title text="Edit Review" />
        <p className={form.alert} role="alert">
          {reviewErrorText({ status: 404, code: "REVIEW_NOT_FOUND" })}
        </p>
      </>
    ) : (
      <Failed onRetry={() => (setFailed(null), setTries(tries + 1))} />
    );
  if (!r) return <Loading />;
  if (!r.editable || !r.limits)
    return (
      <>
        <Title text="Edit Review" />
        <p className={form.notice} role="status">
          <strong>This review can&apos;t be edited</strong>
          Hidden reviews and reviews past the review period can&apos;t be edited. You can still delete it in <Link href={LIST + "?tab=reviewed"}>My Reviews</Link>.
        </p>
      </>
    );
  return (
    <Editor
      key={r.rowVersion}
      item={{ ...r, until: r.editableUntil }}
      rules={{ limits: r.limits, sizeFeedbackRequired: r.sizeFeedbackRequired ?? r.sizeFeedback !== null, detailRatingItems: r.detailRatingItems, bodyInfoOptions: r.bodyInfoOptions }}
      review={r}
      onReload={() => (setR(null), setTries(tries + 1))}
    />
  );
}

function Title({ text }: { text: string }) {
  return (
    <>
      <Link href={LIST} className={account.back}>
        Back
      </Link>
      <h1 className={account.title}>
        <strong>My Reviews</strong>
        <span>{text}</span>
      </h1>
    </>
  );
}

function Failed({ onRetry }: { onRetry: () => void }) {
  return (
    <p className={form.alert} role="alert">
      This page couldn&apos;t be loaded.{" "}
      <button type="button" className={form.textLink} onClick={onRetry}>
        Try again
      </button>
    </p>
  );
}

function Editor({ item, rules, review, onReload }: { item: Item; rules: FormRules; review?: MyReview; onReload?: () => void }) {
  const router = useRouter();
  const session = useSession();
  const { openAuth } = useShell();
  const { me } = useAccount();
  const { limits } = rules;
  const formRef = useRef<HTMLFormElement>(null);
  const [rating, setRating] = useState(review?.rating ?? 0);
  const [fit, setFit] = useState<Fit | null>(review?.sizeFeedback ?? null);
  const [details, setDetails] = useState<DetailRatings>(review?.detailRatings ?? {});
  const [body, setBody] = useState(review?.body ?? "");
  const [height, setHeight] = useState(review?.bodyInfo?.heightCm ? String(review.bodyInfo.heightCm) : "");
  const [size, setSize] = useState(review?.bodyInfo?.usualSize ?? "");
  const [showBody, setShowBody] = useState(review?.bodyInfo?.public ?? false);
  const [consent, setConsent] = useState(false);
  const asksBody = !!rules.bodyInfoOptions;
  const usualSizes = rules.bodyInfoOptions?.usualSizes ?? [];
  const bodyGiven = !!height.trim() || !!size;
  // 체형 정보에 동의한 적이 없는 회원만, 키나 사이즈를 적었을 때 묻는다 (상품평-화면-2 A)
  const asksConsent = bodyGiven && !!rules.bodyInfoOptions?.consentNeeded;
  const [removed, setRemoved] = useState<number[]>([]);
  const [added, setAdded] = useState<Added[]>([]);
  const [picking, setPicking] = useState(false);
  const [photoError, setPhotoError] = useState<string | null>(null);
  const [errors, setErrors] = useState<{ rating?: string; fit?: string; body?: string; height?: string; consent?: string }>({});
  const [failed, setFailed] = useState<ReviewError | null>(null);
  const [busy, setBusy] = useState(false);
  const [leave, setLeave] = useState<string | null>(null);

  const saved = review?.photos ?? [];
  const urls = useOwnPhotos(review?.reviewId ?? 0, saved.map((p) => p.mediaId));
  const keep = saved.filter((p) => !removed.includes(p.mediaId)).map((p) => p.mediaId);
  const room = limits.photoMax - keep.length - added.length;
  const dirty =
    rating !== (review?.rating ?? 0) ||
    fit !== (review?.sizeFeedback ?? null) ||
    body !== (review?.body ?? "") ||
    height !== (review?.bodyInfo?.heightCm ? String(review.bodyInfo.heightCm) : "") ||
    size !== (review?.bodyInfo?.usualSize ?? "") ||
    (bodyGiven && showBody !== (review?.bodyInfo?.public ?? false)) ||
    removed.length > 0 ||
    added.length > 0 ||
    JSON.stringify(details) !== JSON.stringify(review?.detailRatings ?? {});

  // 미리 보기 주소는 화면을 떠날 때 지운다
  const made = useRef<string[]>([]);
  useEffect(() => {
    const list = made.current;
    return () => list.forEach((u) => URL.revokeObjectURL(u));
  }, []);

  // 쓴 내용이 있는데 다른 쪽으로 가려 하면 묻는다 (사이트 안의 링크, 탭 닫기). 브라우저의 뒤로 단추는 막지 못한다
  useEffect(() => {
    if (!dirty || busy) return;
    const unload = (e: BeforeUnloadEvent) => e.preventDefault();
    const click = (e: MouseEvent) => {
      const a = (e.target as Element).closest?.("a[href]") as HTMLAnchorElement | null;
      if (!a || a.target === "_blank" || a.origin !== location.origin || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || a.getAttribute("href")!.startsWith("#")) return;
      e.preventDefault();
      e.stopPropagation();
      setLeave(a.pathname + a.search + a.hash);
    };
    window.addEventListener("beforeunload", unload);
    document.addEventListener("click", click, true);
    return () => {
      window.removeEventListener("beforeunload", unload);
      document.removeEventListener("click", click, true);
    };
  }, [dirty, busy]);

  async function add(files: File[]) {
    setPhotoError(null);
    const fits = files.slice(0, Math.max(0, room));
    let problem = files.length > fits.length ? photoErrorText("TOO_MANY", limits.photoMax) : null;
    setPicking(true);
    // 한 장씩 차례로: 휴대폰에서 큰 사진 여러 장을 한꺼번에 펼치면 메모리가 모자란다
    for (const f of fits) {
      const made1 = await prepare(f);
      if (typeof made1 === "string") {
        problem = made1;
        continue;
      }
      const url = URL.createObjectURL(made1);
      made.current.push(url);
      setAdded((a) => [...a, { key: crypto.randomUUID(), url, blob: made1, marketingUse: false }]);
    }
    setPhotoError(problem);
    setPicking(false);
  }

  /** 줄인 사진, 또는 고객 문구. 상품평은 JPG·PNG만 받는다 (공용 줄이기는 WebP도 받음) */
  async function prepare(f: File): Promise<Blob | string> {
    if (!limits.photoTypes.includes(f.type)) return photoErrorText("TYPE");
    if (f.size > limits.photoMaxBytes || fileProblem(f) === "size") return photoErrorText("TOO_LARGE");
    const r = await shrinkPhoto(f, WHOLE, PHOTO_SIZE);
    return "blob" in r ? r.blob : r.problem === "size" ? photoErrorText("TOO_LARGE") : r.problem === "small" ? "This photo is too small." : photoErrorText();
  }

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (busy || picking) return;
    const text = body.trim();
    const bad = {
      rating: rating ? undefined : "Choose a rating.",
      fit: rules.sizeFeedbackRequired && !fit ? "Choose how it fits." : undefined,
      body: text.length < limits.bodyMin ? `Write at least ${limits.bodyMin} characters.` : undefined,
      height: height.trim() && !(/^[0-9]{3}$/.test(height.trim()) && +height >= HEIGHT.min && +height <= HEIGHT.max) ? `Enter a height from ${HEIGHT.min} to ${HEIGHT.max} cm, or leave it blank.` : undefined,
      consent: asksConsent && !consent ? "Check this to save your height and size, or remove them." : undefined,
    };
    setErrors(bad);
    setFailed(null);
    const first = bad.rating ? 'input[name="rating"]' : bad.fit ? 'input[name="fit"]' : bad.body ? "textarea" : bad.height ? 'input[name="height"]' : bad.consent ? 'input[name="body-consent"]' : null;
    if (first) {
      const el = formRef.current?.querySelector<HTMLElement>(first);
      el?.closest("details")?.setAttribute("open", ""); // 접힌 칸은 초점을 받지 못한다
      return el?.focus();
    }
    if (added.reduce((n, p) => n + p.blob.size, 0) + 1024 * 1024 > limits.requestMaxBytes) return setFailed({ status: 413 });
    setBusy(true);
    setAdded((a) => a.map((p) => ({ ...p, error: undefined })));
    const draft = { rating, sizeFeedback: rules.sizeFeedbackRequired ? fit : null, body: text, detailRatings: details,
      ...(asksBody ? { bodyInfo: bodyGiven ? { heightCm: height.trim() ? Number(height) : null, usualSize: size || null, public: showBody, ...(asksConsent ? { consent } : {}) } : null } : {}) };
    try {
      const r = review ? await updateReview(review, draft, keep, added) : await postReview(item.orderNo, item.orderItemNo, draft, added);
      // 전화번호·계좌번호·웹 주소가 있으면 저장은 되고 숨겨진 채로 온다 (PM-116 A)
      router.push(`${LIST}?tab=reviewed&saved=${r.status === "HIDDEN" ? "hidden" : review ? "updated" : "posted"}`);
    } catch (e) {
      const err = e as ReviewError;
      if (err.code === "REVIEW_PHOTO_INVALID" && err.photoIndex != null && added[err.photoIndex])
        setAdded((a) => a.map((p, i) => (i === err.photoIndex ? { ...p, error: photoErrorText(err.reason, limits.photoMax) } : p)));
      setBusy(false);
      // 쓸 수 없는 말은 글 칸 바로 아래에 알린다. 쓴 글과 사진은 그대로다 (PM-419 A)
      if (err.code === "REVIEW_BLOCKED_WORD") {
        setErrors({ body: reviewErrorText(err) });
        return formRef.current?.querySelector("textarea")?.focus();
      }
      setFailed(err);
    }
  }

  const left = limits.bodyMax - body.length;
  const asks = (rules.detailRatingItems ?? []).filter((k) => DETAILS[k]);

  return (
    <>
      <Title text={review ? "Edit Review" : "Write a Review"} />
      <form ref={formRef} className={styles.form} noValidate onSubmit={submit}>
        <div className={styles.item}>
          <div className={styles.thumb}>{item.imageUrl && <Image src={mediaSrc(item.imageUrl)!} alt="" fill sizes="80px" />}</div>
          <div>
            <p className={styles.name}>{item.productName}</p>
            <p className={styles.sub}>
              {item.colorName} / {item.sizeName}
            </p>
            {item.until && <p className={styles.sub}>You can write or edit this review until {day(item.until)}.</p>}
          </div>
        </div>

        <RatingInput name="rating" legend="Overall rating (required)" value={rating} onChange={setRating} error={errors.rating} />
        {rules.sizeFeedbackRequired && <ChoiceChips name="fit" legend="How does it fit? (required)" options={FITS} value={fit} onChange={(v) => setFit(v as Fit)} error={errors.fit} />}
        {asks.length > 0 && (
          <fieldset className={`${form.fieldset} ${styles.more}`}>
            <legend className={form.legend}>Tell us more about it (optional)</legend>
            {asks.map((k) => (
              <ChoiceChips
                key={k}
                name={`detail-${k}`}
                legend={DETAILS[k].label}
                options={DETAILS[k].options}
                value={details[k] ?? null}
                onChange={(v) => setDetails((d) => ({ ...d, [k]: v }))}
                onClear={() => setDetails((d) => Object.fromEntries(Object.entries(d).filter(([x]) => x !== k)))}
              />
            ))}
          </fieldset>
        )}

        <div>
          <label className={styles.label} htmlFor="review-body">
            Your review (required)
          </label>
          <textarea
            id="review-body"
            className={account.textarea}
            maxLength={limits.bodyMax}
            value={body}
            onChange={(e) => setBody(e.target.value)}
            aria-invalid={errors.body ? true : undefined}
            aria-describedby={`${errors.body ? "review-body-err " : ""}review-body-hint`}
          />
          {errors.body && (
            <p id="review-body-err" className={styles.error} role="alert">
              {errors.body}
            </p>
          )}
          <p id="review-body-hint" className={styles.sub}>
            At least {limits.bodyMin} characters. Reviews with phone numbers, account numbers or links are hidden.
          </p>
          <p className={styles.sub} role={left <= 50 ? "status" : undefined}>
            {body.length.toLocaleString("en-US")} / {limits.bodyMax.toLocaleString("en-US")}
          </p>
        </div>

        {asksBody && (
          <details className={styles.bodyInfo} open={review?.bodyInfo || errors.height || errors.consent ? true : undefined}>
            <summary>Add your height{usualSizes.length > 0 && " and usual size"} (optional)</summary>
            <p className={styles.sub}>This helps other shoppers judge the fit. You can post your review without it.</p>
            <Field label="Height in cm (optional)" name="height" inputMode="numeric" autoComplete="off" maxLength={3} value={height} error={errors.height} onChange={(e) => setHeight(e.target.value)} />
            {usualSizes.length > 0 && <ListboxSelect size="form" label="Usual size (optional)" options={[{ value: "", label: "Not selected" }, ...usualSizes.map((s) => ({ value: s, label: s }))]} value={size} onChange={setSize} />}
            {bodyGiven && (
              <fieldset className={form.fieldset}>
                <legend className={form.legend}>Who can see this?</legend>
                <label className={form.check}>
                  <input type="radio" name="body-public" checked={showBody} onChange={() => setShowBody(true)} />
                  <span>Show with my review</span>
                </label>
                <label className={form.check}>
                  <input type="radio" name="body-public" checked={!showBody} onChange={() => setShowBody(false)} />
                  <span>Only MONOWAVE</span>
                </label>
                <button type="button" className={form.textLink} onClick={() => (setHeight(""), setSize(""), setShowBody(false), setConsent(false))}>
                  Remove my height{usualSizes.length > 0 && " and size"}
                </button>
              </fieldset>
            )}
            {asksConsent && (
              <div className={styles.consent}>
                <label className={form.check}>
                  <input type="checkbox" name="body-consent" checked={consent} aria-invalid={!!errors.consent} aria-describedby={errors.consent ? "body-consent-error" : undefined} onChange={(e) => setConsent(e.target.checked)} />
                  <span>I agree to MONOWAVE collecting my body information (height and size). You can withdraw this in My Profile at any time.</span>
                </label>
                {errors.consent && (
                  <p id="body-consent-error" className={styles.error} role="alert">
                    {errors.consent}
                  </p>
                )}
              </div>
            )}
          </details>
        )}

        <PhotoPicker
          legend={`Photos (optional, up to ${limits.photoMax})`}
          max={limits.photoMax}
          accept={limits.photoTypes.join(",")}
          busy={picking}
          error={photoError}
          photos={[
            ...saved.map((p) => ({ key: `m${p.mediaId}`, url: urls[p.mediaId] ?? null, removed: removed.includes(p.mediaId) })),
            ...added,
          ]}
          onAdd={add}
          onRemove={(key) => (key.startsWith("m") && saved.some((p) => `m${p.mediaId}` === key) ? setRemoved((r) => [...r, Number(key.slice(1))]) : setAdded((a) => a.filter((p) => p.key !== key)))}
          onUndo={(key) => setRemoved((r) => r.filter((id) => `m${id}` !== key))}
          hint={saved.length > 0 ? <p>Photos you remove disappear from your review when you save.</p> : undefined}
        >
          {(p) => {
            const a = added.find((x) => x.key === p.key);
            return (
              a && (
                <label className={form.check}>
                  <input type="checkbox" checked={a.marketingUse} onChange={(e) => setAdded((l) => l.map((x) => (x.key === p.key ? { ...x, marketingUse: e.target.checked } : x)))} />
                  <span>MONOWAVE may use this photo in product pages, editorials and social media. (optional)</span>
                </label>
              )
            );
          }}
        </PhotoPicker>

        {me && !me.nickname && (
          <p className={styles.sub}>
            Your review will be shown as &ldquo;MONOWAVE member&rdquo;. <Link href="/account/edit">Set a nickname</Link> to show it instead.
          </p>
        )}

        {failed && (
          <p className={form.alert} role="alert">
            {reviewErrorText(failed, added.length > 0)}{" "}
            {failed.status === 401 && (
              <button type="button" className={form.textLink} onClick={() => openAuth("login")}>
                Sign in
              </button>
            )}
            {failed.code === "ROW_VERSION_CONFLICT" && onReload && (
              <button type="button" className={form.textLink} onClick={onReload}>
                Load the latest version
              </button>
            )}
            {failed.code === "REVIEW_ALREADY_WRITTEN" && <Link href={`${LIST}?tab=reviewed`}>My Reviews</Link>}
          </p>
        )}
        <button type="submit" className={account.btnDarkFull} disabled={busy || picking || session.status !== "signedIn"}>
          {busy ? (review ? "Saving…" : "Posting…") : review ? "Save changes" : "Post review"}
        </button>
        <p className={styles.sub}>
          Your review will be public. Read our{" "}
          <Link href="/review-policy" target="_blank">
            Review Policy
          </Link>
          .
        </p>
      </form>
      <ConfirmDialog open={leave !== null} title={review ? "Leave without saving?" : "Leave without posting?"} confirmLabel="Leave" cancelLabel="Stay" onConfirm={() => (setLeave(null), router.push(leave!))} onClose={() => setLeave(null)}>
        <p>What you wrote and the photos you added will be lost.</p>
      </ConfirmDialog>
    </>
  );
}
