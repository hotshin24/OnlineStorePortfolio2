import { LinkTabs } from "../../components/ui/LinkTabs";

export const AiTabs = () => <LinkTabs label="AI 기록" tabs={[{ to: "/ai/usage", text: "사용량·비용" }, { to: "/ai/test-runs", text: "가상 고객 시험" }, { to: "/ai/contests", text: "쇼핑 대회" }]} />;
