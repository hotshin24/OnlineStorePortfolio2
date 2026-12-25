import { mediaSrc } from "@/config/site";
import type { Exhibition } from "@/lib/displayTypes";

// PC와 모바일의 이미지를 768px에서 바꾼다. 서버는 둘을 함께 넣거나 함께 비운다. 이름이 옆에 글로 있는 자리는 alt를 비운다
export function DisplayImage({ image, alt = "", eager = false }: { image: Pick<Exhibition, "pcImageUrl" | "mobileImageUrl">; alt?: string; eager?: boolean }) {
  const src = mediaSrc(image.mobileImageUrl ?? image.pcImageUrl);
  if (!src) return null;
  return (
    <picture>
      {image.pcImageUrl && <source media="(min-width: 768px)" srcSet={mediaSrc(image.pcImageUrl)} />}
      {/* eslint-disable-next-line @next/next/no-img-element -- 화면 폭마다 다른 그림이라 next/image로는 하나만 그릴 수 없다 */}
      <img src={src} alt={alt} loading={eager ? undefined : "lazy"} fetchPriority={eager ? "high" : undefined} />
    </picture>
  );
}
