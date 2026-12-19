import { LinkTabs } from "../../components/ui/LinkTabs";

// 감사 기록 메뉴 탭 (화면 IM-730 A)
export function AccessTabs() {
  return <LinkTabs label="개인정보 접속 기록 점검" tabs={[{ to: "/pii-access-logs", text: "접속 기록" }, { to: "/pii-access-logs/review", text: "점검" }, { to: "/pii-access-logs/purge-review", text: "파기 확인" }]} />;
}
export function ActionTabs() {
  return <LinkTabs label="작업 로그·데이터 변경 로그" tabs={[{ to: "/action-logs", text: "작업 로그" }, { to: "/action-logs/data-changes", text: "데이터 변경 로그" }]} />;
}
