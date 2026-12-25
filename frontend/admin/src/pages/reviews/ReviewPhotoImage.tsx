import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { useAccessReason } from "../../lib/accessReason";
import { fetchPhoto, photoView, publicPhotoSrc, type ReviewDetail, type ReviewPhoto } from "../../lib/reviews";
import form from "../../components/ui/Form.module.css";

/** 상품평 사진 한 장 (22번). 고객에게도 보이는 사진은 공개 주소로, 가린 사진은 열람 사유와 함께 읽는다. 가린 것은 닫으면 버려 다시 볼 때마다 기록이 남는다 */
export function ReviewPhotoImage({ d, p, alt, className }: { d: ReviewDetail; p: ReviewPhoto; alt: string; className?: string }) {
  const reason = useAccessReason();
  const open = photoView(d, p) === "open";
  const [tries, setTries] = useState(0);
  const [broken, setBroken] = useState(false);
  const { data, error, refetch } = useQuery({ queryKey: ["reviewPhoto", d.reviewId, p.mediaId, reason?.code, reason?.desc], queryFn: () => fetchPhoto(d.reviewId, p.mediaId, reason!), enabled: !open && !!reason, staleTime: Infinity, gcTime: 0, retry: false });
  const again = () => {
    setBroken(false);
    setTries((x) => x + 1);
    if (!open) void refetch();
  };
  if (open ? broken : error && !data)
    // 작은 그림은 단추 안에 있어 글만 보인다. 크게 볼 때 다시 시도한다
    return alt === "" ? <span className={form.small}>불러오지 못함</span> : <p className={form.alert} role="alert">사진을 불러오지 못했습니다. <button type="button" className={form.textLink} onClick={again}>다시 시도</button></p>;
  if (!open && !data) return <span className={form.small}>사진을 읽는 중…</span>;
  return <img key={tries} className={className} src={open ? publicPhotoSrc(d.reviewId, p.mediaId) : data} alt={alt} width={p.width} height={p.height} loading={alt === "" ? "lazy" : undefined} onError={() => setBroken(true)} />;
}
