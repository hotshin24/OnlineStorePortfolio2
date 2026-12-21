// 상품 상세 화면 글자 (고객 04, 영문 화면). 값은 공통코드 코드값이고 여기서 고객용 영문으로 바꾼다.

/** 세탁·취급 기호 (공통코드 CARE_SYMBOL) */
export const CARE_LABEL: Record<string, string> = {
  WASH_30: "Machine wash at 30°C",
  WASH_40: "Machine wash at 40°C",
  HAND_WASH: "Hand wash only",
  DO_NOT_WASH: "Do not wash",
  BLEACH_ALLOWED: "Bleach allowed",
  DO_NOT_BLEACH: "Do not bleach",
  TUMBLE_DRY_LOW: "Tumble dry low",
  DO_NOT_TUMBLE_DRY: "Do not tumble dry",
  LINE_DRY: "Line dry",
  FLAT_DRY: "Dry flat",
  IRON_LOW: "Iron at low temperature",
  IRON_MEDIUM: "Iron at medium temperature",
  DO_NOT_IRON: "Do not iron",
  DRY_CLEAN: "Dry clean",
  DO_NOT_DRY_CLEAN: "Do not dry clean",
};

/** 실측 부위 (공통코드 MEASUREMENT_PART), 표의 열 순서 */
export const MEASURE_PARTS: [string, string][] = [
  ["TOTAL_LENGTH", "Length"],
  ["SHOULDER_WIDTH", "Shoulder"],
  ["CHEST_WIDTH", "Chest"],
  ["SLEEVE_LENGTH", "Sleeve"],
  ["WAIST_WIDTH", "Waist"],
  ["HIP_WIDTH", "Hip"],
  ["THIGH_WIDTH", "Thigh"],
  ["RISE", "Rise"],
  ["HEM_WIDTH", "Hem"],
  ["FOOT_LENGTH", "Foot length"],
  ["HEEL_HEIGHT", "Heel height"],
];

/** 상품정보제공고시 항목 (표시 내용 이력 ITEM_NOTICE의 키, 고시 순서). 목록에 없는 키는 끝에 그대로 */
export const NOTICE_KEYS: [string, string][] = [
  ["품목군", "Product type"],
  ["소재", "Material"],
  ["색상", "Colour"],
  ["치수", "Size"],
  ["크기", "Dimensions"],
  ["제조자", "Manufacturer"],
  ["수입자", "Importer"],
  ["제조국", "Country of manufacture"],
  ["제조연월", "Date of manufacture"],
  ["세탁방법 및 취급 시 주의사항", "Care instructions"],
  ["품질보증기준", "Quality guarantee"],
  ["A/S 책임자와 전화번호", "After-sales service"],
];

/** 품목군 값 (상품 ITEM_NOTICE_GROUP) */
export const NOTICE_GROUP: Record<string, string> = {
  CLOTHING: "Clothing",
  SHOES: "Shoes",
  BAG: "Bags",
  FASHION_ACCESSORY: "Fashion accessories",
};

/** 청약철회 제한 사유 (상품 CONSUMER_WITHDRAWAL_RESTRICTION_CD, API 필드 withdrawalRestrictionCd, NONE이면 보이지 않음). 상품마다 적은 고지 문구가 있으면 그 문구를 먼저 */
export const WITHDRAWAL_LABEL: Record<string, string> = {
  VALUE_DECREASE_BY_USE: "Returns are not accepted once the item has been used, as its value decreases with use.",
};
