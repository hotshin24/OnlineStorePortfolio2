package com.shop.ai.run;

import com.shop.ai.model.AiModelSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.LocalDateTime;

/**
 * AI 설정. 하루 횟수와 금액, 본문 보관 기간은 공통코드 AI_POLICY에서 읽는다 (AI-80 A, AI-83 A).
 *
 * @param environmentNm       사용량 화면에 보일 이 서버의 이름 (예: 로컬 데모). DB마다 사용액이 따로라 어느 것인지 알린다
 * @param testRecordsDir      가상 고객 시험 기록 폴더 (4번 도구의 runs). 읽기만 한다. 비우면 기록 없이 실행 상태만 보인다
 * @param spendLimitClearedAt 업체 지출 한도로 막힌 접수를 푸는 때. 이 시각보다 뒤에 지출 한도로 끝난 실행이 있으면 새 접수를 받지 않는다.
 *                            막힘을 실행 행에서 읽으므로 서버를 다시 켜도 그대로 막혀 있다 (인계 12-5)
 * @param customerOpen        실제 모델을 고객에게 연다. 기본은 닫힘: 글자를 걸러 내는 것만으로 개인정보가 나가지 않는다고 볼 수 없어, 검증이 끝나기 전에는 가짜 모델과 가상 자료로만 보인다 (12-25 13:03 답 4항)
 * @param photoExternalEnabled 고객 사진을 실제 업체에 보내도 되는지. 법무 확인 전에는 켜지 않는다: 꺼져 있으면 가짜 모델에서만 사진을 받는다 (사용자 12-25)
 * @param finderServerText 고객 상품 찾기를 서버의 문장과 카드로만 답한다 (찾기글-1 A). 발표 전 임시 안정화 정책이다: 끄면 거른 모델의 글이 나간다
 * @param hiddenChats     1:1로 부를 수 없게 숨긴 도우미의 코드 (관리자글-1 A). 발표 전 임시 안정화 정책이다. 비우거나 빠뜨린 값은 {@link #closed()}가 닫힌 쪽으로 정한다. 운영 회의실은 숨긴 도우미도 부른다: 회의실의 글은 서버가 쓴다
 *                        발표 뒤의 개선 과제는 STB-165
 * @param limitNotice     금액이나 횟수의 한도에 닿아 받지 않거나 멈췄을 때 관리자에게 보일 말. 비우면 까닭을 말하지 않는다. 한도를 정해 두고 실제 모델을 시험하는 자리에서만 적는다
 * @param voiceServerText 음성 쇼핑을 서버의 문장과 카드로만 답한다. 기본 true이며 고객 공개 설정과는 별개다
 * @param photoOpen       고객의 사진 검색을 연다. false면 가짜 모델이어도 목록과 접수에서 빠진다. 실제 업체로 사진을 보내는 것은 photoExternalEnabled가 따로 막는다
 */
@ConfigurationProperties("shop.ai")
public record AiProperties(@DefaultValue AiModelSettings model, @DefaultValue("local") String applicationVersion, String environmentNm, String testRecordsDir,
                           LocalDateTime spendLimitClearedAt, String customerOpen, @DefaultValue("false") boolean photoExternalEnabled,
                           @DefaultValue("true") boolean finderServerText, @DefaultValue java.util.List<String> hiddenChats, String limitNotice, @DefaultValue("true") boolean photoOpen, @DefaultValue("true") boolean voiceServerText) {

    public AiProperties(AiModelSettings model, String applicationVersion, String environmentNm, String testRecordsDir, LocalDateTime spendLimitClearedAt, String customerOpen, boolean photoExternalEnabled,
                        boolean finderServerText, java.util.List<String> hiddenChats, String limitNotice, boolean photoOpen) {
        this(model, applicationVersion, environmentNm, testRecordsDir, spendLimitClearedAt, customerOpen, photoExternalEnabled, finderServerText, hiddenChats, limitNotice, photoOpen, true);
    }

    @org.springframework.boot.context.properties.bind.ConstructorBinding
    public AiProperties {}

    public AiProperties(AiModelSettings model, String applicationVersion, String environmentNm, String testRecordsDir, LocalDateTime spendLimitClearedAt, String customerOpen, boolean photoExternalEnabled,
                        boolean finderServerText, java.util.List<String> hiddenChats, String limitNotice) {
        this(model, applicationVersion, environmentNm, testRecordsDir, spendLimitClearedAt, customerOpen, photoExternalEnabled, finderServerText, hiddenChats, limitNotice, true);
    }

    public AiProperties(AiModelSettings model, String applicationVersion, String environmentNm, String testRecordsDir, LocalDateTime spendLimitClearedAt, String customerOpen, boolean photoExternalEnabled) {
        this(model, applicationVersion, environmentNm, testRecordsDir, spendLimitClearedAt, customerOpen, photoExternalEnabled, true, java.util.List.of(), null);
    }

    /** 모델의 글이 그대로 나와 아직 열지 않는 고객 도우미 (STB-165). 기본 숨김에 포함한다 */
    public static final java.util.List<String> NOT_READY = java.util.List.of("STYLIST", "VOICE_SHOPPING", "SIZE_HELPER");
    /** 숨김 목록이 비었을 때 숨기는 것. application.yml의 기본값과 같다 */
    public static final java.util.List<String> HIDDEN = java.util.List.of("OPERATIONS_ASSISTANT", "SALES_ANALYST", "DAILY_CHECK_EXPLAINER", "BUSINESS_SIMULATOR", "PRODUCT_DRAFT", "STYLIST", "VOICE_SHOPPING", "SIZE_HELPER");

    /**
     * 서버가 실제로 쓰는 숨김. 비었거나 잘못 적은 배포 설정은 기본 숨김을 유지한다. 유효한 목록은 적은 도우미만 숨긴다. 모르는 이름이 있으면(철자가 틀림, "none") 잘못 적은 것으로 보고 기본값도 함께 숨긴다.
     * "NONE"은 FAKE 모델 시험에서만 허용한다. 실제 모델에서는 기본 숨김을 유지한다
     * @param known 이 서버가 아는 도우미의 코드
     */
    AiProperties closed(java.util.Set<String> known) {
        java.util.List<String> hide = model != null && model.mode() == AiModelSettings.Mode.FAKE && hiddenChats.equals(java.util.List.of("NONE")) ? java.util.List.of()
                : java.util.stream.Stream.concat(hiddenChats.stream(), (hiddenChats.isEmpty() || !known.containsAll(hiddenChats) ? HIDDEN : java.util.List.<String>of()).stream()).distinct().toList();
        return new AiProperties(model, applicationVersion, environmentNm, testRecordsDir, spendLimitClearedAt, customerOpen, photoExternalEnabled, finderServerText, hide, limitNotice, photoOpen, voiceServerText);
    }

    /** 글자 그대로 "true"일 때만 연다. 없거나, 비었거나, "yes"나 "TRUE "처럼 다르게 적으면 닫혀 있다 */
    public boolean openToCustomers() { return "true".equals(customerOpen); }
}
