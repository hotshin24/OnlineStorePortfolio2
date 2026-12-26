"use client";

import { Fragment, type ReactNode } from "react";
import { useMemberEpoch } from "./session";

/** 로그인한 회원이 바뀌면 안의 화면을 새로 그린다. 화면마다 따로 처리하지 않게 한 곳에 둔다 (STB-118) */
export function MemberBoundary({ children }: { children: ReactNode }) {
  return <Fragment key={useMemberEpoch()}>{children}</Fragment>;
}
