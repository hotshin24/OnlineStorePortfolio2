package com.shop.payment.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.domain.PgSettingRow;
import com.shop.payment.mapper.PgSettingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * PG 설정 관리: 라우팅·카드사 계약·코드 대응 행 (결제 정책명세 PG 선택·카드 가맹점 계약·코드 대응 조, 관리자 AD-54 A, 구현 IM-839 A·IM-878 A~IM-880 A).
 * <ul>
 *   <li>겹침: 라우팅은 같은 (범위, 수단, 간편결제사)에서 사용 중인 행의 같은 우선순위 기간이, 계약은 같은 카드사의 기간이 겹치면 409. 아직 행이 없어도
 *       둘이 함께 통과하지 않게 업무 키 이름 잠금을 잡고 검사한다 (PYC-105 A).</li>
 *   <li>고치기: 시작 전 행은 모두, 시작한 행은 사용 여부·우선순위·종료 일시·명세서 표시 이름·메모만. PG나 MID를 바꾸려면 끝내고 새 행을 만든다 (IM-878 A).
 *       코드 대응은 적용 기간이 없어 표준 코드·보낼 때 쓰는 값·사용 여부·메모만 고친다.</li>
 *   <li>그 수단의 유효한 라우팅이 하나도 남지 않으면 confirmLastRoute = true일 때만 저장한다 (IM-879 A).</li>
 *   <li>카드사 코드 대응을 더하거나 고치면 같은 원래 값으로 남은 결제의 카드사 코드를 채우고, 그 사유로 열린 예외를 완료한다 (PYC-185 A, IM-880 A).</li>
 *   <li>카드사 계약 행은 1차에 결제가 읽지 않는다 (PYC-101 A). 작업 로그는 컨트롤러가 남긴다.</li>
 * </ul>
 */
@Service
public class PgSettingService {

    /** 적용이 시작된 행에서 고칠 수 있는 칸 (IM-878 A) */
    private static final Set<String> STARTED_KEYS = Set.of("useYn", "prioritySn", "applyEndAt", "merchantDisplayNm", "settingMemoCn");
    private static final Map<String, Set<String>> KEYS = Map.of(
            "ROUTING", Set.of("pgCd", "useYn", "applyStartAt", "applyEndAt", "routingScopeCd", "paymentMethodCd", "easyPayProviderCd", "pgMidVal",
                    "prioritySn", "merchantDisplayNm", "settingMemoCn"),
            "CARD_CONTRACT", Set.of("useYn", "applyStartAt", "applyEndAt", "cardCompanyCd", "settlementMethodCd", "cardMerchantNo", "settingMemoCn"),
            "CODE_MAPPING", Set.of("pgCd", "useYn", "pgCodeGroupCd", "pgCodeRawVal", "standardCodeVal", "outboundUseYn", "settingMemoCn"));
    private static final Set<String> CONTROL = Set.of("expectUpdatedAt", "confirmLastRoute");
    private static final int FILL_BATCH = 500;

    private final PgSettingMapper mapper;
    private final NamedLock locks;
    private final CodeCache codes;
    private final Clock clock;

    public PgSettingService(PgSettingMapper mapper, NamedLock locks, CodeCache codes, Clock clock) {
        this.mapper = mapper;
        this.locks = locks;
        this.codes = codes;
        this.clock = clock;
    }

    /** changed: 바뀐 칸(없으면 빈 목록), filledPaymentCnt: 카드사 코드를 채운 결제 수, resolvedExceptionCnt: 함께 완료한 예외 수 */
    public record Saved(long id, List<String> changed, int filledPaymentCnt, int resolvedExceptionCnt) {}

    // ================================================================ 조회

    public List<Map<String, Object>> list(String type, String pgCd, String method, String state) {
        if (blank(type) != null && !KEYS.containsKey(type)) throw invalid("설정 유형은 ROUTING, CARD_CONTRACT, CODE_MAPPING입니다.");
        if (blank(state) != null && !Set.of("ACTIVE", "SCHEDULED", "ENDED").contains(state)) throw invalid("상태는 ACTIVE, SCHEDULED, ENDED입니다.");
        return mapper.findAll(blank(type), blank(pgCd), blank(method), blank(state), now());
    }

    public Map<String, Object> get(long id) {
        Map<String, Object> r = mapper.findOne(id, now());
        if (r == null) throw notFound();
        return r;
    }

    /** 고를 값: PG 업체와 PG 설정 코드 칸마다 공통코드 값(사용 중인 것만). 코드 대응의 표준 코드는 대응 그룹마다 */
    public Map<String, Object> options() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pgs", mapper.findPgVendors());
        Map<String, Object> cols = new LinkedHashMap<>();
        for (Map<String, Object> g : mapper.findColumnGroups()) cols.put((String) g.get("columnNm"), values((String) g.get("codeGroupCd")));
        out.put("codes", cols);
        Map<String, Object> std = new LinkedHashMap<>();
        for (String g : values("PG_CODE_GROUP").stream().map(x -> x.get(0)).toList())
            std.put(g, values(g).stream().filter(v -> !"PAYMENT_FAILURE_REASON".equals(g) || PaymentService.PG_FAILURE_REASONS.contains(v.get(0))).toList());
        out.put("standardCodes", std);
        return out;
    }

    private List<List<String>> values(String group) {
        List<List<String>> l = new ArrayList<>();
        for (CodeRows.Value v : codes.values(group).values()) if ("Y".equals(v.useYn)) l.add(List.of(v.codeCd, v.codeNm));
        return l;
    }

    // ================================================================ 등록

    @Transactional
    public Saved create(long adminUserId, String type, Map<String, Object> body) {
        return ActorContext.callAs(Actor.admin(adminUserId), () -> {
            LocalDateTime now = now();
            PgSettingRow r = new PgSettingRow();
            r.pgSettingTypeCd = type;
            read(r, body, KEYS.get(type));
            if ("ROUTING".equals(type) && r.routingScopeCd == null) r.routingScopeCd = "PAYMENT_METHOD";
            if (!"CODE_MAPPING".equals(type) && r.applyStartAt == null) r.applyStartAt = now;
            // 라우팅은 지난 시각부터 적용할 수 없다(그때 결제는 이미 다른 행을 썼다). 계약은 지난 계약일을 적을 수 있다
            if ("ROUTING".equals(type) && r.applyStartAt.isBefore(now)) throw invalid("적용 시작은 지금 이후여야 합니다.");
            if (r.applyEndAt != null && !r.applyEndAt.isAfter(now)) throw invalid("적용 종료는 지금 이후여야 합니다.");
            check(r);
            locks.lock(lockNames(r));
            checkOverlap(r);
            mapper.insert(r);
            return fill(adminUserId, r, new ArrayList<>(KEYS.get(type)), now);
        });
    }

    // ================================================================ 수정·삭제

    @Transactional
    public Saved update(long adminUserId, long id, Map<String, Object> body) {
        return ActorContext.callAs(Actor.admin(adminUserId), () -> {
            LocalDateTime now = now();
            PgSettingRow seen = mapper.lock(id);   // 업무 키를 알아내려고 먼저 읽는다. 같은 행을 고치는 요청은 여기서 줄을 선다
            if (seen == null) throw notFound();
            expect(seen, body);
            String type = seen.pgSettingTypeCd;
            PgSettingRow next = seen.copy();
            read(next, body, KEYS.get(type));
            List<String> changed = changed(seen, next);
            if (changed.isEmpty()) return new Saved(id, List.of(), 0, 0);
            boolean started = !"CODE_MAPPING".equals(type) && !seen.applyStartAt.isAfter(now);
            if (started) {
                for (String k : changed) if (!STARTED_KEYS.contains(k))
                    throw invalid("적용이 시작된 행에서는 사용 여부·우선순위·종료 일시·명세서 표시 이름·메모만 고칠 수 있습니다. 나머지를 바꾸려면 이 행을 끝내고 새 행을 만드세요. (" + k + ")");
            } else if ("ROUTING".equals(type) && next.applyStartAt.isBefore(now)) throw invalid("적용 시작은 지금 이후여야 합니다.");
            if ("CODE_MAPPING".equals(type)) for (String k : List.of("pgCd", "pgCodeGroupCd", "pgCodeRawVal"))
                if (changed.contains(k)) throw invalid("코드 대응의 PG·그룹·PG 쪽 코드는 바꿀 수 없습니다. 지우고 새로 등록하세요.");
            if (changed.contains("applyEndAt") && next.applyEndAt != null && next.applyEndAt.isBefore(now)) throw invalid("적용 종료는 지금 이후여야 합니다.");
            check(next);
            TreeSet<String> names = new TreeSet<>(lockNames(seen));
            names.addAll(lockNames(next));
            locks.lock(names);
            if ("Y".equals(next.useYn)) checkOverlap(next);
            if ("ROUTING".equals(type)) checkLastRoute(seen, next, body, now);
            mapper.update(next);
            return fill(adminUserId, next, changed, now);
        });
    }

    /** 논리 삭제 (1-5 A). 지난 결제는 값을 복사해 두어 영향이 없다 */
    @Transactional
    public void delete(long adminUserId, long id, Map<String, Object> body) {
        ActorContext.callAs(Actor.admin(adminUserId), () -> {
            LocalDateTime now = now();
            PgSettingRow r = mapper.lock(id);
            if (r == null) throw notFound();
            expect(r, body);
            locks.lock(lockNames(r));
            if ("ROUTING".equals(r.pgSettingTypeCd)) checkLastRoute(r, null, body, now);
            mapper.delete(r, "ADMIN", String.valueOf(adminUserId), now);
            return null;
        });
    }

    // ================================================================ 검사

    private void check(PgSettingRow r) {
        yn(r.useYn, "사용 여부");
        len(r.settingMemoCn, 334, "메모");
        if (r.applyEndAt != null && !r.applyEndAt.isAfter(r.applyStartAt)) throw invalid("적용 종료는 시작보다 늦어야 합니다.");
        switch (r.pgSettingTypeCd) {
            case "ROUTING" -> {
                code("PG_ROUTING_SCOPE", r.routingScopeCd, "적용 범위");
                if ("PG_WINDOW".equals(r.routingScopeCd)) {
                    if (r.paymentMethodCd != null || r.easyPayProviderCd != null) throw invalid("통합 결제창 라우팅에는 결제 수단과 간편결제사를 넣지 않습니다.");
                } else {
                    code("PAYMENT_METHOD", r.paymentMethodCd, "결제 수단");
                    if ("EASY_PAY".equals(r.paymentMethodCd) != (r.easyPayProviderCd != null)) throw invalid("간편결제는 간편결제사를 고르고, 다른 수단은 비웁니다.");
                    if (r.easyPayProviderCd != null) code("EASY_PAY_PROVIDER", r.easyPayProviderCd, "간편결제사");
                }
                pg(r.pgCd);
                need(r.pgMidVal, 50, "상점 아이디(MID)");
                len(r.merchantDisplayNm, 34, "명세서 표시 이름");
                if (r.prioritySn == null || r.prioritySn < 1 || r.prioritySn > 99) throw invalid("우선순위는 1~99입니다.");
                r.midPurposeCd = "ONE_CLICK".equals(r.paymentMethodCd) ? "BILLING" : "GENERAL";   // 원클릭 ⇔ 빌링 MID (PYC-104 A)
            }
            case "CARD_CONTRACT" -> {
                code("CARD_COMPANY", r.cardCompanyCd, "카드사");
                code("PG_SETTLEMENT_METHOD", r.settlementMethodCd, "정산 방식");
                if ("CARD_DIRECT".equals(r.settlementMethodCd)) need(r.cardMerchantNo, 20, "카드사 가맹점번호");
                else if (r.cardMerchantNo != null) throw invalid("PG 정산이면 카드사 가맹점번호를 비웁니다.");
            }
            default -> {
                pg(r.pgCd);
                code("PG_CODE_GROUP", r.pgCodeGroupCd, "대응 코드 그룹");
                need(r.pgCodeRawVal, 20, "PG 쪽 코드");
                code(r.pgCodeGroupCd, r.standardCodeVal, "표준 코드");
                if ("PAYMENT_FAILURE_REASON".equals(r.pgCodeGroupCd) && !PaymentService.PG_FAILURE_REASONS.contains(r.standardCodeVal))
                    throw invalid("PG 실패 코드에 쓸 수 없는 실패 사유입니다: " + r.standardCodeVal);
                if (r.outboundUseYn == null) r.outboundUseYn = "N";
                yn(r.outboundUseYn, "보낼 때 쓰는 값 여부");
            }
        }
    }

    private void checkOverlap(PgSettingRow r) {
        List<Long> ids = switch (r.pgSettingTypeCd) {
            case "ROUTING" -> "Y".equals(r.useYn) ? mapper.findRoutingOverlaps(r) : List.of();
            case "CARD_CONTRACT" -> "Y".equals(r.useYn) ? mapper.findContractOverlaps(r) : List.of();
            default -> mapper.findMappingDuplicates(r);
        };
        if (ids.isEmpty()) return;
        throw new BusinessException(ErrorCode.PG_SETTING_OVERLAP, switch (r.pgSettingTypeCd) {
            case "ROUTING" -> "같은 기간에 같은 우선순위를 쓰는 라우팅이 있습니다. (설정 " + ids + ")";
            case "CARD_CONTRACT" -> "같은 카드사의 계약 기간이 겹칩니다. (설정 " + ids + ")";
            default -> "이미 등록된 코드 대응입니다. 받는 코드나 보낼 때 쓰는 표준 코드가 겹칩니다. (설정 " + ids + ")";
        });
    }

    /** 지금 유효하던 행이 빠지는 시각에 그 수단의 유효한 라우팅이 하나도 없으면 확인 표시가 있어야 한다 (IM-879 A) */
    private void checkLastRoute(PgSettingRow cur, PgSettingRow next, Map<String, Object> body, LocalDateTime now) {
        if (!validAt(cur, now) || Boolean.TRUE.equals(body.get("confirmLastRoute"))) return;
        LocalDateTime gap = next == null || !validAt(next, now) ? now : next.applyEndAt;
        if (gap == null || (gap.equals(cur.applyEndAt) && "Y".equals(next.useYn))) return;   // 계속 유효하거나 종료 일시가 그대로
        if (mapper.countRoutesAt(cur, gap, cur.pgSettingId) > 0) return;
        String nm = "PG_WINDOW".equals(cur.routingScopeCd) ? "통합 결제창"
                : name("PAYMENT_METHOD", cur.paymentMethodCd) + (cur.easyPayProviderCd == null ? "" : "(" + name("EASY_PAY_PROVIDER", cur.easyPayProviderCd) + ")");
        throw new BusinessException(ErrorCode.PG_ROUTING_LAST, nm + "의 마지막 라우팅입니다. 저장하면 " + (gap.equals(now) ? "지금" : gap.toString().replace('T', ' ')) + "부터 이 수단으로 결제할 수 없습니다.");
    }

    private static boolean validAt(PgSettingRow r, LocalDateTime at) {
        return "Y".equals(r.useYn) && !r.applyStartAt.isAfter(at) && (r.applyEndAt == null || r.applyEndAt.isAfter(at));
    }

    private static List<String> lockNames(PgSettingRow r) {
        return List.of(switch (r.pgSettingTypeCd) {
            case "ROUTING" -> "PG_ROUTING:" + r.routingScopeCd + ":" + r.paymentMethodCd + ":" + r.easyPayProviderCd;
            case "CARD_CONTRACT" -> "PG_CONTRACT:" + r.cardCompanyCd;
            default -> "PG_MAPPING:" + r.pgCd + ":" + r.pgCodeGroupCd;
        });
    }

    // ================================================================ 밀린 결제 채우기 (IM-880 A)

    private Saved fill(long adminUserId, PgSettingRow r, List<String> changed, LocalDateTime now) {
        int filled = 0, resolved = 0;
        if ("CODE_MAPPING".equals(r.pgSettingTypeCd) && "CARD_COMPANY".equals(r.pgCodeGroupCd) && "Y".equals(r.useYn) && !"OTHER".equals(r.standardCodeVal)) {
            List<Long> ids = mapper.findUnmappedCardPayments(r.pgCd, r.pgCodeRawVal);
            String reason = PaymentService.cut("카드사 코드 " + r.pgCodeRawVal + " → " + name("CARD_COMPANY", r.standardCodeVal) + " 대응 등록으로 완료", 167);
            for (int i = 0; i < ids.size(); i += FILL_BATCH) {
                List<Long> part = ids.subList(i, Math.min(ids.size(), i + FILL_BATCH));
                resolved += mapper.resolveUnmapped(part, adminUserId, reason, now, r);
                filled += mapper.fillCardCompany(part, r.standardCodeVal, r);
            }
        }
        return new Saved(r.pgSettingId, changed, filled, resolved);
    }

    // ================================================================ 도우미

    private static void read(PgSettingRow r, Map<String, Object> body, Set<String> keys) {
        for (String k : body.keySet()) if (!keys.contains(k) && !CONTROL.contains(k)) throw invalid("이 유형에 없는 칸입니다: " + k);
        for (String k : keys) {
            if (!body.containsKey(k)) continue;
            Object raw = body.get(k);
            String v = raw == null || raw.toString().isBlank() ? null : raw.toString().trim();
            switch (k) {
                case "pgCd" -> r.pgCd = v;
                case "useYn" -> r.useYn = v;
                case "applyStartAt" -> r.applyStartAt = at(v, "적용 시작");
                case "applyEndAt" -> r.applyEndAt = at(v, "적용 종료");
                case "routingScopeCd" -> r.routingScopeCd = v;
                case "paymentMethodCd" -> r.paymentMethodCd = v;
                case "easyPayProviderCd" -> r.easyPayProviderCd = v;
                case "pgMidVal" -> r.pgMidVal = v;
                case "prioritySn" -> r.prioritySn = number(v);
                case "merchantDisplayNm" -> r.merchantDisplayNm = v;
                case "cardCompanyCd" -> r.cardCompanyCd = v;
                case "settlementMethodCd" -> r.settlementMethodCd = v;
                case "cardMerchantNo" -> r.cardMerchantNo = v;
                case "pgCodeGroupCd" -> r.pgCodeGroupCd = v;
                case "pgCodeRawVal" -> r.pgCodeRawVal = v;
                case "standardCodeVal" -> r.standardCodeVal = v;
                case "outboundUseYn" -> r.outboundUseYn = v;
                case "settingMemoCn" -> r.settingMemoCn = v;
                default -> throw new IllegalStateException(k);
            }
        }
        if (!"CODE_MAPPING".equals(r.pgSettingTypeCd) && r.pgSettingId != null && r.applyStartAt == null) throw invalid("적용 시작이 필요합니다.");
    }

    private static List<String> changed(PgSettingRow a, PgSettingRow b) {
        List<String> out = new ArrayList<>();
        Object[][] f = {{"pgCd", a.pgCd, b.pgCd}, {"useYn", a.useYn, b.useYn}, {"applyStartAt", a.applyStartAt, b.applyStartAt}, {"applyEndAt", a.applyEndAt, b.applyEndAt},
                {"routingScopeCd", a.routingScopeCd, b.routingScopeCd}, {"paymentMethodCd", a.paymentMethodCd, b.paymentMethodCd},
                {"easyPayProviderCd", a.easyPayProviderCd, b.easyPayProviderCd}, {"pgMidVal", a.pgMidVal, b.pgMidVal}, {"prioritySn", a.prioritySn, b.prioritySn},
                {"merchantDisplayNm", a.merchantDisplayNm, b.merchantDisplayNm}, {"cardCompanyCd", a.cardCompanyCd, b.cardCompanyCd},
                {"settlementMethodCd", a.settlementMethodCd, b.settlementMethodCd}, {"cardMerchantNo", a.cardMerchantNo, b.cardMerchantNo},
                {"pgCodeGroupCd", a.pgCodeGroupCd, b.pgCodeGroupCd}, {"pgCodeRawVal", a.pgCodeRawVal, b.pgCodeRawVal}, {"standardCodeVal", a.standardCodeVal, b.standardCodeVal},
                {"outboundUseYn", a.outboundUseYn, b.outboundUseYn}, {"settingMemoCn", a.settingMemoCn, b.settingMemoCn}};
        for (Object[] x : f) if (!Objects.equals(x[1], x[2])) out.add((String) x[0]);
        return out;
    }

    /** 화면에서 본 수정 일시(고친 적 없으면 null)와 같아야 한다 (IM-483 A와 같은 규칙) */
    private static void expect(PgSettingRow cur, Map<String, Object> body) {
        if (!body.containsKey("expectUpdatedAt"))
            throw new BusinessException(ErrorCode.MASTER_CHANGED, "화면에서 본 수정 일시(expectUpdatedAt, 고친 적 없으면 null)가 필요합니다.");
        Object e = body.get("expectUpdatedAt");
        if (!Objects.equals(cur.getUpdatedAt(), e == null ? null : at(e.toString(), "수정 일시")))
            throw new BusinessException(ErrorCode.MASTER_CHANGED, "다른 관리자가 먼저 바꿨습니다. 다시 불러오세요.");
    }

    private void code(String group, String v, String label) {
        if (v == null || !codes.selectable(group, v)) throw invalid(label + " 값이 없거나 목록에 없습니다." + (v == null ? "" : " (" + v + ")"));
    }

    private void pg(String pgCd) {
        if (pgCd == null || !mapper.existsPgVendor(pgCd)) throw invalid("사용 중인 PG 업체가 아닙니다." + (pgCd == null ? "" : " (" + pgCd + ")"));
    }

    private String name(String group, String code) {
        CodeRows.Value v = codes.find(group, code);
        return v == null ? code : v.codeNm;
    }

    private static void need(String v, int max, String label) {
        if (v == null) throw invalid(label + "가 필요합니다.");
        len(v, max, label);
    }

    private static void len(String v, int max, String label) {
        if (v != null && v.length() > max) throw invalid(label + "는 " + max + "자 이내입니다.");
    }

    private static void yn(String v, String label) {
        if (!"Y".equals(v) && !"N".equals(v)) throw invalid(label + "는 Y 또는 N입니다.");
    }

    private static Integer number(String v) {
        try {
            return v == null ? null : Integer.valueOf(v);
        } catch (NumberFormatException e) {
            throw invalid("우선순위는 숫자입니다.");
        }
    }

    private static LocalDateTime at(String v, String label) {
        try {
            return v == null ? null : LocalDateTime.parse(v.replace(' ', 'T')).truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException e) {
            throw invalid(label + "는 YYYY-MM-DDTHH:mm[:ss] 형식입니다.");
        }
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.PG_SETTING_NOT_FOUND, "PG 설정이 없습니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.PG_SETTING_INPUT_INVALID, m);
    }
}
