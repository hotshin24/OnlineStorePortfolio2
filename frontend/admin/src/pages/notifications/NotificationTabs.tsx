import { LinkTabs } from "../../components/ui/LinkTabs";

// 관리자 14 알림 메뉴 탭 2개 (IM-717 A)
export function NotificationTabs() {
  return <LinkTabs label="알림 메뉴" tabs={[{ to: "/notifications", text: "발송 조회" }, { to: "/notifications/templates", text: "템플릿" }]} />;
}
