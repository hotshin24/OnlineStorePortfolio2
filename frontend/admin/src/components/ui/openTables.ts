import { createContext } from "react";

/** 쪽의 [표 모두 펼치기]. 값이 바뀌면 안의 표가 모두 따르고, 그 뒤 하나씩 여닫을 수 있다 */
export const OpenTables = createContext(false);
