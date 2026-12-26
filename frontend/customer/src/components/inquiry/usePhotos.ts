import { useEffect, useRef, useState } from "react";
import { fileProblem, shrinkPhoto, WHOLE } from "@/lib/photo";
import { photoErrorText } from "@/lib/reviews";

// 문의에 붙일 사진: JPG·PNG를 한 장씩 새 JPEG로 줄인다(위치 정보도 빠짐). 안전 검사는 서버가 다시 한다.
type Added = { key: string; url: string; blob: Blob; error?: string };
const TYPES = ["image/jpeg", "image/png"];
export const PHOTO_ACCEPT = TYPES.join(",");

export function usePhotos(max: number, maxBytes: number) {
  const [photos, setPhotos] = useState<Added[]>([]);
  const [picking, setPicking] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const made = useRef<string[]>([]);
  useEffect(() => {
    const list = made.current;
    return () => list.forEach((u) => URL.revokeObjectURL(u));
  }, []);

  async function prepare(f: File): Promise<Blob | string> {
    if (!TYPES.includes(f.type)) return photoErrorText("TYPE");
    if (f.size > maxBytes || fileProblem(f) === "size") return photoErrorText("TOO_LARGE");
    const r = await shrinkPhoto(f, WHOLE, { w: 2000, h: 2000 });
    return "blob" in r ? r.blob : r.problem === "size" ? photoErrorText("TOO_LARGE") : r.problem === "small" ? "This photo is too small." : photoErrorText();
  }

  return {
    photos,
    picking,
    error,
    blobs: photos.map((p) => p.blob),
    bytes: photos.reduce((n, p) => n + p.blob.size, 0),
    add: async (files: File[]) => {
      const fits = files.slice(0, Math.max(0, max - photos.length));
      let problem = files.length > fits.length ? photoErrorText("TOO_MANY", max) : null;
      setPicking(true);
      for (const f of fits) {   // 한 장씩: 휴대폰에서 여러 장을 한꺼번에 펼치면 메모리가 모자란다
        const r = await prepare(f);
        if (typeof r === "string") {
          problem = r;
          continue;
        }
        const url = URL.createObjectURL(r);
        made.current.push(url);
        setPhotos((a) => [...a, { key: crypto.randomUUID(), url, blob: r }]);
      }
      setError(problem);
      setPicking(false);
    },
    remove: (key: string) => (setError(null), setPhotos((a) => a.filter((p) => p.key !== key))),
    /** 서버가 거절한 사진 옆에 까닭을 적는다. index가 없으면 앞의 표시를 지운다 */
    mark: (index?: number, reason?: string) => setPhotos((a) => a.map((p, i) => ({ ...p, error: i === index ? photoErrorText(reason, max) : undefined }))),
    clear: () => setPhotos([]),
  };
}
