package com.shop.product.service;

import com.shop.common.excel.ExcelForm;
import com.shop.common.excel.ExcelForm.RowError;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.mapper.PriceChangeMapper;
import com.shop.product.media.MediaStorage;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Created;
import com.shop.product.service.PriceChangeService.Line;
import com.shop.product.service.PriceChangeService.StyleBasis;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 가격 변경 엑셀 일괄 업로드 (구현 IM-773 A~IM-781 A). 화면 요청(IM-147 A)과 같은 PriceChangeService.create 경로를 쓴다.
 * 범위는 가격 행만(IM-773 A), 파일 하나 = 요청 하나·제목·설명은 화면 칸(IM-774 A), 열 8개는 사람이 읽는 코드(IM-775 A),
 * 틀린 줄이 하나라도 있으면 파일 전체 거부(IM-776 A, 공용 IM-623 A), 검사는 저장과 같은 계산을 돌리고 되돌림(IM-777 A),
 * 겹침은 화면 요청과 같은 409 + 품번마다 선택(IM-778 A), 원본 파일은 저장에 성공한 요청만 남김(IM-779 A).
 */
@Service
public class PriceUploadService {

    /** 엑셀 양식 머리줄 (IM-775 A). 일시는 yyyy-MM-dd HH:mm (한국 시각) */
    public static final List<String> HEADERS = List.of("행 종류", "품번", "컬러 코드", "SKU 코드", "금액", "적용 시작", "적용 종료", "사유 코드");
    private static final DateTimeFormatter MIN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter SEC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PriceChangeService prices;
    private final PriceChangeMapper mapper;
    private final MediaStorage storage;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PriceUploadService(PriceChangeService prices, PriceChangeMapper mapper, MediaStorage storage, PlatformTransactionManager tm, Clock clock) {
        this.prices = prices;
        this.mapper = mapper;
        this.storage = storage;
        this.tx = new TransactionTemplate(tm);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);   // create와 같은 격리 수준 (create는 이 트랜잭션에 합류)
        this.clock = clock;
    }

    /** 읽은 파일: 맞은 줄(엑셀 줄 번호와 함께), 틀린 줄, 품번 → 스타일 ID */
    public record Parsed(List<Line> lines, List<Integer> rowNos, List<RowError> errors, Map<String, Long> styleIds) {
        public List<Long> styleIdList() { return List.copyOf(new TreeSet<>(styleIds.values())); }
    }

    /** 겹친 기존 예약 (품번으로 바꿔 보여 줌) */
    public record Overlap(String styleNo, Map<String, Object> detail) {}

    /** 검사 결과 (IM-777 A). errors가 있으면 판정 칸은 비고, overlaps가 있으면 겹침을 고르기 전이라 판정 칸이 빈다 */
    public record Check(int lineCnt, int styleCnt, List<RowError> errors, String problem, List<Overlap> overlaps,
                        Boolean approvalRequired, Integer maxRequestedDiscountRt, List<String> overLimitStyleNos, List<StylePreview> styles) {}

    public record StylePreview(String styleNo, BigDecimal maxDiscountRt, int limitRt, boolean overLimit) {}

    public record Saved(Created created, String uploadFileUrl, int lineCnt) {}

    public byte[] template() {
        return ExcelForm.template("가격 변경", HEADERS);
    }

    /** 파일을 읽어 줄마다 검사한다. 저장은 하지 않는다 */
    public Parsed parse(byte[] file) {
        List<ExcelForm.Line> rows = ExcelForm.read(file, HEADERS, PriceChangeService.MAX_LINES);
        Set<String> styleNos = new LinkedHashSet<>();
        Set<String> skuNos = new LinkedHashSet<>();
        for (ExcelForm.Line r : rows) {
            if (r.get(1) != null) styleNos.add(r.get(1));
            if (r.get(3) != null) skuNos.add(r.get(3));
        }
        Map<String, Long> styles = new HashMap<>();
        if (!styleNos.isEmpty())
            for (Map<String, Object> m : mapper.findStylesByNo(styleNos)) styles.put((String) m.get("styleNo"), id(m.get("styleId")));
        Map<String, Long> colors = new HashMap<>();   // 스타일 ID|컬러 코드 → 스타일 컬러 ID
        if (!styles.isEmpty())
            for (Map<String, Object> m : mapper.findStyleColorCodes(styles.values()))
                colors.put(id(m.get("styleId")) + "|" + m.get("colorCd"), id(m.get("styleColorId")));
        Map<String, long[]> skus = new HashMap<>();   // SKU 코드 → [SKU ID, 스타일 ID]
        if (!skuNos.isEmpty())
            for (Map<String, Object> m : mapper.findSkusByNo(skuNos)) skus.put((String) m.get("skuNo"), new long[]{id(m.get("skuId")), id(m.get("styleId"))});

        LocalDateTime now = LocalDateTime.now(clock);
        List<Line> ok = new ArrayList<>();
        List<Integer> rowNos = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        Map<String, Long> used = new LinkedHashMap<>();
        Set<String> keys = new HashSet<>();
        for (ExcelForm.Line r : rows) {
            try {
                String type = need(r.get(0), HEADERS.get(0));
                String styleNo = need(r.get(1), HEADERS.get(1));
                Long styleId = styles.get(styleNo);
                if (styleId == null) throw new IllegalArgumentException("없는 품번입니다: " + styleNo);
                Long colorId = null;
                if (r.get(2) != null) {
                    colorId = colors.get(styleId + "|" + r.get(2));
                    if (colorId == null) throw new IllegalArgumentException("품번 " + styleNo + "에 컬러 " + r.get(2) + "가 없습니다.");
                }
                Long skuId = null;
                if (r.get(3) != null) {
                    long[] k = skus.get(r.get(3));
                    if (k == null) throw new IllegalArgumentException("없는 SKU 코드입니다: " + r.get(3));
                    if (k[1] != styleId) throw new IllegalArgumentException("SKU " + r.get(3) + "는 품번 " + styleNo + "의 SKU가 아닙니다.");
                    skuId = k[0];
                }
                BigDecimal amount = amount(need(r.get(4), HEADERS.get(4)));
                LocalDateTime start = time(need(r.get(5), HEADERS.get(5)), HEADERS.get(5));
                LocalDateTime end = r.get(6) == null ? null : time(r.get(6), HEADERS.get(6));
                String reason = need(r.get(7), HEADERS.get(7));
                Line l = new Line(type, styleId, colorId, skuId, amount, start, end, reason);
                String m = PriceChangeService.lineProblem(l, now);
                if (m != null) throw new IllegalArgumentException(m);
                if (!keys.add(styleId + "|" + colorId + "|" + skuId + "|" + type + "|" + start))
                    throw new IllegalArgumentException("같은 대상·종류·적용 시작의 줄이 앞에 있습니다 (PC-53 A).");
                ok.add(l);
                rowNos.add(r.rowNo());
                used.put(styleNo, styleId);
            } catch (IllegalArgumentException x) {
                errors.add(new RowError(r.rowNo(), x.getMessage()));
            }
        }
        // 담당 범위 검사(컨트롤러)를 위해 틀린 줄의 품번도 넣는다
        for (String no : styleNos) if (styles.containsKey(no)) used.putIfAbsent(no, styles.get(no));
        return new Parsed(ok, rowNos, errors, used);
    }

    /**
     * 검사 (IM-777 A): 줄 오류가 없으면 저장과 같은 create를 트랜잭션 안에서 돌리고 끝에 되돌려 판정을 미리 보인다.
     * overlapChoices(품번 → EXCLUDE·WITHDRAW_EXISTING)를 주면 그 선택으로 미리 본다.
     */
    public Check check(long adminId, Parsed p, String title, Map<String, String> overlapChoices) {
        int styleCnt = (int) p.lines().stream().map(Line::styleId).distinct().count();
        if (!p.errors().isEmpty()) return new Check(p.lines().size() + p.errors().size(), styleCnt, p.errors(), null, List.of(), null, null, List.of(), List.of());
        Map<Long, String> byId = idOf(p);
        Map<Long, String> choices = choices(p, overlapChoices);
        String t = title == null || title.isBlank() ? "엑셀 업로드 검사" : title;
        try {
            Created c = tx.execute(s -> {
                s.setRollbackOnly();
                return prices.create(adminId, new CreateInput(t, null, p.lines(), choices));
            });
            List<StylePreview> previews = new ArrayList<>();
            List<String> over = new ArrayList<>();
            for (StyleBasis b : c.styles()) {
                previews.add(new StylePreview(byId.get(b.styleId()), b.maxDiscountRt(), b.limitRt(), b.overLimit()));
                if (b.overLimit()) over.add(byId.get(b.styleId()));
            }
            return new Check(p.lines().size(), styleCnt, List.of(), null, List.of(), c.approvalRequired(), c.maxRequestedDiscountRt(), over, previews);
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.PRICE_SCHEDULE_OVERLAP)
                return new Check(p.lines().size(), styleCnt, List.of(), e.getMessage(), overlaps(e, byId), null, null, List.of(), List.of());
            if (e.code() == ErrorCode.PRICE_REQUEST_INVALID)
                return new Check(p.lines().size(), styleCnt, List.of(), e.getMessage(), List.of(), null, null, List.of(), List.of());
            throw e;
        }
    }

    /**
     * 저장 (IM-779 A): 요청을 만든 트랜잭션 안에서 원본을 price-uploads/{연도}/{요청 번호}.xlsx로 올리고 경로·SHA-256을 요청 행에 쓴다.
     * 트랜잭션이 되돌려지면 올린 파일을 지운다. 파일은 지우지 않는다 (PC-85 A).
     */
    public Saved save(long adminId, byte[] file, Parsed p, String title, String desc, Map<String, String> overlapChoices) {
        ExcelForm.rejectIfAny(p.errors());
        Map<Long, String> choices = choices(p, overlapChoices);
        byte[] hash = sha256(file);
        try {
            return tx.execute(s -> {
                Created c = prices.create(adminId, new CreateInput(title, desc, p.lines(), choices));
                String path = "price-uploads/" + c.requestNo().substring(4, 8) + "/" + c.requestNo() + ".xlsx";
                storage.put(path, file);
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        if (status != STATUS_COMMITTED) storage.delete(path);
                    }
                });
                if (mapper.updateUploadFile(c.requestNo(), path, hash) != 1)
                    throw new IllegalStateException("원본 파일 칸을 쓰지 못했습니다: " + c.requestNo());
                return new Saved(c, path, p.lines().size());
            });
        } catch (BusinessException e) {
            if (e.code() == ErrorCode.PRICE_SCHEDULE_OVERLAP)
                throw new BusinessException(ErrorCode.PRICE_SCHEDULE_OVERLAP, e.getMessage(), Map.of("overlaps", overlaps(e, idOf(p))));
            throw e;
        }
    }

    /** 원본 파일 (관리자 내려받기). 화면 입력 요청이면 null */
    public Map<String, Object> uploadFile(String requestNo) {
        Map<String, Object> f = mapper.findUploadFile(requestNo);
        if (f == null) throw new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "없는 가격 변경 요청입니다: " + requestNo);
        if (f.get("url") == null) return null;
        String url = (String) f.get("url");
        return Map.of("name", url.substring(url.lastIndexOf('/') + 1), "bytes", storage.read(url));
    }

    // ---------------------------------------------------------------- 도우미

    private static Map<Long, String> idOf(Parsed p) {
        Map<Long, String> m = new HashMap<>();
        p.styleIds().forEach((no, id) -> m.put(id, no));
        return m;
    }

    private static Map<Long, String> choices(Parsed p, Map<String, String> in) {
        Map<Long, String> out = new HashMap<>();
        if (in == null) return out;
        for (Map.Entry<String, String> e : in.entrySet()) {
            Long id = p.styleIds().get(e.getKey());
            if (id == null) throw new BusinessException(ErrorCode.PRICE_REQUEST_INVALID, "겹침 처리 선택의 품번이 파일에 없습니다: " + e.getKey());
            out.put(id, e.getValue());
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Overlap> overlaps(BusinessException e, Map<Long, String> byId) {
        Object list = e.properties() == null ? null : e.properties().get("overlaps");
        List<Overlap> out = new ArrayList<>();
        if (list instanceof List<?> l)
            for (Object o : l) {
                Map<String, Object> m = new LinkedHashMap<>((Map<String, Object>) o);
                Object sid = m.get("styleId");
                String no = sid == null ? null : byId.get(((Number) sid).longValue());
                m.put("styleNo", no);
                out.add(new Overlap(no, m));
            }
        return out;
    }

    private static String need(String v, String col) {
        if (v == null) throw new IllegalArgumentException(col + " 칸이 비어 있습니다.");
        return v;
    }

    private static BigDecimal amount(String v) {
        try {
            return new BigDecimal(v.replace(",", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("금액이 숫자가 아닙니다: " + v);
        }
    }

    private static LocalDateTime time(String v, String col) {
        try {
            return LocalDateTime.parse(v, v.length() > 16 ? SEC : MIN);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(col + "은 yyyy-MM-dd HH:mm 형식입니다: " + v);
        }
    }

    private static long id(Object o) {
        return ((Number) o).longValue();
    }

    private static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
