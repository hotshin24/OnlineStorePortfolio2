"use client";

import { useId, useRef, useState, type KeyboardEvent, type PointerEvent } from "react";
import type { Crop } from "@/lib/photo";
import styles from "./PhotoCropper.module.css";

export const START_CROP: Crop = { x: 0.1, y: 0.1, w: 0.8, h: 0.8 };
const MIN = 0.05;
const fit = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));

/** 사진에서 한 부분 고르기 (새 공용). 끌거나 화살표로 옮기고 크기를 바꾼다. 값은 0~1 비율이고 START_CROP에서 시작한다 */
export function PhotoCropper({ src, onChange }: { src: string; onChange: (c: Crop) => void }) {
  const id = useId();
  const box = useRef<HTMLDivElement>(null);
  const drag = useRef<{ kind: "move" | "size"; x: number; y: number; from: Crop } | null>(null);
  const [crop, setCrop] = useState(START_CROP);
  const [photo, setPhoto] = useState<{ w: number; h: number } | null>(null);

  function to(kind: "move" | "size", from: Crop, dx: number, dy: number, done: boolean) {
    const c = kind === "move" ? { ...from, x: fit(from.x + dx, 0, 1 - from.w), y: fit(from.y + dy, 0, 1 - from.h) } : { ...from, w: fit(from.w + dx, MIN, 1 - from.x), h: fit(from.h + dy, MIN, 1 - from.y) };
    setCrop(c);
    if (done) onChange(c);
  }
  function moved(e: PointerEvent, done: boolean) {
    const d = drag.current, r = box.current?.getBoundingClientRect();
    if (!d || !r?.width || !r.height) return;
    to(d.kind, d.from, (e.clientX - d.x) / r.width, (e.clientY - d.y) / r.height, done);
    if (done) drag.current = null;
  }
  function onKey(e: KeyboardEvent, kind: "move" | "size") {
    const step = e.shiftKey ? 1 : 10, r = box.current?.getBoundingClientRect();
    const [dx, dy] = { ArrowLeft: [-step, 0], ArrowRight: [step, 0], ArrowUp: [0, -step], ArrowDown: [0, step] }[e.key] ?? [0, 0];
    if ((!dx && !dy) || !r?.width) return;
    e.preventDefault();
    to(kind, crop, dx / r.width, dy / r.height, true);
  }
  const handle = (kind: "move" | "size", name: string) => (
    <button
      type="button" className={kind === "move" ? styles.move : styles.size} aria-label={name}
      onKeyDown={(e) => onKey(e, kind)}
      onPointerDown={(e) => {
        e.currentTarget.setPointerCapture(e.pointerId);
        drag.current = { kind, x: e.clientX, y: e.clientY, from: crop };
      }}
      onPointerMove={(e) => moved(e, false)}
      onPointerUp={(e) => moved(e, true)}
      onPointerCancel={(e) => moved(e, true)}
    />
  );
  return (
    <div className={styles.cropper}>
      <div ref={box} className={styles.box}>
        {/* eslint-disable-next-line @next/next/no-img-element -- 브라우저 메모리의 사진(blob:) */}
        <img
          src={src} alt="Your photo" draggable={false}
          onLoad={(e) => setPhoto({ w: e.currentTarget.naturalWidth, h: e.currentTarget.naturalHeight })}
        />
        <div className={styles.area} role="group" aria-label="Selected area" aria-describedby={`${id}-help`} style={{ left: `${crop.x * 100}%`, top: `${crop.y * 100}%`, width: `${crop.w * 100}%`, height: `${crop.h * 100}%` }}>
          {handle("move", "Move area")}
          {handle("size", "Resize area")}
        </div>
      </div>
      <p id={`${id}-help`}>Only the selected area is used. Drag it, or use the arrow keys, to cover one item.</p>
      <p role="status">{photo && `Selected area: ${Math.round(crop.w * photo.w)} by ${Math.round(crop.h * photo.h)}`}</p>
    </div>
  );
}
