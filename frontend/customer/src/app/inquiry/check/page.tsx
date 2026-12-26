import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { GUEST_INQUIRY_ENABLED } from "@/config/inquiry";
import { GuestCheck } from "@/components/inquiry/GuestCheck";
import { InfoShell } from "@/components/layout/InfoShell";

export const metadata: Metadata = { title: "Check Your Inquiry" };

export default function Page() {
  if (!GUEST_INQUIRY_ENABLED) notFound();
  return (
    <InfoShell active="/customer-service" title="Check Your Inquiry">
      <GuestCheck />
    </InfoShell>
  );
}
