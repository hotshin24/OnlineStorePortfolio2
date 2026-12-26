import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { GUEST_INQUIRY_ENABLED } from "@/config/inquiry";
import { GuestInquiry } from "@/components/inquiry/GuestInquiry";
import { InfoShell } from "@/components/layout/InfoShell";

export const metadata: Metadata = { title: "Ask a Question" };

export default function Page() {
  if (!GUEST_INQUIRY_ENABLED) notFound();
  return (
    <InfoShell active="/customer-service" title="Ask a Question">
      <GuestInquiry />
    </InfoShell>
  );
}
