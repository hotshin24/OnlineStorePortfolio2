import { Suspense } from "react";
import { TossReturn } from "@/components/payment/TossReturn";
export default function Page() { return <Suspense fallback={null}><TossReturn success={false} /></Suspense>; }
