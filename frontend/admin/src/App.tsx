import { QueryClientProvider } from "@tanstack/react-query";
import { createBrowserRouter, RouterProvider } from "react-router";
import { queryClient } from "./lib/queryClient";
import { MENUS } from "./config/menu";
import { AdminShell } from "./components/layout/AdminShell";
import { LoginPage } from "./pages/LoginPage";
import { HomePage } from "./pages/HomePage";
import { MenuPage, NotFound } from "./pages/MenuPage";

// 관리자 앱 (관리자 01): 쪽 이동은 React Router (IM-538 A), 서버 데이터는 TanStack Query (IM-539 A).
// /login 밖은 모두 AdminShell 안(로그인·2차 인증·비밀번호 변경을 마친 세션만). 메뉴 22개는 화면이 생길 때까지 MenuPage (IM-541 A).
const router = createBrowserRouter([
  { path: "/login", element: <LoginPage /> },
  {
    path: "/",
    element: <AdminShell />,
    children: [
      { index: true, element: <HomePage /> },
      ...MENUS.map((m) => ({ path: m.path.slice(1), element: <MenuPage menu={m} /> })),
      { path: "*", element: <NotFound /> },
    ],
  },
]);

export default function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <RouterProvider router={router} />
    </QueryClientProvider>
  );
}
