import { Suspense } from "react";
import { ISLAND_NOTE } from "@/config/delivery";
import type { Metadata } from "next";
import { contact } from "@/config/legal";
import type { InfoSection } from "@/config/legal";
import { getDeliveryPolicy, type DeliveryPolicy } from "@/lib/catalog";
import { formatPrice } from "@/lib/format";
import { InfoShell } from "@/components/layout/InfoShell";
import { InfoSections } from "@/components/info/InfoSections";

// 고객 10 배송·반품 안내 (시안 customerServiceShippingAndReturns.html, 설계 배송반품안내_화면.pdf ①~⑤, 고객센터 CL-104 A).
// 금액은 주문 생성과 같은 설정값을 API로 읽는다 (GET /api/products/delivery-policy, 구현 결정 고객 10 질문 2 A). 백엔드가 꺼져 있으면 금액 없이 안내.
export const metadata: Metadata = { title: "Shipping & Returns" };

function sections(p: DeliveryPolicy | null): InfoSection[] {
  const fee = p ? `Standard delivery is ${formatPrice(p.baseDeliveryFeeAmt)}` : "Standard delivery fee is shown in your bag and at checkout";
  const free = p?.freeShippingThresholdAmt != null ? `, free on orders of ${formatPrice(p.freeShippingThresholdAmt)} or more.` : ".";
  const days = p?.withdrawalDays ?? 7;
  const returnFee = p ? ` (${formatPrice(p.returnDeliveryFeeAmt)} for reference)` : "";
  const waived = p ? formatPrice(p.baseDeliveryFeeAmt) : "the delivery fee";
  return [
    {
      heading: "Shipping",
      blocks: [
        fee + free,
        "We ship within 3 business days of payment (Monday to Friday).",
        ISLAND_NOTE,
        "When your order leaves our warehouse you get a delivery notice with the tracking number. You can follow it in [Track Your Order](/track-order).",
      ],
    },
    {
      heading: "Cancel before dispatch",
      blocks: [
        "Until the warehouse starts packing, you can cancel the whole order in [My Account](/account/orders): open the order and select Cancel Order. The payment is cancelled automatically.",
        "After packing has started, please contact Customer Service.",
      ],
    },
    {
      heading: `Returns (within ${days} days of delivery)`,
      blocks: [
        { list: [
          `Sign in, open the order in [Order and Returns](/account/orders) and choose "Request a return" within ${days} days of delivery. You can also contact Customer Service (${contact.phone}, ${contact.email}).`,
          `Your request is accepted straight away. Send the items to the address shown there. Return shipping for a change of mind is paid by you${returnFee}.`,
          "We refund within 3 business days after we receive the item. The payment is refunded to the original card or easy-payment account.",
        ] },
        { label: "Delivery fees", text: `For a change of mind, the delivery fee you paid is not refunded. If your order had free delivery and the items you keep no longer reach the free-delivery amount, ${waived} is deducted from your refund. We do not deduct it if another item in the order was out of stock, went missing, or came back because it was faulty or wrong. If we already deducted it, we refund it.` },
        { label: "Faulty or wrong items", text: `If the item is faulty, not as described or not what you ordered, choose that reason in your return request and send it cash on delivery. We pay the return shipping and do not deduct any delivery fee. If the whole order ends for reasons on our side, including items we could not supply, we also refund the delivery fee you paid. After the return period above, contact Customer Service within 3 months of delivery.` },
      ],
    },
    {
      heading: "Items that cannot be returned",
      blocks: [
        "Items whose value has decreased through use or wear (for example underwear and swimwear) cannot be returned. This is shown on the product page before you buy.",
      ],
    },
    {
      heading: "Need help?",
      blocks: [`Customer Service: ${contact.phone}, ${contact.hours}. Email: [${contact.email}](mailto:${contact.email}).`],
    },
  ];
}

async function PolicySections() {
  const policy = await getDeliveryPolicy();
  return <InfoSections sections={sections(policy)} />;
}

export default function Page() {
  return <InfoShell active="/shipping-returns" title="Shipping & Returns">
    <Suspense fallback={<p role="status">Loading shipping policy…</p>}><PolicySections /></Suspense>
  </InfoShell>;
}
