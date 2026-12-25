// 관리자가 주소를 글로 적는 사진 (브랜드 로고, 컬러 견본). 밖의 주소면 그리지 않고 글로만 보인다:
// 그 쪽을 여는 것만으로 관리자의 브라우저가 다른 회사 서버에 접속하지 않게 (대기-51 A)
export function OwnImage({ url, alt, className }: { url: unknown; alt: string; className?: string }) {
  const u = String(url);
  const outside = /^\s*[a-z][a-z0-9+.-]*:/i.test(u) || /^\s*[\\/]{2}/.test(u);
  return outside ? <span>{u}</span> : <img src={u} alt={alt} className={className} />;
}
