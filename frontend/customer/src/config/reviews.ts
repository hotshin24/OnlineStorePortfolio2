import { contact, type InfoSection } from "@/config/legal";

/** 상품평 전체의 스위치: 서버가 연결되고 시험이 끝나기 전에는 숨긴다. 빌드할 때 NEXT_PUBLIC_REVIEWS=on일 때만 보임 */
export const REVIEWS_ENABLED = process.env.NEXT_PUBLIC_REVIEWS === "on";

/**
 * 리뷰 운영 정책 (PM-420 A, PM-138 A): 쓸 수 있는 사람, 게시 기간, 별점 기준, 숨김·삭제 기준, 이의와 권리침해 절차.
 * 아직 정하지 않은 것은 적지 않는다: 30일이 지난 뒤의 처리(PM-432), 적립금과 베스트(PM-408, IM-1402 A).
 */
export const reviewPolicySections: InfoSection[] = [
  {
    heading: "Who can write a review",
    blocks: [
      "Only members who bought the item here can write a review, after it has been delivered. One review can be written for each item in an order.",
      "You can write or edit a review for 90 days after delivery. You can delete your review, or ask us to check a decision about it, after that too.",
      "You can't review an item you returned or canceled in full. A review you already wrote is hidden when you return the item.",
      "You can add up to 5 photos. Agreeing to let us use your photos elsewhere is optional and you can change your mind at any time.",
    ],
  },
  {
    heading: "How long reviews stay",
    blocks: [
      "Reviews stay on the product page until the writer deletes them, or we hide or remove them for one of the reasons below.",
      "If you close your account, your reviews stay but your name and photos are no longer shown. Delete your reviews before you close your account if you don't want them to stay.",
    ],
  },
  {
    heading: "How ratings are counted",
    blocks: [
      "The overall rating is the average of all ratings from 1 to 5. Every review counts the same. It is updated about every 10 minutes.",
      "A review that was hidden automatically because it was reported still counts until we have checked it, so that low ratings can't be removed by reporting them. This is why the number of reviews in the rating can differ from the number in the list.",
    ],
  },
  {
    heading: "When we hide or remove reviews",
    blocks: [
      "We hide or remove a review, or one of its photos, only for these reasons:",
      { list: [
        "Abusive language",
        "Personal information, such as phone numbers, account numbers or links",
        "Advertising",
        "Content that is not about the item",
        "Copyright or portrait rights",
        "A request from someone whose rights are violated",
        "The item was returned, or its delivery was not completed",
        "The writer broke our member rules",
      ] },
      "When several members report the same review or photo, it is hidden until we have checked it. We don't hide a review because its rating is low.",
    ],
  },
  {
    heading: "How to appeal",
    blocks: [
      "If your review or photo is hidden and you disagree, open [My Reviews](/account/reviews?tab=reviewed) and choose Ask for a review. You can ask once for each decision. Someone other than the person who hid it checks your request, and you can see the result there.",
      "You can't appeal when a review is hidden because the item was returned, its delivery was not completed, or your account is restricted.",
    ],
  },
  {
    heading: "Rights infringement requests",
    blocks: [
      `If a review violates your privacy, reputation or other rights, contact us at ${contact.phone} or [${contact.email}](mailto:${contact.email}). You don't need an account.`,
      "We may hide the review for up to 30 days while we check your request. We tell both you and the writer what we did, and the place of the review shows that it is temporarily hidden.",
    ],
  },
];
