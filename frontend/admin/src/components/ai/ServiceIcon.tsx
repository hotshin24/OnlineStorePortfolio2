import type { ReactNode } from "react";
import type { ServiceIconName } from "../../config/aiCenter";

// 선으로 그린 아이콘 (회의실의 다섯은 pages/ai/meeting/Stage.tsx와 같은 모양). 뜻은 늘 옆의 글에 있으므로 읽어 주지 않는다
const PATHS: Record<ServiceIconName, ReactNode> = {
  chief: <><path d="M12 6v5M5 16v-3h14v3M12 11v5" /><circle cx="12" cy="4" r="2" /><circle cx="5" cy="18" r="2" /><circle cx="12" cy="18" r="2" /><circle cx="19" cy="18" r="2" /></>,
  price: <><path d="M3 12V4h8l10 10-8 8z" /><circle cx="7.5" cy="8.5" r="1.3" /></>,
  sales: <path d="M4 20v-9M10 20V5M16 20v-7M22 20H2" />,
  stock: <path d="M3 8l9-5 9 5v9l-9 5-9-5zM3 8l9 5 9-5M12 13v9" />,
  check: <><path d="M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z" /><path d="M8.5 12l2.5 2.5 4.5-5" /></>,
  find: <><circle cx="11" cy="11" r="7" /><path d="M16 16l5 5" /></>,
  photo: <><rect x="3" y="5" width="18" height="14" rx="2" /><circle cx="8.5" cy="10" r="1.6" /><path d="M4 18l6-5 4 3 3-3 4 4" /></>,
  size: <path d="M2 8h20v8H2zM6 8v3M10 8v4M14 8v3M18 8v4" />,
  style: <path d="M8 3l4 3 4-3 5 4-3 4-2-1v11H8V10l-2 1-3-4z" />,
  voice: <><rect x="9" y="2" width="6" height="12" rx="3" /><path d="M5 11a7 7 0 0014 0M12 18v4" /></>,
  label: <path d="M5 22V3h13l-3 5 3 5H5" />,
  sim: <path d="M3 17l6-6 4 4 8-9M15 6h6v6" />,
  pen: <path d="M4 20l1-5L16 4l4 4L9 19zM14 6l4 4" />,
  doc: <path d="M6 2h9l4 4v16H6zM14 2v5h5M9 12h7M9 16h7" />,
  people: <><circle cx="9" cy="8" r="3.2" /><path d="M2.5 20c0-4 3-6 6.500-6s6.500 2 6.500 6M16 5a3 3 0 010 6M18 14c2.300.6 3.500 2.600 3.500 6" /></>,
  coin: <><circle cx="12" cy="12" r="9" /><path d="M15 8.500c-.6-1-1.700-1.500-3-1.500-1.700 0-3 .9-3 2.400 0 3.400 6.200 1.600 6.200 5 0 1.600-1.400 2.600-3.200 2.600-1.500 0-2.700-.6-3.300-1.700M12 5v14" /></>,
  done: <><circle cx="12" cy="12" r="9" /><path d="M7.500 12.500l3 3 6-6.500" /></>,
};
export const ServiceIcon = ({ name, className }: { name: ServiceIconName; className?: string }) => (
  <svg className={className} width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinejoin="round" strokeLinecap="round" aria-hidden="true">{PATHS[name]}</svg>
);
