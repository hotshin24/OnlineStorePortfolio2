import type { Metadata } from "next";
import { EditInformation } from "@/components/account/EditInformation";

export const metadata: Metadata = { title: "Edit Information" };

export default function Page() {
  return <EditInformation />;
}
