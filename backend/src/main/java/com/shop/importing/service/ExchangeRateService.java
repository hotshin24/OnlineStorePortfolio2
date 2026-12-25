package com.shop.importing.service;

import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.importing.domain.ExchangeRateRow;
import com.shop.importing.mapper.ExchangeRateMapper;
import com.shop.sourcing.service.SourcingQueryService.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * 환율 (생산·소싱 WC-232 A, WC-413 A). 고시한 숫자와 고시 단위를 그대로 두고, 쓰는 쪽은 1단위당 값을 복사해 간다. 그래서 고시를 바로잡아도 이미 확정한 거래는 바뀌지 않는다.
 * <ul>
 *   <li>손으로 넣은 환율은 다른 관리자가 확인하기 전까지 쓰지 않는다. 스스로 가져오는 배치는 두지 않는다 (가져올 곳을 정하지 않음).</li>
 *   <li>틀린 고시는 고치지 않고 정정 행을 넣는다. 정정도 확인을 거쳐야 앞의 것을 대신한다.</li>
 *   <li>매매기준율은 하루, 과세환율은 7일까지. 같은 통화와 유형의 기간은 겹치지 못한다: 이름 잠금 뒤 확인하고 매일 검증이 다시 본다.</li>
 *   <li>엔과 동은 100단위 고시, 나머지는 1단위.</li>
 * </ul>
 */
@Service
public class ExchangeRateService {

    /** 거래에 복사할 환율. perUnit은 통화 1단위당 원화(소수 6자리) */
    public record Applied(long exchangeRateId, BigDecimal perUnit, LocalDate noticeDt) {}

    static final int BASE_MAX_AGE_DAYS = 10;
    public static final Set<String> CURRENCIES = Set.of("USD", "CNY", "VND", "EUR", "JPY");
    static final Set<String> PER_100 = Set.of("JPY", "VND");

    private final ExchangeRateMapper mapper;
    private final NamedLock names;
    private final Clock clock;

    public ExchangeRateService(ExchangeRateMapper mapper, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.names = names;
        this.clock = clock;
    }

    @Transactional
    public long register(String currencyCd, String typeCd, LocalDate startDt, LocalDate endDt, LocalDate noticeDt, BigDecimal value) {
        if (currencyCd == null || !CURRENCIES.contains(currencyCd)) throw invalid("통화는 USD, CNY, VND, EUR, JPY입니다.");
        boolean customs = "CUSTOMS_RATE".equals(typeCd);
        if (!customs && !"BASE_RATE".equals(typeCd)) throw invalid("환율 유형은 매매기준율(BASE_RATE)이나 과세환율(CUSTOMS_RATE)입니다.");
        if (startDt == null) throw invalid("적용 시작 일자가 필요합니다.");
        LocalDate end = endDt != null ? endDt : customs ? startDt.plusDays(6) : startDt;
        if (end.isBefore(startDt) || ChronoUnit.DAYS.between(startDt, end) > (customs ? 6 : 0)) throw invalid(customs ? "과세환율의 적용 기간은 7일까지입니다." : "매매기준율은 하루씩 넣습니다.");
        if (noticeDt == null || noticeDt.isAfter(startDt)) throw invalid("고시 일자는 적용 시작일이나 그 전이어야 합니다.");
        if (noticeDt.isAfter(LocalDate.now(clock))) throw invalid("아직 고시하지 않은 환율은 넣을 수 없습니다.");
        value(value);
        names.lock(List.of("EXCHANGE_RATE:" + currencyCd + ":" + typeCd));
        if (!mapper.findOverlapping(currencyCd, typeCd, startDt, end).isEmpty()) throw conflict("이 기간의 환율이 이미 있습니다. 틀렸으면 정정하세요.");
        ExchangeRateRow r = new ExchangeRateRow();
        r.currencyCd = currencyCd;
        r.exchangeRateTypeCd = typeCd;
        r.applyStartDt = startDt;
        r.applyEndDt = end;
        r.rateNoticeDt = noticeDt;
        r.exchangeRateVal = value;
        r.rateUnitQty = PER_100.contains(currencyCd) ? 100 : 1;
        r.rateSourceCd = customs ? "CUSTOMS_NOTICE" : "BANK_NOTICE";
        r.rateInputMethodCd = "MANUAL";
        mapper.insert(r);
        return r.exchangeRateId;
    }

    /** 정정 행을 넣는다. 확인을 마치기 전까지는 앞의 것을 계속 쓴다 */
    @Transactional
    public long correct(long id, BigDecimal value, LocalDate noticeDt, String reason) {
        ExchangeRateRow o = lock(id);
        if (mapper.findCorrectionOf(id) != null) throw conflict("이미 정정한 환율입니다. 마지막 정정 행에서 고쳐 주세요.");
        value(value);
        String why = reason == null ? "" : reason.strip();
        if (why.isEmpty() || why.length() > 167) throw invalid("정정 사유는 1~167자입니다.");
        LocalDate notice = noticeDt == null ? o.rateNoticeDt : noticeDt;
        if (notice.isAfter(o.applyStartDt)) throw invalid("고시 일자는 적용 시작일이나 그 전이어야 합니다.");
        if (value.compareTo(o.exchangeRateVal) == 0 && notice.equals(o.rateNoticeDt)) throw invalid("바뀐 값이 없습니다.");
        ExchangeRateRow r = new ExchangeRateRow();
        r.currencyCd = o.currencyCd;
        r.exchangeRateTypeCd = o.exchangeRateTypeCd;
        r.applyStartDt = o.applyStartDt;
        r.applyEndDt = o.applyEndDt;
        r.rateNoticeDt = notice;
        r.exchangeRateVal = value;
        r.rateUnitQty = o.rateUnitQty;
        r.rateSourceCd = o.rateSourceCd;
        r.rateInputMethodCd = "MANUAL";
        r.correctedExchangeRateId = id;
        r.correctionReasonCn = why;
        mapper.insert(r);
        return r.exchangeRateId;
    }

    /** 넣은 사람이 아닌 관리자가 고시와 맞춰 보고 확인한다 */
    @Transactional
    public void verify(long adminUserId, long id) {
        ExchangeRateRow r = lock(id);
        if (r.verifiedAt != null) throw conflict("이미 확인한 환율입니다.");
        if (mapper.findCorrectionOf(id) != null) throw conflict("정정한 환율은 확인하지 않습니다. 정정 행을 확인하세요.");
        if (r.getCreatedByTypeCd() == com.shop.common.actor.ActorType.ADMIN && String.valueOf(adminUserId).equals(r.getCreatedBy())) throw conflict("내가 넣은 환율은 다른 관리자가 확인해야 합니다.");
        r.verifiedByAdminUserId = adminUserId;
        r.verifiedAt = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        mapper.verify(r);
    }

    /** 그날 쓸 환율. 없거나 확인하기 전이면 409 EXCHANGE_RATE_NOT_READY */
    public Applied require(String currencyCd, String typeCd, LocalDate dt) {
        ExchangeRateRow r = mapper.findEffective(currencyCd, typeCd, dt);
        if (r == null) throw new BusinessException(ErrorCode.EXCHANGE_RATE_NOT_READY, dt + "에 쓸 " + currencyCd + ("CUSTOMS_RATE".equals(typeCd) ? " 과세환율" : " 매매기준율") + "이 없거나 아직 확인하지 않았습니다.");
        return new Applied(r.exchangeRateId, perUnit(r), r.rateNoticeDt);
    }

    /**
     * 그날 쓸 매매기준율. 은행이 쉬는 날에는 고시가 없으므로 그 전의 가장 가까운 고시를 쓴다. 열흘보다 오래된 것은 쓰지 않는다(연휴보다 길면 넣는 일을 잊은 것이다).
     * 발주 확정, 출항, 외화 입고, 부대비 청구가 쓴다. Applied.noticeDt가 쓴 고시 일자다
     */
    public Applied base(String currencyCd, LocalDate dt) {
        ExchangeRateRow r = mapper.findLatestBase(currencyCd, dt.minusDays(BASE_MAX_AGE_DAYS), dt);
        if (r == null) throw new BusinessException(ErrorCode.EXCHANGE_RATE_NOT_READY, dt + " 전 " + BASE_MAX_AGE_DAYS + "일 안에 확인한 " + currencyCd + " 매매기준율이 없습니다.");
        return new Applied(r.exchangeRateId, perUnit(r), r.rateNoticeDt);
    }

    private static BigDecimal perUnit(ExchangeRateRow r) {
        return r.exchangeRateVal.divide(BigDecimal.valueOf(r.rateUnitQty), 6, RoundingMode.HALF_UP);
    }

    /** 통화의 소수 자리: 원·엔·동은 0, 나머지는 2 (공통코드 SOURCING_CURRENCY) */
    public static int digits(String currencyCd) {
        return Set.of("KRW", "JPY", "VND").contains(currencyCd) ? 0 : 2;
    }

    /** 거래 통화 금액 = 단가 × 수량, 통화의 소수 자리로 반올림. 발주, 매입, 원가가 같은 식을 쓴다 */
    public static BigDecimal amount(String currencyCd, BigDecimal unitPrice, BigDecimal qty) {
        return unitPrice.multiply(qty).setScale(digits(currencyCd), RoundingMode.HALF_UP);
    }

    /** 원화 금액 = 외화 × 1단위당 환율, 원 미만 반올림 */
    public static BigDecimal krw(BigDecimal foreign, BigDecimal perUnit) {
        return foreign.multiply(perUnit).setScale(0, RoundingMode.HALF_UP);
    }

    public Page list(String currencyCd, String typeCd, LocalDate from, LocalDate to, boolean unverifiedOnly, int page, int size) {
        if (page < 1 || size < 1 || size > 200) throw invalid("쪽 번호는 1부터, 한 쪽은 200개까지입니다.");
        return new Page(page, size, mapper.countRates(currencyCd, typeCd, from, to, unverifiedOnly),
                CamelRows.all(mapper.findRates(currencyCd, typeCd, from, to, unverifiedOnly, size, (long) (page - 1) * size)));
    }

    private ExchangeRateRow lock(long id) {
        ExchangeRateRow r = mapper.lock(id);
        if (r == null) throw new BusinessException(ErrorCode.EXCHANGE_RATE_NOT_FOUND, "환율이 없습니다.");
        return r;
    }

    private static void value(BigDecimal v) {
        if (v == null || v.signum() <= 0 || v.stripTrailingZeros().scale() > 4 || v.compareTo(new BigDecimal(1_000_000)) > 0) throw invalid("환율은 0보다 크고 소수 4자리까지입니다. 고시한 숫자 그대로 넣어 주세요.");
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.EXCHANGE_RATE_INPUT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.EXCHANGE_RATE_STATE_CONFLICT, m); }
}
