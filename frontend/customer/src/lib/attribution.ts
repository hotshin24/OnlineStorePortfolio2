// 가입 유입 경로 수집 (고객 13, 백엔드 IM-758 A 넘김, 화면 결정 IM-768~IM-770).
// 첫 방문 UTM은 브라우저 저장소(덮어쓰지 않음, 90일 지나면 버림, IM-769 B), 이번 방문 UTM·유입 주소는 세션 저장소에 둔다.
// 쪽을 열 때마다 확인해 주소에 utm_source가 있으면 이번 방문 값을 덮어쓴다(가입 직전 광고, IM-768 A).
// 값은 다듬지 않고 보낸다. 소문자·길이·우리 도메인 거르기는 서버가 한다(IM-759 A). 개인정보는 없다.

const FIRST_KEY = "mw.attr.first";
const SESSION_KEY = "mw.attr.session";
const FIRST_VISIT_DAYS = 90;
const DAY_MS = 24 * 60 * 60 * 1000;

type Utm = { source: string; medium: string | null; campaign: string | null };
type First = Utm & { at: number };
type Session = { utm: Utm | null; referrer: string | null };

export type AttributionBody = {
  firstVisitUtmSource: string | null;
  firstVisitUtmMedium: string | null;
  firstVisitUtmCampaign: string | null;
  joinUtmSource: string | null;
  joinUtmMedium: string | null;
  joinUtmCampaign: string | null;
  referrer: string | null;
  osCd: Os;
};

export type Os = "IOS" | "ANDROID" | "WINDOWS" | "MACOS" | "OTHER";

function read<T>(store: Storage, key: string): T | null {
  try {
    const raw = store.getItem(key);
    return raw ? (JSON.parse(raw) as T) : null;
  } catch {
    return null;
  }
}

function write(store: Storage, key: string, value: unknown) {
  try {
    store.setItem(key, JSON.stringify(value));
  } catch {
    // 저장소를 쓸 수 없는 브라우저(사생활 보호 모드 등)는 수집하지 않는다
  }
}

function utmFrom(search: URLSearchParams): Utm | null {
  const source = search.get("utm_source")?.trim();
  if (!source) return null;
  return { source, medium: search.get("utm_medium")?.trim() || null, campaign: search.get("utm_campaign")?.trim() || null };
}

/** 바깥 사이트에서 온 주소만 (같은 사이트 안 이동은 유입이 아님) */
function externalReferrer(referrer: string, origin: string): string | null {
  if (!referrer) return null;
  try {
    return new URL(referrer).origin === origin ? null : referrer;
  } catch {
    return null;
  }
}

/** 쪽을 열 때마다 부른다 (layout의 AttributionCapture) */
export function capture(search: URLSearchParams, referrer: string, origin: string, now = Date.now()) {
  const utm = utmFrom(search);
  const first = read<First>(localStorage, FIRST_KEY);
  if (first && now - first.at > FIRST_VISIT_DAYS * DAY_MS) localStorage.removeItem(FIRST_KEY);
  if (utm && !read<First>(localStorage, FIRST_KEY)) write(localStorage, FIRST_KEY, { ...utm, at: now });

  const session = read<Session>(sessionStorage, SESSION_KEY) ?? { utm: null, referrer: null };
  const ext = externalReferrer(referrer, origin);
  if (!utm && !ext && read<Session>(sessionStorage, SESSION_KEY)) return;
  write(sessionStorage, SESSION_KEY, { utm: utm ?? session.utm, referrer: ext ?? session.referrer });
}

/** userAgent → OS 5값 (IM-760 A). 가입과 주문 생성이 보냄 (IM-770 A, 주문은 IM-910 A). iPadOS는 데스크톱 UA라 터치 지점 수로 가린다 */
export function osFromUserAgent(ua: string, maxTouchPoints = 0): Os {
  if (/iPhone|iPad|iPod/i.test(ua)) return "IOS";
  if (/Android/i.test(ua)) return "ANDROID";
  if (/Macintosh|Mac OS X/i.test(ua)) return maxTouchPoints > 1 ? "IOS" : "MACOS";
  if (/Windows/i.test(ua)) return "WINDOWS";
  return "OTHER";
}

/** 지금 기기의 OS (주문 생성 요청 osCd, IM-910 A) */
export function currentOs(): Os {
  return osFromUserAgent(navigator.userAgent, navigator.maxTouchPoints);
}

/** 가입 요청 본문 attribution */
export function attributionBody(): AttributionBody {
  const first = read<First>(localStorage, FIRST_KEY);
  const fresh = first && Date.now() - first.at <= FIRST_VISIT_DAYS * DAY_MS ? first : null;
  const session = read<Session>(sessionStorage, SESSION_KEY);
  return {
    firstVisitUtmSource: fresh?.source ?? null,
    firstVisitUtmMedium: fresh?.medium ?? null,
    firstVisitUtmCampaign: fresh?.campaign ?? null,
    joinUtmSource: session?.utm?.source ?? null,
    joinUtmMedium: session?.utm?.medium ?? null,
    joinUtmCampaign: session?.utm?.campaign ?? null,
    referrer: session?.referrer ?? null,
    osCd: osFromUserAgent(navigator.userAgent, navigator.maxTouchPoints),
  };
}

/** 가입에 성공하면 첫 방문 값을 지운다 (IM-769 B) */
export function clearFirstVisit() {
  try {
    localStorage.removeItem(FIRST_KEY);
  } catch {
    // 무시
  }
}
