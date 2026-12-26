import type { Page } from "@playwright/test";
export function seedAccessReason(page: Page, adminUserId: number, code: string, desc?: string): Promise<void>;
