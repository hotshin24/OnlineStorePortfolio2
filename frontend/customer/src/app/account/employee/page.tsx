import type { Metadata } from "next";
import { EmployeePage } from "@/components/account/EmployeePage";

export const metadata: Metadata = { title: "Employee Verification" };

export default function Page() {
  return <EmployeePage />;
}
