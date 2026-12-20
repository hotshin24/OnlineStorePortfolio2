import { useParams } from "react-router";
import { ALL_DASHBOARDS } from "../../config/menu";
import { can, useMe } from "../../lib/session";
import { Forbidden, NotFound } from "../MenuPage";
import { OrdersDashboard } from "./OrdersDashboard";
import { ProductsDashboard } from "./ProductsDashboard";
import { MembersDashboard } from "./MembersDashboard";
import { NotificationsDashboard } from "./NotificationsDashboard";
import { StatsDashboard } from "./StatsDashboard";
import { AnalyticsDashboard } from "./AnalyticsDashboard";
import { InventoryDashboard } from "./InventoryDashboard";
import { SecurityDashboard } from "./SecurityDashboard";

const PAGES: Record<string, () => React.JSX.Element> = {
  orders: OrdersDashboard, products: ProductsDashboard, members: MembersDashboard, notifications: NotificationsDashboard,
  stats: StatsDashboard, analytics: AnalyticsDashboard, inventory: InventoryDashboard, security: SecurityDashboard,
};

// /dashboards/:name (관리자 33): 없는 이름 404, 메뉴 READ가 하나도 없으면 403 (서버도 같은 검사)
export function DashboardPage() {
  const { name = "" } = useParams();
  const { data: me } = useMe();
  const item = ALL_DASHBOARDS.find((x) => x.name === name);
  const Page = PAGES[name];
  if (!item || !Page) return <NotFound />;
  if (!item.anyOf.some((m) => can(me, m))) return <Forbidden />;
  return <Page key={name} />;
}
