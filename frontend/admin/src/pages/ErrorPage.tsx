import { useState } from "react";
import { isRouteErrorResponse, Link, useLocation, useNavigate, useRouteError } from "react-router";
import { StatePage } from "../components/ui/StatePage";
import state from "../components/ui/StatePage.module.css";

// 관리자 18 오류 쪽 (IM-753 A): 화면을 그리다 난 예외를 받는 경계. API 오류는 쪽마다 이미 문구로 보이므로 여기 오지 않는다.
// PageError는 메뉴 틀 안(위쪽 줄·왼쪽 메뉴 그대로), RootError는 틀이나 로그인 쪽까지 실패한 경우(화면 가운데).
export function PageError() {
  return <ErrorView center={false} />;
}

export function RootError() {
  return <ErrorView center />;
}

function ErrorView({ center }: { center: boolean }) {
  const error = useRouteError();
  const location = useLocation();
  const navigate = useNavigate();
  const here = location.pathname + location.search;
  // 오류를 처음 그린 시각 (다시 그려도 바뀌지 않게 처음 한 번만)
  const [at] = useState(() => new Date().toLocaleString("ko-KR", { hour12: false }));
  // 같은 주소로 다시 이동하면 라우터가 오류 상태를 비우고 화면을 다시 그린다 (서버에서 받은 데이터 캐시는 그대로)
  const retry = () => navigate(here, { replace: true });
  return (
    <StatePage
      center={center}
      code="오류"
      title="화면을 그리지 못했습니다"
      text="잠시 뒤 다시 시도하세요. 계속되면 아래 오류 내용을 시스템 담당자에게 알려 주세요."
      actions={
        <>
          <button type="button" className={state.primary} onClick={retry}>
            다시 시도
          </button>
          <Link className={state.secondary} to="/">
            홈으로
          </Link>
        </>
      }
    >
      {/* 접힌 오류 내용: 메시지·주소·시각, 스택은 넣지 않음 (IM-754 A) */}
      <details className={state.details}>
        <summary>오류 내용</summary>
        <pre>{`${message(error)}\n주소: ${here}\n시각: ${at}`}</pre>
      </details>
    </StatePage>
  );
}

function message(error: unknown): string {
  if (isRouteErrorResponse(error)) return `${error.status} ${error.statusText}`;
  if (error instanceof Error) return `${error.name}: ${error.message}`;
  return String(error);
}
