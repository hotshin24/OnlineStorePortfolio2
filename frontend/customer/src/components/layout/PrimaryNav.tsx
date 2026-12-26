import { headers } from "next/headers";
import { channelFromUserAgent } from "@/lib/channel";
import { getCategories } from "@/lib/catalog";
import { hasExhibitions, hasStories } from "@/lib/display";
import { visibleTree } from "@/lib/category";
import { MegaMenu } from "./MegaMenu";

// 메뉴 트리는 판매 채널마다 다를 수 있어(채널 노출, IM-36 A) 요청 머리글로 채널을 정한 뒤 캐시된 트리를 읽는다
export async function PrimaryNav() {
  const channel = channelFromUserAgent((await headers()).get("user-agent"));
  const [tree, exhibitions, stories] = await Promise.all([getCategories(channel), hasExhibitions(channel), hasStories(channel)]);
  return <MegaMenu channel={channel} tree={visibleTree(tree)} links={[...(exhibitions ? [{ href: "/exhibition", label: "Exhibitions" }] : []), ...(stories ? [{ href: "/stories", label: "Stories" }] : [])]} />;
}
