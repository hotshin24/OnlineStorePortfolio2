// 상품 목록 제목 아래 소개 문구 (구현 IM-397 A). 대분류 7개와 전체만, 중·소분류는 문구 없음.
// 메인 config/home.ts와 같은 고객 앱 설정이고, 2차에 전시 편성(PRM)으로 옮길 자리다 (IM-354 A).
// 키는 관리 분류 경로 키 CATEGORY_PATH_KEY_VAL, ALL은 /category (분류 없음).

export const categoryCopy: Record<string, string> = {
  ALL: "Every piece in the current MONOWAVE collection, from tailored outerwear and honest knitwear to the bags and shoes that finish them. Cut to be worn well beyond one season.",
  OUTER:
    "Coats, jackets and vests cut from British wool, brushed cotton and technical shells. Clean lines and generous proportions, made to layer over everything else you own.",
  TOP: "T-shirts, shirts, knitwear and sweatshirts in fine cotton, merino and heavyweight jersey. Everyday essentials with a considered fit and a quiet sense of colour.",
  BOTTOM:
    "Trousers, denim and skirts tailored for movement. From relaxed pleats to straight-leg jeans in Japanese denim, each pair is finished to last.",
  DRESS: "Dresses and jumpsuits that move easily from day to evening. Fluid fabrics, soft drape and simple details that let the silhouette speak.",
  SHOES: "Formal shoes, boots and sandals built on comfortable lasts. Smooth leather and suede, crafted to soften and shape to you over time.",
  BAG: "Shoulder bags and totes in soft suede and smooth leather. Shaped by hand, sized for every day and made to be carried for years.",
  ACC: "Hats, scarves and small accessories that finish an outfit. Natural fibres and careful construction in a palette that works with the rest of the collection.",
};
