
// 우편번호 찾기 (구현 IM-491 A, 관리자 앱은 고객 앱 frontend/customer/src/lib/postcode.ts와 같은 코드, 관리자 02 배송지 변경): 카카오(다음) 우편번호 서비스. 키 없이 쓰는 무료 스크립트를 처음 열 때 한 번 불러온다.
// 스크립트 주소는 카카오 안내대로 t1.kakaocdn.net (옛 t1.daumcdn.net은 2026-12 말 종료). 고른 주소의 우편번호(zonecode), 도로명·지번 주소, 법정동 코드(bcode, 10자리)를 돌려준다. 법정동 코드는 주문 legalDongCd로 보낸다.

export type PostcodeResult = { postalCode: string; roadAddr: string; lotNumberAddr: string; legalDongCd: string };

type DaumPostcodeData = { zonecode: string; roadAddress: string; jibunAddress: string; autoJibunAddress: string; bcode: string };
type DaumPostcode = new (o: { oncomplete: (d: DaumPostcodeData) => void; width: string; height: string }) => {
  embed: (el: HTMLElement) => void;
};

const SRC = "https://t1.kakaocdn.net/mapjsapi/bundle/postcode/prod/postcode.v2.js";
let loading: Promise<void> | null = null;

function load(): Promise<void> {
  const w = window as unknown as { daum?: { Postcode?: DaumPostcode } };
  if (w.daum?.Postcode) return Promise.resolve();
  loading ??= new Promise((resolve, reject) => {
    const s = document.createElement("script");
    s.src = SRC;
    s.async = true;
    s.onload = () => resolve();
    s.onerror = () => {
      loading = null;
      reject(new Error("postcode"));
    };
    document.head.appendChild(s);
  });
  return loading;
}

/** 우편번호 창을 el 안에 그린다. 고르면 onPick */
export async function embedPostcode(el: HTMLElement, onPick: (r: PostcodeResult) => void): Promise<void> {
  await load();
  const Postcode = (window as unknown as { daum: { Postcode: DaumPostcode } }).daum.Postcode;
  new Postcode({
    width: "100%",
    height: "100%",
    oncomplete: (d) =>
      onPick({
        postalCode: d.zonecode,
        roadAddr: d.roadAddress,
        lotNumberAddr: d.jibunAddress || d.autoJibunAddress,
        legalDongCd: d.bcode,
      }),
  }).embed(el);
}
