import type { Metadata } from "next";
import { MyProfile } from "@/components/account/MyProfile";

export const metadata: Metadata = { title: "My Profile" };

export default function Page() {
  return <MyProfile />;
}
