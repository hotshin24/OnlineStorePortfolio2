"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { Field } from "@/components/ui/Field";
import { PhotoCropper, START_CROP } from "@/components/ui/PhotoCropper";
import form from "@/components/ui/Form.module.css";
import { shrinkPhoto, type Crop, type PhotoProblem } from "@/lib/photo";
import ai from "./Ai.module.css";
import styles from "./PhotoSearch.module.css";

export const PHOTO_PROBLEMS: Record<PhotoProblem, string> = {
  type: "We couldn't read that photo. Please use a JPEG, PNG or WebP photo.",
  size: "That photo is too large. Please use one under 10 MB.",
  broken: "We couldn't read that photo. Please use a JPEG, PNG or WebP photo.",
  small: "That area is too small. Please select a larger one.",
};

/**
 * 사진 자르기와 보내기 전 확인 (AI-252 A, AI-253 A). 동의는 사진마다, 고른 부분이 바뀌어도 새로 받는다.
 * 보내는 것은 잘라서 새로 그린 그림뿐이고 저장소, 주소, 로그에 넣지 않는다. 문구는 MONOWAVE가 저장하지 않는다는 것까지만 말한다: AI 업체의 보관은 확인하지 않았다.
 */
export function PhotoSearch({ file, onSend, onCancel }: { file: File; onSend: (question: string, image: string, url: string) => void; onCancel: () => void }) {
  const [src, setSrc] = useState<string>();
  const [crop, setCrop] = useState<Crop>(START_CROP);
  const [out, setOut] = useState<{ blob: Blob; url: string } | null>(null);
  const [problem, setProblem] = useState<PhotoProblem | null>(null);
  const [agreed, setAgreed] = useState(false);
  const [asked, setAsked] = useState(false);
  const [detail, setDetail] = useState("");
  const heading = useRef<HTMLHeadingElement>(null);
  const consent = useRef<HTMLInputElement>(null);
  const kept = useRef(false);

  useEffect(() => {
    const url = URL.createObjectURL(file);
    // eslint-disable-next-line react-hooks/set-state-in-effect -- 브라우저 메모리의 주소는 붙은 뒤에만 만들 수 있다
    setSrc(url);
    heading.current?.focus();
    return () => URL.revokeObjectURL(url);
  }, [file]);

  // 고른 부분을 실제로 잘라 "보낼 그림"을 보인다
  useEffect(() => {
    let alive = true, url: string | undefined;
    const timer = setTimeout(async () => {
      const r = await shrinkPhoto(file, crop);
      if (!alive) return;
      if ("problem" in r) return void (setProblem(r.problem), setOut(null));
      url = URL.createObjectURL(r.blob);
      setProblem(null);
      setOut({ blob: r.blob, url });
    }, 200);
    return () => {
      alive = false;
      clearTimeout(timer);
      if (url && !kept.current) URL.revokeObjectURL(url);
    };
  }, [file, crop]);

  async function send() {
    if (!out) return;
    if (!agreed) {
      setAsked(true);
      consent.current?.focus();
      return;
    }
    const { blob, url } = out;
    const bytes = new Uint8Array(await blob.arrayBuffer());
    let raw = "";
    for (let i = 0; i < bytes.length; i += 8192) raw += String.fromCharCode(...bytes.subarray(i, i + 8192));
    kept.current = true;   // 답 옆에 보일 그림: 지우는 일은 받은 쪽이 한다
    onSend(detail.trim() ? `Find items like this. ${detail.trim()}` : "Find items like this.", btoa(raw), url);
  }

  return (
    <section className={styles.photo} aria-labelledby="photo-h">
      <h3 id="photo-h" ref={heading} tabIndex={-1}>
        Choose one item to search
      </h3>
      {src && (
        <PhotoCropper
          src={src}
          onChange={(c) => {
            setCrop(c);
            setOut(null);
            setAgreed(false);
          }}
        />
      )}
      {out && (
        <figure className={styles.preview}>
          {/* eslint-disable-next-line @next/next/no-img-element -- 브라우저 메모리의 사진(blob:) */}
          <img src={out.url} alt="This is what will be sent" />
          <figcaption>Only this part will be sent.</figcaption>
        </figure>
      )}
      <Field label="Add a detail (optional)" value={detail} maxLength={200} onChange={(e) => setDetail(e.target.value)} hint="For example: under ₩1,000,000" />
      <label className={styles.check}>
        <input ref={consent} type="checkbox" required checked={agreed} disabled={!out} aria-describedby="photo-note" aria-invalid={(asked && !agreed) || undefined} onChange={(e) => setAgreed(e.target.checked)} />
        <span>I agree to send the selected area to our AI provider to find similar items. I left out faces and other people.</span>
      </label>
      {asked && !agreed && (
        <p className={form.alert} role="alert">
          Please check the box to send this photo.
        </p>
      )}
      <p id="photo-note" className={form.notice}>
        MONOWAVE doesn&apos;t store your photo. It leaves this page when you close this panel or reload. This is about MONOWAVE only, not our AI provider. <Link href="/privacy" className={ai.link}>Privacy notice</Link>
      </p>
      {problem && (
        <p className={form.alert} role="alert">
          {PHOTO_PROBLEMS[problem]}
        </p>
      )}
      <button type="button" className={ai.send} disabled={!out} onClick={() => void send()}>
        Send and find
      </button>
      <button type="button" className={ai.link} onClick={onCancel}>
        Cancel
      </button>
    </section>
  );
}
