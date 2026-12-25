import type { Metadata } from "next";
import { headers } from "next/headers";
import { notFound } from "next/navigation";
import { Suspense } from "react";
import { TASTE_ENABLED } from "@/config/taste";
import { getManagedCategories } from "@/lib/catalog";
import { visibleTree } from "@/lib/category";
import { channelFromUserAgent } from "@/lib/channel";
import { MyStyle } from "@/components/account/MyStyle";
import { Loading } from "@/components/ui/Loading";

export const metadata: Metadata = { title: "My Style" };

export default function Page() {
  if (!TASTE_ENABLED) notFound();
  return (
    <Suspense fallback={<Loading />}>
      <View />
    </Suspense>
  );
}

async function View() {
  const tree = visibleTree(await getManagedCategories(channelFromUserAgent((await headers()).get("user-agent"))));
  return <MyStyle categories={tree.map((c) => ({ id: c.categoryId!, name: c.name! }))} />;
}
