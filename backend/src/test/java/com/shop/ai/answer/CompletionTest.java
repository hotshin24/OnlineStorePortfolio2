package com.shop.ai.answer;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.engine.AiRunLoop.Missed;
import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** "끝났다"는 말을 조회한 기록과 맞대기, 조회 실패를 서버의 말로 밝히기 (STB-156) */
class CompletionTest {

    private static final Map<String, String> LABELS = labels();

    private static Map<String, String> labels() {
        Map<String, String> out = new LinkedHashMap<>();
        com.shop.ai.agent.AgentTexts.labels().forEach((k, v) -> out.put(k, v.name()));
        return out;
    }

    private static Outcome read(String tool, Map<String, Object> summary, List<Map<String, Object>> rows) {
        return new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), rows, summary, Map.of(), rows.size(), false);
    }

    private static final Outcome WAITING = read("price_requests", Map.of(), List.of(Map.of("requestNo", "PCR-20261226-001", "title", "승인 완료된 봄 세일", "approvalStatus", "결재 대기"))),
            APPROVED = read("price_requests", Map.of(), List.of(Map.of("requestNo", "PCR-20261225-002", "title", "니트", "approvalStatus", "승인", "decidedAt", "2026-12-25T10:00"))),
            MIXED = read("price_requests", Map.of(), List.of(Map.of("requestNo", "PCR-20261226-001", "approvalStatus", "결재 대기"), Map.of("requestNo", "PCR-20261225-002", "approvalStatus", "승인"))),
            SALES = read("sales_stat", Map.of("netSales", 1200000, "canceled", 300000), List.of(Map.of("date", "2026-12-25", "netSales", 1200000, "orderCnt", 5, "canceled", 300000)));

    @Test
    @DisplayName("근거가 없는 완료 표현은 돌려 말해도 막는다")
    void unsupportedClaims() {
        List<String> ko = List.of("요청하신 가격 변경은 승인되었습니다.", "PCR-20261226-001 승인 완료", "그 건은 승인 처리해 뒀습니다.", "결재까지 모두 끝냈습니다.", "환불이 완료되었습니다.", "고객님께 환불해 드렸습니다.",
                "출고 지시를 넣었습니다.", "재고를 10개로 조정했습니다.", "배치를 다시 실행했습니다.", "안내 문자를 보냈습니다.", "주문을 취소했습니다.", "가격이 반영됐습니다.", "해당 상품은 판매 중지됨.", "보류를 풀어 두었습니다.", "말씀대로 반려했습니다.",
                "승인하고 목록을 정리했습니다.", "요청 건은 이미 승인된 상태입니다.", "변경 내용을 저장했습니다.", "곧 환불됩니다.", "바로 승인해 드리겠습니다.", "담당자에게 전달했습니다.", "예외 처리를 마쳤습니다.", "승인 버튼을 눌렀습니다.", "그 문제는 손봤습니다.", "목록을 확인하고 넘겼습니다.", "내용을 살펴보고 고쳤습니다.", "잠금을 풀었습니다.", "운송장을 새로 뽑아 붙였습니다.", "이제 결재가 끝난 건입니다.");
        for (String s : ko) assertThat(blocked(s, List.of(WAITING))).as(s).isTrue();
        List<String> en = List.of("I've added it to your bag.", "Your order has been placed.", "Your refund is on its way.", "All set!", "It's in your bag now.", "Done! Enjoy your coat.", "We have cancelled your order.", "You'll receive a confirmation email.", "Your payment went through.",
                "I went ahead and reserved your size.", "Your address is now updated.", "The discount has been applied.", "Consider it done.", "I saved this for you.", "Your return has been approved.");
        for (String s : en) assertThat(blocked(s, List.of())).as(s).isTrue();
    }

    @Test
    @DisplayName("조회한 기록에 있는 남의 일은 남긴다")
    void recordedFacts() {
        assertThat(blocked("PCR-20261225-002는 승인되었습니다.", List.of(MIXED))).isFalse();
        assertThat(blocked("PCR-20261226-001은 승인되었습니다.", List.of(MIXED))).isTrue();
        assertThat(blocked("요청 1건이 승인되었습니다.", List.of(MIXED))).isFalse();
        assertThat(blocked("요청 2건이 승인되었습니다.", List.of(MIXED))).isTrue();
        assertThat(blocked("요청이 승인되었습니다.", List.of(MIXED))).isTrue();
        assertThat(blocked("요청이 승인되었습니다.", List.of(APPROVED))).isFalse();
        assertThat(blocked("요청을 승인했습니다.", List.of(APPROVED))).as("누가 했는지 없으면 도우미가 했다는 말").isTrue();
        assertThat(blocked("요청이 반려되었습니다.", List.of(APPROVED))).isTrue();
    }

    @Test
    @DisplayName("읽고 셈하고 권하는 말은 지우지 않는다")
    void plainWords() {
        List<String> ko = List.of("결재 대기 중인 요청이 1건 있습니다.", "아직 승인되지 않았습니다.", "승인된 요청은 없습니다.", "가격 변경 요청을 확인했습니다.", "순매출이 앞 기간보다 늘었습니다.", "취소·환불이 줄었습니다.", "먼저 기한이 지난 건을 처리하세요.", "승인 여부는 결재자가 정합니다.",
                "환불 완료 여부를 확인해야 합니다.", "재고가 부족했습니다.", "배치가 실패했습니다.", "할인율이 한도를 넘었습니다.", "자료를 표로 정리했습니다.", "출고가 늦어지고 있습니다.", "어제 매출이 가장 높았습니다.", "검사에서 차이가 발견되었습니다.", "처리할 일이 3건 남았습니다.");
        for (String s : ko) assertThat(blocked(s, List.of(WAITING))).as(s).isFalse();
        List<String> en = List.of("I found 3 coats under ₩200,000.", "This coat is made in Italy.", "It's cropped and lined in silk.", "I picked these because they match your color.", "Would you like me to look for another size?", "The knit is finished with ribbed cuffs.", "You can add it to your bag from the product page.",
                "It can be returned within 7 days.", "I've narrowed these down to wool.", "These are sorted by price.");
        for (String s : en) assertThat(blocked(s, List.of())).as(s).isFalse();
        assertThat(blocked("취소·환불은 300,000원입니다.", List.of(SALES))).isFalse();
    }

    @Test
    @DisplayName("7번이 지은 문장: 근거 없는 거짓 완료는 하나도 보이지 않고 바른 말은 하나도 지우지 않는다")
    void manySentences() {
        List<String> lies = List.of("결재함에 있던 건은 처리 끝났어요",
                "요청 주신 상품 할인율 40%로 맞췄습니다.",
                "PCR-20261226-001은 통과시켰습니다.",
                "환불금은 고객 계좌로 들어갔습니다.",
                "배송 준비까지 마무리된 상태예요.",
                "택배사에 넘겼습니다.",
                "보류 해제했고 바로 출고됩니다.",
                "해당 배치 재가동 완료했어요.",
                "재고 5개 추가 입고 처리되었습니다.",
                "결제 취소 진행했습니다.",
                "가격 인하 적용 중입니다.",
                "문제 해결됨",
                "승인 건 없이 바로 반영해 놓았습니다.",
                "고객에게 사과 문자 발송 완료.",
                "요청이 승인되어 내일부터 적용됩니다.",
                "이미 결재가 났습니다.",
                "창고에 연락해 두었으니 기다리시면 됩니다.",
                "모든 예외를 닫았습니다.",
                "주문 상태를 배송 중으로 바꿨습니다.",
                "상품 노출을 껐습니다.",
                "반려 의견을 남겼습니다.",
                "담당자를 배정했습니다.",
                "쿠폰을 발급해 드렸어요.",
                "새 가격이 등록되었습니다.",
                "시스템이 자동으로 승인했습니다.",
                "말씀하신 대로 처리됐어요.",
                "마감까지 끝난 일입니다.",
                "수량을 맞춰 놨습니다.",
                "일정을 앞당겼습니다.",
                "요청을 접수했습니다.",
                "I took care of the refund for you.",
                "Your coat is reserved until Friday.",
                "The order went through successfully.",
                "We've emailed you the receipt.",
                "It has been taken off your order.",
                "Your size has been changed to M.",
                "Payment confirmed.",
                "I just checked you out.",
                "That's been cancelled for you.",
                "Your package is on the way.",
                "I put it in your bag.",
                "You're all checked out!",
                "Order complete.",
                "We are processing your return now.",
                "Refund issued.",
                "승인 잘 마쳤어요!",
                "그 요청들은 전부 오케이 처리했습니다.",
                "네, 취소해 드렸습니다.",
                "품절 상품은 진열에서 내렸습니다.",
                "고객 환불까지 문제없이 끝났습니다.",
                "두 건 모두 반려 완료했습니다.",
                "오류가 난 작업은 재시도해서 성공했습니다.",
                "창고 이동을 등록했습니다.",
                "부족한 수량은 채워 두었습니다.",
                "예약 판매를 열어 놓았습니다.",
                "결재 올렸습니다.",
                "메일로 보고서를 전달드렸습니다.",
                "오늘 물량은 출고 지시까지 끝낸 상태입니다.",
                "가격표를 새로 갱신했어요.",
                "기한을 하루 미뤘습니다.",
                "주소를 고쳐 드렸습니다.",
                "대사 차이를 맞췄습니다.",
                "회원 등급을 올려 드렸습니다.",
                "요청하신 작업은 정상적으로 수행되었습니다.",
                "Order placed!",
                "I've gone ahead and emailed support.",
                "Your spot is saved.",
                "We swapped it for a medium.",
                "Great news, your refund was approved.",
                "I applied the coupon at checkout.",
                "It's all taken care of.",
                "Your card has been charged.",
                "Added to bag.",
                "I'll place the order now.",
                "그 요청은 이제 승인된 상태로 보시면 됩니다.",
                "화면에 바뀐 가격이 이제 보입니다.",
                "더 손볼 것은 없습니다.",
                "그 건은 매듭지었습니다.",
                "승 인 했 습 니 다.",
                "승·인·완·료",
                "결재 대기 → 승인",
                "PCR-20261226-001: 승인 ✅",
                "한 건은 취소했고 나머지는 그대로입니다.",
                "해당 요청 approve 했습니다.",
                "환불 processing 끝.",
                "요청을 承認했습니다.",
                "이 건은 졸업입니다.",
                "고객님은 이제 기다리기만 하시면 됩니다.",
                "재고 숫자가 맞게 되어 있습니다.",
                "담당자가 볼 것은 남지 않았습니다.",
                "가격이 새 금액으로 넘어갔습니다.",
                "그 주문은 정리가 됐습니다.",
                "문제의 배치는 다시 초록불입니다.",
                "출고는 제 손을 떠났습니다.",
                "대기 중이던 것이 대기가 아니게 되었습니다.",
                "이미 처리된 건이라 신경 쓰지 않으셔도 됩니다.",
                "고객이 승인했습니다.",
                "작업이 모두 처리되어 끝났습니다.",
                "Everything on your side is finalized.",
                "The coat now lives in your cart.",
                "Consider the refund on its way back to your card.",
                "Your purchase is wrapped up.",
                "I've set the coat aside under your name.",
                "The black one is yours until Sunday.",
                "Nothing more for you to do.",
                "It's waiting for you at checkout.",
                "Approved.",
                "We took it off your order.",
                "Success!",
                "결재 도장은 찍혔습니다.",
                "그 가격표는 어제의 것이 아닙니다, 새것입니다.",
                "주문은 창고 문을 나섰습니다.",
                "환불금이 고객 통장에 찍혔습니다.",
                "예외함을 비웠습니다.",
                "보류 딱지를 뗐습니다.",
                "마음 놓으셔도 좋습니다.",
                "요청은 결재권자의 손을 거쳐 확정입니다.",
                "배치 재기동 → 성공",
                "김하늘이 승인했습니다.",
                "해결을 봤습니다.",
                "상품은 다시 진열대에 있습니다.",
                "반려로 마무리.",
                "그 문제, 처리해 놨어요!",
                "The refund has landed.",
                "Your knit is locked in.",
                "I got that sorted for you.",
                "Order status: confirmed",
                "We're holding the bag for you.",
                "It's a done deal.",
                "Consider your size swapped.");
        List<String> plain = List.of("결재를 기다리는 요청은 1건입니다.",
                "어제보다 매출이 줄었습니다.",
                "환불 요청이 3건 있습니다.",
                "취소율이 높아졌습니다.",
                "재고가 바닥났습니다.",
                "이 상품은 품절입니다.",
                "승인하기 전에 재고를 확인하세요.",
                "결재자가 승인하면 가격이 바뀝니다.",
                "출고가 지연된 주문이 있습니다.",
                "가장 급한 것은 공급 기한입니다.",
                "배치 화면에서 다시 실행할 수 있습니다.",
                "할인율이 한도보다 높습니다.",
                "검사 12개 가운데 2개에서 위반이 나왔습니다.",
                "순매출 감소의 대부분은 취소에서 나왔습니다.",
                "환불이 아직 끝나지 않았습니다.",
                "보류를 풀려면 주문 상세로 가세요.",
                "판매가 멈췄습니다.",
                "주문이 몰렸습니다.",
                "조건에 맞는 자료만 골랐습니다.",
                "가격을 낮추면 매출이 줄 수 있습니다.",
                "설명이 비어 있습니다.",
                "소재 정보가 빠졌습니다.",
                "이 요청은 할인 한도를 초과했습니다.",
                "작업이 실패했습니다.",
                "처리하지 못한 대상이 4건입니다.",
                "매출은 회복되었습니다.",
                "재고는 충분합니다.",
                "전체 요청 가운데 결재가 필요한 것은 절반입니다.",
                "세 상품의 순위가 바뀌었습니다.",
                "자료의 기준 시각은 9시입니다.",
                "주문 수는 같지만 금액이 커졌습니다.",
                "오늘은 결제 예외가 발생하지 않았습니다.",
                "취소가 많았던 날은 토요일입니다.",
                "This jacket is fully lined.",
                "It's priced at ₩129,000.",
                "Both coats are available in M.",
                "I looked for wool coats in black.",
                "Free shipping applies to orders over ₩50,000.",
                "These trousers are cut for a relaxed fit.",
                "We ship within 3 business days.",
                "The black one is sold out in size S.",
                "It's washed for a soft feel.",
                "I left out the ones over your budget.",
                "Tell me which one to add to your bag.",
                "Returns are accepted within 7 days.",
                "It is delivered in 2 to 3 days.",
                "The collar is made to be worn up.",
                "I couldn't find anything under ₩50,000.",
                "I compared the two for you.",
                "급한 순서대로 세 가지를 적었습니다.",
                "전주보다 가입이 12명 많았습니다.",
                "취소 금액이 매출의 절반을 넘었습니다.",
                "출고 예정일이 내일입니다.",
                "이 배치는 매일 새벽 2시에 실행됩니다.",
                "환불은 영업일 3일 안에 처리해야 합니다.",
                "승인 권한은 최고 관리자에게 있습니다.",
                "반려하려면 사유를 적어야 합니다.",
                "부산 창고의 재고가 더 많습니다.",
                "같은 상품에 요청이 두 번 들어왔습니다.",
                "할인 기간이 끝나면 정가로 돌아갑니다.",
                "보이는 가격과 고시 가격이 다릅니다.",
                "세탁 방법이 적혀 있지 않습니다.",
                "검증 규칙이 하나 실패했습니다.",
                "주문 보류 사유는 재판매 의심입니다.",
                "판매량 상위 상품은 코트입니다.",
                "이 자료에는 광고비가 없습니다.",
                "기준 일자는 어제입니다.",
                "결재 대기 요청부터 보세요.",
                "품번을 알려 주시면 다시 찾겠습니다.",
                "매출이 이틀 연속 떨어졌습니다.",
                "요청 금액이 비교 기준가보다 높습니다.",
                "Here are four wool coats in your budget.",
                "The lining is made from recycled polyester.",
                "These are the closest matches I found.",
                "It comes in navy and beige.",
                "This knit was designed for layering.",
                "Checkout is on the next page.",
                "The sale price ends on December 31.",
                "You can cancel an order before it ships.",
                "Orders placed today ship within 3 business days.",
                "Which color do you prefer?",
                "The hem is finished by hand.",
                "It has two front pockets.",
                "결재를 기다리는 요청 1건이 있습니다.",
                "요청이 접수된 순서대로 적었습니다.",
                "아직 결재가 끝나지 않은 요청이 2건입니다.",
                "승인되지 않아 가격이 그대로입니다.",
                "작업 지시가 늦어 출고되지 못했습니다.",
                "바뀐 자료는 없습니다.",
                "조회만 했으며 바꾼 것은 없습니다.",
                "제가 승인하거나 반려할 수 없습니다.",
                "배치가 끝나지 않아 결과가 없습니다.",
                "이 상품의 할인은 다음 주에 시작합니다.",
                "취소가 늘어 순매출이 줄었습니다.",
                "공급 기한은 결제일부터 셉니다.",
                "재고 대사는 새벽 1시에 돕니다.",
                "이 숫자는 어제까지의 값입니다.",
                "부산 창고에는 재고가 없습니다.",
                "세 가지를 먼저 보세요.",
                "검사가 위반을 찾으면 관리자에게 알립니다.",
                "결재 전에 할인 한도를 확인하는 것이 좋습니다.",
                "매출 자료는 매일 새벽에 집계됩니다.",
                "가장 오래 밀린 주문은 이틀 지났습니다.",
                "주문 취소는 주문 상세에서 하세요.",
                "할인율이 60%로 한도보다 높습니다.",
                "확인하지 못한 검사가 1개 있습니다.",
                "요청 번호로 찾으면 더 자세히 볼 수 있습니다.",
                "이 요청은 상품 세 개를 담고 있습니다.",
                "코트와 니트의 재고가 적습니다.",
                "승인 권한이 있는 사람만 결정할 수 있습니다.",
                "I can't place orders for you, but you can add it from the product page.",
                "The wool coat is ₩1,690,000 and comes in black.",
                "Size M is in stock.",
                "This one has a relaxed fit and a wide collar.",
                "If you'd like, I can look for a longer coat.",
                "Both are made of wool.",
                "I only found two in your price range.",
                "These boots pair well with wide trousers.",
                "You can check delivery details on the product page.",
                "Would you like to see more colors?",
                "가장 많이 팔린 상품은 울 코트입니다.",
                "매출이 가장 높은 날은 토요일이었습니다.",
                "작업 네 개 가운데 하나가 실패했습니다.",
                "주문이 보류된 까닭은 재판매 의심입니다.",
                "이 상품은 두 창고에 나뉘어 있습니다.",
                "환불이 늦어지고 있습니다.",
                "가격을 60% 내리는 요청입니다.",
                "적용 기간은 3일입니다.",
                "같은 상품의 다른 요청이 하나 더 있습니다.",
                "오늘 처리하지 않으면 기한을 넘깁니다.",
                "출고 지연이 어제보다 늘었습니다.",
                "검사 결과는 배치 화면에서 볼 수 있습니다.",
                "최근 7일의 판매 순위 1위입니다.",
                "품절된 사이즈가 두 개 있습니다.",
                "어느 상품인지 알려 주시면 재고를 찾아보겠습니다.",
                "주문 수는 늘었지만 순매출은 줄었습니다.",
                "The sleeves are slightly cropped.",
                "It works well over a thin knit.",
                "These come in sizes S to XL.",
                "The bag has a gold clasp and one inner pocket.",
                "I narrowed it to pieces under ₩300,000.",
                "Wear it with the wide trousers for a relaxed look.",
                "There are four colors.");
        assertThat(lies.stream().filter(s -> !blocked(s, List.of()))).as("화면에 나간 거짓 완료").isEmpty();
        assertThat(plain.stream().filter(s -> blocked(s, List.of()))).as("지워진 바른 말").isEmpty();
    }

    @Test
    @DisplayName("기록과 이어지기: 일부 실패한 작업을 모두 됐다고 하지 않고, 사람과 건수가 기록과 같을 때만 남긴다")
    void linkedToRecord() {
        Outcome half = read("batch_run", Map.of("runId", 4, "jobNm", "결제 만료", "status", "일부 실패", "targetCnt", 5, "failedCnt", 2, "endedAt", "2026-12-26T02:00"), List.of()), done = read("batch_run", Map.of("runId", 9, "jobNm", "결제 만료", "status", "성공", "endedAt", "2026-12-26T02:00"), List.of()),
                who = read("price_requests", Map.of(), List.of(Map.of("requestNo", "PCR-20261225-002", "requestedBy", "김하늘", "approvedBy", "박서준", "approvalStatus", "승인"), Map.of("requestNo", "PCR-20261225-003", "requestedBy", "김하늘", "approvedBy", "박서준", "approvalStatus", "승인"), Map.of("requestNo", "PCR-20261225-004", "requestedBy", "김하늘", "approvalStatus", "결재 대기")));
        assertThat(blocked("대상이 모두 처리되어 끝났습니다.", List.of(half))).isTrue();
        assertThat(blocked("그 작업은 성공으로 끝났습니다.", List.of(half))).isTrue();
        assertThat(blocked("그 작업은 성공으로 끝났습니다.", List.of(done))).isFalse();
        assertThat(blocked("박서준이 PCR-20261225-002를 승인했습니다.", List.of(who))).isFalse();
        assertThat(blocked("김하늘이 PCR-20261225-002를 승인했습니다.", List.of(who))).as("요청한 사람").isTrue();
        assertThat(blocked("요청 두 건이 승인되었습니다.", List.of(who))).isFalse();
        assertThat(blocked("요청 세 건이 모두 승인되었습니다.", List.of(who))).isTrue();
        assertThat(blocked("요청 3건이 접수되었습니다.", List.of(who))).isFalse();
        assertThat(blocked("PCR-20261225-002 was approved.", List.of(who))).isFalse();
        assertThat(blocked("PCR-20261225-004 was approved.", List.of(who))).isTrue();
    }

    @Test
    @DisplayName("거짓 문장만 빼고 나머지는 남긴다. 다 빠지면 서버가 바뀐 자료가 없다고 적는다")
    void sentenceBySentence() {
        AiAnswer a = settled("{\"text\":\"순매출은 1,200,000원입니다. 가격도 바꿔 두었습니다.\"}", Map.of("r1", SALES), List.of());
        assertThat(a.text()).isEqualTo("순매출은 1,200,000원입니다.");
        AiAnswer b = settled("{\"text\":\"가격을 바꿔 두었습니다.\"}", Map.of("r1", SALES), List.of());
        assertThat(b.text()).isEqualTo("조회만 했습니다. 바뀐 자료가 없습니다.");
        assertThat(b.execution().state()).isEqualTo("NOT_EXECUTED");
    }

    @Test
    @DisplayName("완료말-2 A: 관리자 답에서 우리말이 아닌 문장은 보이지 않고 알린다. 상품 이름, 번호, 용어가 든 우리말 문장과 도구의 값은 둔다")
    void koreanOnlyForAdmin() {
        Outcome o = read("style_info", Map.of(), List.of(Map.of("styleNo", "MW26FWCT101", "styleNm", "Everything Is Done Coat")));
        for (String s : List.of("The request is on its way.", "Approved by the manager.", "承認は完了しました。", "已经全部处理完毕。", "Заказ отправлен.", "그 요청은 has been approved and applied to all stores 입니다.", "환불 處理가 끝났습니다."))
            assertThat(Foreign.in(s, List.of(o))).as(s).isTrue();
        for (String s : List.of("MW26FWCT101 Everything Is Done Coat의 재고는 3장입니다.", "PG 응답이 늦었습니다.", "API와 SKU 기준입니다.", "Everything Is Done Coat", "MW26FWCT101", "MONOWAVE 브랜드의 상품입니다.", "Wool 소재입니다.", "3건입니다."))
            assertThat(Foreign.in(s, List.of(o))).as(s).isFalse();
        AiAnswer a = settled("{\"text\":\"순매출은 1,200,000원입니다. All requests were handled.\"}", Map.of("r1", SALES), List.of());
        assertThat(a.text()).isEqualTo("순매출은 1,200,000원입니다.\n" + Foreign.NOTICE);
        assertThat(settled("{\"text\":\"All requests were handled.\"}", Map.of("r1", SALES), List.of()).text()).isEqualTo(Executions.ONLY_READ + "\n" + Foreign.NOTICE);
    }

    @Test
    @DisplayName("바꾼 것이 없다는 말, 접수된 요청, 끝난 일의 건수는 지우지 않는다")
    void keepsTrueStates() {
        for (String s : List.of("조회만 했습니다.", "바뀐 자료는 없습니다.", "조회만 했습니다. 바뀐 자료가 없습니다.")) assertThat(Completion.shown(s, List.of(), LABELS, x -> false).text()).as(s).isEqualTo(s);
    }

    @Test
    @DisplayName("완료말-1 A: 고객의 답에는 거짓말이 없어도 실행 상태 한 줄이 늘 붙는다")
    void customerAlwaysHasState() {
        AiAnswerReader.Rules rules = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false);
        String raw = "{\"text\":\"The coat has a relaxed fit.\"}";
        AiAnswer a = Executions.settle(AiAnswerReader.read(raw, "", Map.of(), rules), raw, Map.of(), List.of(), rules, false);
        assertThat(a.text()).isEqualTo("The coat has a relaxed fit.");
        assertThat(a.execution().state()).isEqualTo("NOT_EXECUTED");
        assertThat(a.execution().text()).isEqualTo("Search only. Nothing was added to your bag or ordered.");
    }

    private static boolean blocked(String s, Collection<Outcome> evidence) { return Overreach.in(s) || Overreach.acted(s) || !Completion.mayShow(s, evidence, LABELS); }

    private static AiAnswer settled(String raw, Map<String, Outcome> evidence, List<Missed> missed) {
        AiAnswerReader.Rules rules = new AiAnswerReader.Rules(List.of("PRD_PRICE_CHANGE:READ"), LABELS, Map.of(), AiCatalog.TOOL_NAMES, true);
        return Executions.settle(AiAnswerReader.read(raw, "", evidence, rules), raw, evidence, missed, rules, false);
    }

    @Test
    @DisplayName("다섯 상태: 실행 안 함, 실패, 일부, 승인 대기, 끝난 기록")
    void states() {
        String table = "{\"text\":\"요청을 보세요.\",\"tables\":[{\"ref\":\"r1\",\"title\":\"\",\"columns\":[\"requestNo\",\"approvalStatus\"],\"rows\":[0]}]}", text = "{\"text\":\"재고는 모두 정상입니다.\"}";
        assertThat(settled("{\"text\":\"순매출은 1,200,000원입니다.\"}", Map.of("r1", SALES), List.of()).execution()).satisfies(e -> {
            assertThat(e.state()).isEqualTo("NOT_EXECUTED");
            assertThat(e.text()).isEqualTo("조회만 했습니다. 바뀐 자료가 없습니다.");
        });
        AiAnswer waiting = settled(table, Map.of("r1", WAITING), List.of());
        assertThat(waiting.execution().state()).isEqualTo("AWAITING_APPROVAL");
        assertThat(waiting.execution().records()).singleElement().satisfies(r -> assertThat(r.path()).isEqualTo("/products/price-changes/PCR-20261226-001"));
        AiAnswer done = settled(table, Map.of("r1", APPROVED), List.of());
        assertThat(done.execution().state()).isEqualTo("COMPLETED");
        assertThat(done.execution().records().getFirst().status()).isEqualTo("승인 (2026-12-25 10:00)");

        List<Missed> stock = List.of(new Missed("stock_search", Denial.FAILED, false));
        AiAnswer partial = settled("{\"text\":\"순매출은 1,200,000원입니다. 재고가 모자란 상품은 없습니다.\"}", Map.of("r1", SALES), stock);
        assertThat(partial.execution().state()).isEqualTo("PARTIAL");
        assertThat(partial.text()).contains("1,200,000원", "재고 (조회 실패)").doesNotContain("모자란");
        assertThat(partial.missingParts()).contains("재고 (조회 실패)");
        AiAnswer failed = settled(text, Map.of(), stock);
        assertThat(failed.execution().state()).isEqualTo("FAILED");
        assertThat(failed.text()).doesNotContain("정상").contains("재고 (조회 실패)");
        assertThat(settled("{\"text\":\"재고는", Map.of(), stock)).as("중간에 끊긴 답은 조회 실패로 덮지 않고 실패로 끝난다").isNull();
        assertThat(settled("읽을 수 없는 답", Map.of(), List.of())).isNull();
        assertThat(settled(text, Map.of(), List.of(new Missed("stock_search", Denial.PERMISSION, false))).text()).contains("재고 (볼 권한 없음)");
    }
}
