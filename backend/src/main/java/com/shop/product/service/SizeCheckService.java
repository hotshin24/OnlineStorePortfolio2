package com.shop.product.service;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 고객의 치수를 상품 실측과 견준다. AI를 부르지 않고, 저장하지 않고, 로그에 적지 않는다 (치수-한계 B).
 * 몸은 여유를, 가진 옷은 차이를 셈할 뿐 "맞는다"고 판정하지 않는다. 여기서 던지는 예외의 글에는 받은 값을 넣지 않는다.
 */
@Service
public class SizeCheckService {

    /** 몸은 둘레로 재고 옷은 펴서 재는 부위. 옷의 둘레는 단면의 두 배다 */
    private static final Set<String> AROUND = Set.of("CHEST_WIDTH", "WAIST_WIDTH", "HIP_WIDTH", "THIGH_WIDTH");
    /** 단면이라면서 가장 큰 단면의 이보다 크면 둘레를, 둘레라면서 가장 작은 단면의 이보다 작으면 단면을 말한 것으로 보고 되묻는다 (AI-125, 시작값) */
    private static final BigDecimal FLAT = new BigDecimal("1.3"), INCH = new BigDecimal("2.54"), MAX = new BigDecimal("300");
    /** 접속 주소마다 1분에. 서버 메모리에만 둔다 */
    static final int PER_MINUTE = 60;

    public enum MeasuredOn { GARMENT, BODY }

    /** LARGER = 상품이 더 크다 */
    public enum Compared { LARGER, SAME, SMALLER }

    /** 셈하지 않고 되물을 것 */
    public enum Ask { BODY_NOT_COMPARABLE, LOOKS_LIKE_BODY, LOOKS_LIKE_GARMENT }

    /** 글로 받아 여기서 읽는다: 틀린 값이 JSON 오류 글에 실리지 않게. confirmed는 되물은 뒤 고객이 그대로 맞다고 한 것 */
    public record Request(String measuredOn, String part, String value, String unit, Boolean confirmed) {
        @Override public String toString() { return "SizeCheck"; }
    }

    /** 옷이면 가까운 차례, 몸이면 실측표 차례. cm는 상품의 공개된 실측이다 */
    public record Row(String size, Integer piece, BigDecimal garmentCm, BigDecimal roomCm, BigDecimal differenceCm, Compared compared, boolean inStock) {}

    public record Result(String styleNo, String part, String partNm, MeasuredOn measuredOn, Ask ask, List<Row> rows) {
        @Override public String toString() { return "SizeCheckResult"; }
    }

    private record Cell(String size, Integer piece, String part, BigDecimal cm) {}

    private final ProductQueryService products;
    private final CodeCache codes;
    private final Clock clock;
    private final Map<String, int[]> used = new ConcurrentHashMap<>();
    private volatile long minute;

    public SizeCheckService(ProductQueryService products, CodeCache codes, Clock clock) {
        this.products = products;
        this.codes = codes;
        this.clock = clock;
    }

    public Result check(SalesChannel channel, String styleNo, Request r, String address) {
        if (!allowed(address)) throw new BusinessException(ErrorCode.SIZE_CHECK_LIMIT_EXCEEDED, "Please wait a moment and try again.");
        MeasuredOn on = r == null || r.measuredOn() == null ? null : r.measuredOn().equals("BODY") ? MeasuredOn.BODY : r.measuredOn().equals("GARMENT") ? MeasuredOn.GARMENT : null;
        boolean inch = r != null && "INCH".equals(r.unit());
        if (on == null || !inch && r.unit() != null && !r.unit().equals("CM")) throw invalid();
        // 소수 첫째 자리까지. NaN, 음수, 지수 표기, 아주 긴 수는 이 모양에 맞지 않는다
        if (r.value() == null || !r.value().matches("[0-9]{1,3}(\\.[0-9])?")) throw invalid();
        BigDecimal own = new BigDecimal(r.value()).multiply(inch ? INCH : BigDecimal.ONE).setScale(1, RoundingMode.HALF_UP);
        if (own.compareTo(BigDecimal.ONE) < 0 || own.compareTo(MAX) > 0) throw invalid();

        ProductDetail d = products.detail(channel, styleNo);
        List<Cell> cells = cells(d).stream().filter(c -> c.part().equals(r.part())).toList();
        if (cells.isEmpty()) throw invalid();   // 이 상품에 없는 부위
        String part = cells.getFirst().part();   // 받은 글이 아니라 실측표의 이름을 돌려준다
        boolean body = on == MeasuredOn.BODY;
        Ask ask = ask(part, body, own, cells);
        if (ask != Ask.BODY_NOT_COMPARABLE && Boolean.TRUE.equals(r.confirmed())) ask = null;
        if (ask != null) return new Result(d.styleNo, part, english(part), on, ask, List.of());
        List<Row> rows = new ArrayList<>(cells.stream().map(c -> {
            BigDecimal more = (body && AROUND.contains(part) ? c.cm().add(c.cm()) : c.cm()).subtract(own).setScale(1, RoundingMode.HALF_UP);
            return new Row(c.size(), c.piece(), c.cm(), body ? more : null, body ? null : more, more.signum() > 0 ? Compared.LARGER : more.signum() < 0 ? Compared.SMALLER : Compared.SAME, inStock(d, c.size()));
        }).toList());
        // DB의 JSON은 키의 차례를 지키지 않는다. 상품 상세의 사이즈 차례로 (실측표에만 있는 사이즈는 뒤에)
        List<String> order = d.colors.stream().flatMap(c -> c.skus.stream()).map(s -> s.sizeCd).distinct().toList();
        rows.sort(Comparator.comparingInt((Row x) -> order.contains(x.size()) ? order.indexOf(x.size()) : order.size()).thenComparing(Row::piece, Comparator.nullsFirst(Comparator.naturalOrder())));
        if (!body) rows.sort(Comparator.comparing(x -> x.differenceCm().abs()));
        return new Result(d.styleNo, part, english(part), on, null, rows);
    }

    private static Ask ask(String part, boolean body, BigDecimal own, List<Cell> cells) {
        if (body && !AROUND.contains(part) && !part.equals("FOOT_LENGTH")) return Ask.BODY_NOT_COMPARABLE;
        if (!AROUND.contains(part)) return null;
        List<BigDecimal> cm = cells.stream().map(Cell::cm).sorted().toList();
        if (!body && own.compareTo(cm.getLast().multiply(FLAT)) > 0) return Ask.LOOKS_LIKE_BODY;
        if (body && own.compareTo(cm.getFirst().multiply(FLAT)) < 0) return Ask.LOOKS_LIKE_GARMENT;
        return null;
    }

    /** 화면의 실측표와 같은 상품 실측. 단품은 {"M":{부위:cm}}, 세트는 {"1":{"M":{부위:cm}}} (PC-96 A) */
    private static List<Cell> cells(ProductDetail d) {
        List<Cell> out = new ArrayList<>();
        SizeMeasurements.read(d.sizeMeasurementJson).forEach((k, v) -> {
            if (!(v instanceof Map<?, ?> in)) return;
            if (in.values().stream().anyMatch(x -> x instanceof Map)) {
                Integer piece = k.matches("[0-9]{1,2}") ? Integer.valueOf(k) : null;
                in.forEach((size, parts) -> add(out, piece, size, parts));
            } else add(out, null, k, in);
        });
        return out;
    }

    private static void add(List<Cell> out, Integer piece, Object size, Object parts) {
        if (parts instanceof Map<?, ?> p) p.forEach((part, cm) -> {
            if (cm instanceof Number) out.add(new Cell(size.toString(), piece, part.toString(), new BigDecimal(cm.toString())));
        });
    }

    /** 살 수 있는 컬러가 하나라도 있는가. 상품 상세가 보여 주는 것보다 자세히 알려 주지 않는다 */
    private static boolean inStock(ProductDetail d, String size) { return d.colors.stream().flatMap(c -> c.skus.stream()).anyMatch(k -> k.sizeCd.equals(size) && k.purchasable); }

    private String english(String part) {
        CodeRows.Value v = codes.find("MEASUREMENT_PART", part);
        return v == null || v.codeEnglishNm == null ? part : v.codeEnglishNm;
    }

    private boolean allowed(String address) {
        long now = clock.millis() / 60_000;
        if (now != minute) {
            minute = now;
            used.clear();
        }
        return used.compute(address == null ? "" : address, (k, n) -> n == null ? new int[]{1} : new int[]{n[0] + 1})[0] <= PER_MINUTE;
    }

    private static BusinessException invalid() { return new BusinessException(ErrorCode.INVALID_REQUEST, "Please check the measurement and try again."); }
}
