/*
 * 발표의 글은 모두 여기에 있습니다. 따옴표 안의 글만 고치고 저장한 뒤 화면을 새로 고치면 바뀝니다.
 * - 아직 모르는 값은 [ ] 로 적어 두면 그 줄이 화면에 나오지 않습니다.
 * - notes는 발표자만 보는 글입니다 (N을 누르면 따로 열림).
 */
window.DECK = {
  title: "ONE PROJECT, FOUR EXPERTISES",

  // 구역의 이름과 길이(분). 모두 더하면 18분
  sections: [
    { name: "여는 말", minutes: 1 },
    { name: "01 Digital Commerce", minutes: 3 },
    { name: "02 Enterprise Engineering", minutes: 4 },
    { name: "03 AI Engineering", minutes: 6 },
    { name: "04 AI-Native Development", minutes: 3 },
    { name: "맺음", minutes: 1 },
  ],

  // 시연의 갈래. 장마다 run에 "llm", "video", "fake" 가운데 하나를 적습니다 (27일 21시에 고름). 그림뿐인 장은 "drawing"
  runs: {
    llm: "실제 LLM · Haiku 5.5",
    video: "녹화 · [ ]",
    fake: "가짜 모델 · 정해 둔 답",
    drawing: "설명 그림 · 시간은 잰 값이 아님",   // 실제로 도는 것이 아닌 그림
  },

  scenes: [
    {
      id: "opening", section: 1,
      first: "ONE PROJECT,",
      headline: "ONE PROJECT, FOUR EXPERTISES",
      small: "주문, 고객, 매출은 모두 만든 자료입니다",
      eyes: [
        { no: "01", name: "Digital Commerce", eye: "고객의 눈" },
        { no: "02", name: "Enterprise Engineering", eye: "운영하는 사람의 눈" },
        { no: "03", name: "AI Engineering", eye: "그 일을 돕는 AI의 눈" },
        { no: "04", name: "AI-Native Development", eye: "만든 과정의 눈" },
      ],
      notes: [
        "가상의 의류 쇼핑몰을 하나 만들었습니다. 오늘은 기능을 차례로 보여 드리지 않겠습니다.",
        "하나의 쇼핑몰을 네 번, 다른 눈으로 보여 드리겠습니다. 고객의 눈, 운영하는 사람의 눈, 그 일을 돕는 AI의 눈, 그리고 이것을 만든 과정의 눈입니다. 보시는 주문과 고객, 매출은 모두 만든 자료입니다.",
      ],
    },
    {
      id: "meeting", section: 4,
      state: "통합 대기", run: "drawing",
      question: "오늘 아침 회의를 준비해 주세요.",
      lead: "총괄",
      leadSplit: "넷에게 나눠 맡깁니다",
      leadGather: "모읍니다",
      // looks: 그 도우미가 실제로 조회하는 것의 이름. seconds: 그림이 도는 시간이며 잰 값이 아닙니다
      helpers: [
        { name: "운영", looks: ["오늘 할 일", "공급 기한", "출고 지연", "재고"], seconds: 7 },
        { name: "매일 검증", looks: ["배치 실행 이력", "배치 실행 결과"], seconds: 5 },
        { name: "매출", looks: ["매출 통계", "상품 통계"], seconds: 6 },
        { name: "가격 결재", looks: ["가격 변경 요청 목록", "가격 변경 요청"], seconds: 9 },
      ],
      working: "조사 중", done: "끝남",
      reportNumber: "3",
      reportTitle: "확인할 것",
      report: ["표와 출처가 함께 옵니다", "누르면 원래 쓰던 화면으로 갑니다", "빠진 부분은 빠졌다고 적습니다"],
      closing: "결정은 사람",
      notes: [
        "조금 전 도우미는 화면 하나를 도왔습니다. 그런데 아침에는 봐야 할 화면이 여럿입니다. 한마디를 해 보겠습니다. '오늘 아침 회의를 준비해 주세요.'",
        "총괄 AI가 일을 나눴습니다. 운영, 매일 검증, 매출, 가격 결재입니다. 넷이 함께 조사하고 있습니다. 서로 토론하는 것은 아닙니다. 나눠 조사하고, 총괄이 모읍니다. 하나가 늦거나 실패해도 나머지로 보고서를 만들고, 권한이 없는 부분은 조사하지 않고 비었다고 밝힙니다.",
        "맨 위에 오늘 확인할 것 셋이 있습니다. 누르면 원래 쓰던 화면으로 갑니다. AI가 승인하거나 취소한 것은 하나도 없습니다. AI가 조사하고, 결정은 사람이 합니다.",
      ],
    },
  ],
};
