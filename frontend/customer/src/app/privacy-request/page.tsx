import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { PRIVACY_REQUESTS_ENABLED } from "@/config/inquiry";
import { RightsRequestForm } from "@/components/inquiry/RightsRequestForm";
import { InfoShell } from "@/components/layout/InfoShell";

export const metadata: Metadata = { title: "Privacy Requests", alternates: { canonical: "/privacy-request" } };

export default function Page() {
  if (!PRIVACY_REQUESTS_ENABLED) notFound();
  return (
    <InfoShell active="/privacy" title="Privacy Requests">
      <RightsRequestForm />
    </InfoShell>
  );
}
