package com.shop.product.service;

import com.shop.product.domain.DisplaySource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 표시 내용 버전의 내용 JSON·증빙·해시를 만든다 (IM-171 A, IM-172 A). 구조 버전은 1이고, 컬러별 실측이 든 SIZE_GUIDE만 2다 (STB-106).
 * <ul>
 *   <li>키는 고객 화면의 한글 항목 이름이다 (테스트 데이터 예시와 같음).</li>
 *   <li>직렬화는 키 정렬·공백 없음·UTF-8로 고정하고, 해시 = SHA-256(내용 JSON + 경로를 뺀 증빙 목록) (PC-198 A, PC-269 A).</li>
 * </ul>
 * 유형별 구조
 * <ul>
 *   <li>PRODUCT_NAME: 스타일 {"상품명"}, 컬러 {"컬러 표시명"}</li>
 *   <li>ITEM_NOTICE: 콘텐츠 고시 JSON + 품목군·제조자·수입자·제조국·제조연월(원천) + 품질보증기준·A/S(스타일 값이 없을 때 브랜드 기본값) (PC-309 A, L16 B)</li>
 *   <li>DETAIL_TEXT: {"요약", "디자이너 노트", "스타일링 팁"} 값이 있는 것만</li>
 *   <li>CONSUMER_WITHDRAWAL_NOTICE: {"제한 사유", "고지 문구"}</li>
 *   <li>SIZE_GUIDE: 사이즈별 스타일 실측 (구조 1). 공개된 컬러 중 실측이 다른 것이 있으면 {"공통": 스타일 실측, "컬러별": {"스타일 컬러 ID": 그 컬러의 실측표 전체}} (구조 2)</li>
 *   <li>MAIN_IMAGE: {"대체 텍스트"} (첫 대표 미디어), MEDIA_GALLERY: [{"순서", "유형", "대체 텍스트"}]</li>
 *   <li>FUNCTIONAL_CLAIM: [{"표시", "유형", "시험기관", "시험 방법", "시험 결과", "성적서", "발급일", "유효 종료", "성적서 파일 해시"}] 게시 중인 것만 (PC-401 A)</li>
 *   <li>SHIPMENT_SCHEDULE: {"출고 예정 시작", "출고 예정 마지막"}</li>
 * </ul>
 */
public final class DisplayContents {

    static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
    static final Map<String, String> NOTICE_GROUP_NM = Map.of("CLOTHING", "의류", "SHOES", "신발", "BAG", "가방", "FASHION_ACCESSORY", "패션잡화");
    private static final java.util.Set<String> COUNTRIES = java.util.Set.of(java.util.Locale.getISOCountries());
    /** 대표 이미지 자리 (테스트 데이터: 썸네일이 대표 이미지). 나머지 배치 유형은 상세 이미지·영상 */
    static final List<String> MAIN_TYPES = List.of("THUMBNAIL", "MAIN");

    private DisplayContents() {}

    /** 만든 버전 하나 */
    public record Entry(String typeCd, Long styleColorId, Long skuId, String contentJson, String mediaEvidenceJson, byte[] hash,
                        String sourceRefsJson, String noticeGroupCd, int schemaVer) {}

    static String canonical(Object v) {
        return JSON.writeValueAsString(sort(v));
    }

    @SuppressWarnings("unchecked")
    private static Object sort(Object v) {
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> t = new TreeMap<>();
            m.forEach((k, x) -> t.put(k.toString(), sort(x)));
            return t;
        }
        if (v instanceof List<?> l) return l.stream().map(DisplayContents::sort).toList();
        return v;
    }

    static byte[] hash(String contentJson, List<Map<String, Object>> evidence) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            d.update(contentJson.getBytes(StandardCharsets.UTF_8));
            if (evidence != null) {
                List<Map<String, Object>> noPath = new ArrayList<>();
                for (Map<String, Object> e : evidence) {
                    Map<String, Object> c = new LinkedHashMap<>(e);
                    c.remove("경로");
                    noPath.add(c);
                }
                d.update(canonical(noPath).getBytes(StandardCharsets.UTF_8));
            }
            return d.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static Entry entry(String type, Long colorId, Long skuId, Object content, List<Map<String, Object>> evidence, Map<String, Object> refs, String noticeGroup) {
        String c = canonical(content);
        return new Entry(type, colorId, skuId, c, evidence == null ? null : canonical(evidence), hash(c, evidence),
                refs == null ? null : canonical(refs), noticeGroup, 1);
    }

    static Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        Object v = JSON.readValue(json, Object.class);
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> r = new LinkedHashMap<>();
            m.forEach((k, x) -> r.put(k.toString(), x));
            return r;
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("내용", v);
        return r;
    }

    // ---------------------------------------------------------------- 스타일 범위

    /** @param shownSkus 고객에게 공개된 컬러의 노출 SKU (shownSkus로 거른 것) */
    static List<Entry> styleEntries(DisplaySource.Style s, List<DisplaySource.Sku> shownSkus, List<DisplaySource.Media> styleMedia) {
        List<Entry> out = new ArrayList<>();
        out.add(entry("PRODUCT_NAME", null, null, Map.of("상품명", s.styleNm), null, null, null));
        out.add(entry("ITEM_NOTICE", null, null, notice(s), null, noticeRefs(s), s.itemNoticeGroupCd));
        Map<String, Object> text = new LinkedHashMap<>();
        putIf(text, "요약", s.summaryDesc);
        putIf(text, "디자이너 노트", s.designerNoteCn);
        putIf(text, "스타일링 팁", s.stylingTipCn);
        if (!text.isEmpty())
            out.add(entry("DETAIL_TEXT", null, null, text, null, Map.of("PRD_STYLE_CONTENT.ROW_VER", s.contentRowVersionNo), null));
        if (s.consumerWithdrawalRestrictionCd != null && !"NONE".equals(s.consumerWithdrawalRestrictionCd)) {
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("제한 사유", s.consumerWithdrawalRestrictionCd);
            putIf(w, "고지 문구", s.consumerWithdrawalRestrictionNoticeCn);
            out.add(entry("CONSUMER_WITHDRAWAL_NOTICE", null, null, w, null, null, null));
        }
        Entry size = sizeGuide(s, shownSkus);
        if (size != null) out.add(size);
        if (!s.claims.isEmpty())
            out.add(entry("FUNCTIONAL_CLAIM", null, null, claims(s), null, Map.of("PRD_STYLE_FUNCTIONAL_CLAIM", s.claims.stream().map(c -> c.styleFunctionalClaimId).toList()), null));
        out.addAll(media(null, styleMedia));
        return out;
    }

    /** 고객에게 보인 기능성 표시와 그 근거. 성적서 파일은 해시로 남긴다 */
    private static List<Map<String, Object>> claims(DisplaySource.Style s) {
        return s.claims.stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("표시", c.claimTextCn);
            m.put("유형", c.functionalClaimCd);
            m.put("시험기관", c.testAgencyNm);
            m.put("시험 방법", c.testMethodNm);
            m.put("시험 결과", c.testResultCn);
            putIf(m, "성적서", c.testReportNo);
            m.put("발급일", c.testIssuedDt.toString());
            if (c.reportValidUntilDt != null) m.put("유효 종료", c.reportValidUntilDt.toString());
            m.put("성적서 파일 해시", HexFormat.of().formatHex(c.testReportFileSha256Hash));
            return m;
        }).toList();
    }

    static Map<String, Object> notice(DisplaySource.Style s) {
        Map<String, Object> n = readMap(s.itemNoticeJson);
        if (s.itemNoticeGroupCd != null) n.put("품목군", NOTICE_GROUP_NM.getOrDefault(s.itemNoticeGroupCd, s.itemNoticeGroupCd));
        if (s.materialText != null) n.put("소재", s.materialText);   // 확인한 원단이 고시에 적은 글보다 앞선다 (PC-401 A)
        putIf(n, "제조자", s.manufacturerNm);
        putIf(n, "수입자", s.importerNm);
        if (s.manufacturingCountryJson != null) {
            List<String> codes = JSON.readValue(s.manufacturingCountryJson, new TypeReference<List<String>>() {});
            n.put("제조국", countryNms(codes));
        }
        String ym = s.earliestStockManufacturedYm;
        if (ym != null && ym.length() == 6) n.put("제조연월", ym.substring(0, 4) + "-" + ym.substring(4));
        if (!n.containsKey("품질보증기준") && s.qualityAssuranceStandardCn != null) n.put("품질보증기준", s.qualityAssuranceStandardCn);
        if (!n.containsKey("A/S 책임자와 전화번호") && (s.afterServiceManagerNm != null || s.afterServicePhoneNo != null))
            n.put("A/S 책임자와 전화번호", String.join(" ", java.util.stream.Stream.of(s.afterServiceManagerNm, s.afterServicePhoneNo)
                    .filter(java.util.Objects::nonNull).toList()));
        return n;
    }

    /** 제조국 코드(ISO 3166-1 alpha-2)의 한글 이름. 공통코드 COUNTRY가 아직 없어 자바에 든 이름을 쓴다. 나라 코드가 아닌 값은 적은 그대로 (STB-82) */
    static String countryNm(String code) { return COUNTRIES.contains(code) ? java.util.Locale.of("", code).getDisplayCountry(java.util.Locale.KOREAN) : code; }

    /** 나라가 둘 이상이면 "중국, 베트남 (입고 시기에 따라 다름)" (상품 정책명세 고시 조, L13 B) */
    static String countryNms(List<String> codes) {
        List<String> names = codes.stream().distinct().map(DisplayContents::countryNm).toList();
        return String.join(", ", names) + (names.size() > 1 ? " (입고 시기에 따라 다름)" : "");
    }

    /**
     * 화면에만 쓰는 고시: 제조국이 코드로 남은 옛 기록("PT", "CN, VN")을 이름으로 보인다 (STB-107). 아는 나라 코드만 바꾸고 모르는 값과 이미 이름인 값은 그대로다.
     * 저장된 기록은 바꾸지 않는다. 고칠 것이 없으면 받은 글자를 그대로 돌려준다
     */
    static String noticeForScreen(String noticeJson) {
        if (noticeJson == null || !(JSON.readValue(noticeJson, Object.class) instanceof Map<?, ?>)) return noticeJson;
        Map<String, Object> n = readMap(noticeJson);
        if (!(n.get("제조국") instanceof String was)) return noticeJson;
        String now = String.join(",", java.util.Arrays.stream(was.split(",", -1)).map(x -> x.replace(x.strip(), countryNm(x.strip()))).toList());
        if (now.equals(was)) return noticeJson;
        n.put("제조국", now);
        return JSON.writeValueAsString(n);
    }

    static Map<String, Object> noticeRefs(DisplaySource.Style s) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("PRD_STYLE_CONTENT.ROW_VER", s.contentRowVersionNo);
        r.put("PRD_BRAND.NOTICE_DEFAULT_VER", s.noticeDefaultVer);
        r.put("EARLIEST_STOCK_MANUFACTURED_YM", s.earliestStockManufacturedYm);
        if (!s.materialRowIds.isEmpty()) r.put("PRD_STYLE_FABRIC", s.materialRowIds);
        return r;
    }

    /** 노출 SKU 중 공개된 컬러의 것. 아직 공개하지 않은 컬러의 실측은 고객이 보지 않아 기록에 넣지 않는다 */
    static List<DisplaySource.Sku> shownSkus(List<DisplaySource.Sku> skus, java.util.Set<Long> shownColorIds) {
        return skus.stream().filter(k -> "Y".equals(k.displayYn) && shownColorIds.contains(k.styleColorId)).toList();
    }

    /**
     * 고객 화면의 실측표와 같은 값 (STB-106). 컬러마다 다른 실측을 한 표에 섞지 않는다: 네이비 XL 총장 66, 크림 XL 68이면 둘 다 남는다.
     * 다른 컬러가 없으면 전과 같은 모양이라 해시가 그대로이고 새 버전이 생기지 않는다
     */
    static Entry sizeGuide(DisplaySource.Style s, List<DisplaySource.Sku> shownSkus) {
        Map<String, Object> common = SizeMeasurements.read(s.sizeMeasurementJson);
        Map<String, Object> refs = new LinkedHashMap<>();
        refs.put("PRD_STYLE_CONTENT.ROW_VER", s.contentRowVersionNo);
        Map<Long, List<DisplaySource.Sku>> byColor = new TreeMap<>();
        for (DisplaySource.Sku k : shownSkus) byColor.computeIfAbsent(k.styleColorId, x -> new ArrayList<>()).add(k);
        Map<String, Object> colors = new LinkedHashMap<>();
        byColor.forEach((id, skus) -> {
            Map<String, Object> table = SizeMeasurements.table(s.sizeMeasurementJson, skus.stream().map(k -> new SizeMeasurements.SizeOverride(k.sizeCd, k.sizeMeasurementOverrideJson)).toList());
            if (table == null) return;
            colors.put(id.toString(), table);
            for (DisplaySource.Sku k : skus) if (k.sizeMeasurementOverrideJson != null) refs.put("PRD_SKU(" + k.skuId + ").ROW_VER", k.rowVer);
        });
        if (colors.isEmpty()) return common.isEmpty() ? null : entry("SIZE_GUIDE", null, null, common, null, refs, null);
        Entry e = entry("SIZE_GUIDE", null, null, Map.of("공통", common, "컬러별", colors), null, refs, null);
        return new Entry(e.typeCd(), null, null, e.contentJson(), null, e.hash(), e.sourceRefsJson(), null, 2);
    }

    // ---------------------------------------------------------------- 컬러·SKU 범위

    static List<Entry> colorEntries(DisplaySource.Color c, List<DisplaySource.Media> colorMedia) {
        List<Entry> out = new ArrayList<>();
        out.add(entry("PRODUCT_NAME", c.styleColorId, null, Map.of("컬러 표시명", c.colorDisplayNm), null, null, null));
        out.addAll(media(c.styleColorId, colorMedia));
        if (c.shipmentExpectedStartDt != null)
            out.add(entry("SHIPMENT_SCHEDULE", c.styleColorId, null, schedule(c.shipmentExpectedStartDt, c.shipmentExpectedEndDt), null, null, null));
        return out;
    }

    static Entry skuSchedule(DisplaySource.Sku k) {
        return entry("SHIPMENT_SCHEDULE", k.styleColorId, k.skuId, schedule(k.shipmentExpectedStartDt, k.shipmentExpectedEndDt), null, null, null);
    }

    static Map<String, Object> schedule(LocalDate start, LocalDate end) {
        return Map.of("출고 예정 시작", start.toString(), "출고 예정 마지막", (end == null ? start : end).toString());
    }

    /** 대표 이미지와 상세 이미지·영상. 미디어가 없으면 행을 만들지 않는다 (IM-170 A) */
    static List<Entry> media(Long colorId, List<DisplaySource.Media> media) {
        List<Entry> out = new ArrayList<>();
        List<DisplaySource.Media> main = media.stream().filter(m -> MAIN_TYPES.contains(m.mediaTypeCd)).toList();
        List<DisplaySource.Media> gallery = media.stream().filter(m -> !MAIN_TYPES.contains(m.mediaTypeCd)).toList();
        if (!main.isEmpty()) {
            Map<String, Object> c = new LinkedHashMap<>();
            putIf(c, "대체 텍스트", main.getFirst().alternativeTextCn);
            out.add(entry("MAIN_IMAGE", colorId, null, c, evidence(main.subList(0, 1)), null, null));
        }
        if (!gallery.isEmpty()) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (DisplaySource.Media m : gallery) {
                Map<String, Object> i = new LinkedHashMap<>();
                i.put("순서", m.sortSn);
                i.put("유형", m.mediaTypeCd);
                putIf(i, "대체 텍스트", m.alternativeTextCn);
                items.add(i);
            }
            out.add(entry("MEDIA_GALLERY", colorId, null, items, evidence(gallery), null, null));
        }
        return out;
    }

    static List<Map<String, Object>> evidence(List<DisplaySource.Media> media) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (DisplaySource.Media m : media.stream().sorted(java.util.Comparator.comparing(x -> x.styleMediaId)).toList()) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("미디어 ID", m.styleMediaId);
            e.put("파일 해시", m.fileSha256Hash == null ? null : HexFormat.of().formatHex(m.fileSha256Hash));
            e.put("저장소 객체 버전", m.storageObjectVersionVal);
            e.put("경로", m.mediaUrl);
            e.put("순서", m.sortSn);
            e.put("노출 채널", m.mallDisplayChannelCd);
            out.add(e);
        }
        return out;
    }

    private static void putIf(Map<String, Object> m, String k, Object v) {
        if (v != null) m.put(k, v);
    }
}
