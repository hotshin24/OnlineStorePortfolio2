package com.shop.product.service;

import com.shop.product.ProductPolicy;
import com.shop.product.domain.DisplayAudit;
import com.shop.product.domain.DisplayHistInsert;
import com.shop.product.domain.DisplaySource;
import com.shop.product.mapper.ProductDisplayMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 공개 뒤 표시 내용 버전 교체 (PC-194 A, PC-265 A, 구현 IM-194 A~IM-196 A).
 * <ul>
 *   <li>호출자가 DisplayPublisher.lock(SKU → 스타일 → 컬러)을 잡은 트랜잭션에서, 원천을 바꾼 뒤 부른다.</li>
 *   <li>공개 코어와 같은 원천 읽기(DisplayContents)로 지금 내용을 다시 만들어, 이미 공개된 스타일·컬러만 유형마다 진행 중 행과 해시를 비교한다.
 *       같으면 그대로, 다르면 ① 옛 행 닫기(내림, 보존 일시) ② 새 행 ③ 옛 행 교체·다음 버전. 새로 생긴 유형은 새 행, 사라진 유형은 내림으로 닫는다.</li>
 *   <li>출고 예정일 유형과 SKU 행은 일정 경로(DisplayPublisher.startSkuSchedule)가 다뤄 여기서 비교하지 않는다.</li>
 *   <li>닫은 행의 보존 일시 = 게시 시각 + 6개월, 그 증빙 미디어의 파일 보존 일시를 그보다 늦게 늘린다 (PC-204 A).</li>
 * </ul>
 */
@Component
public class DisplayVersioner {

    private final ProductDisplayMapper mapper;
    private final ProductPolicy props;
    private final MaterialDisplay materials;

    public DisplayVersioner(ProductDisplayMapper mapper, ProductPolicy props, MaterialDisplay materials) {
        this.materials = materials;
        this.mapper = mapper;
        this.props = props;
    }

    /** 새 버전의 근거: 사유, 상세(오기 정정·기타 필수), 작성 관리자, 승인 관리자, 근거 상태 이력 (PC-199 A, PC-201 A, IM-195 A) */
    public record Meta(String reasonCd, String reasonCn, Long authorAdminId, Long approvedByAdminUserId, Long approvalStatusHistId) {}

    /** 결과: 교체 수, 새 유형 수, 내린 유형 수 */
    public record Result(int replaced, int added, int closed) {
        public int total() {
            return replaced + added + closed;
        }
    }

    public Result refresh(DisplayPublisher.Locked l, Meta meta) { return refresh(l, meta, null); }

    /** 실측표만 견준다. 다른 유형은 손대지 않는다 (STB-106) */
    boolean refreshSizeGuide(DisplayPublisher.Locked l, Meta meta) { return refresh(l, meta, "SIZE_GUIDE").total() > 0; }

    private Result refresh(DisplayPublisher.Locked l, Meta meta, String onlyType) {
        long styleId = l.style.styleId;
        LocalDateTime at = l.at;
        DisplaySource.Style s = mapper.lockStyle(styleId);   // 이미 잠근 행: 바뀐 원천을 다시 읽는다
        if (s.firstDisplayedAt == null || s.discontinued()) return new Result(0, 0, 0);
        List<DisplaySource.Color> colors = mapper.lockColors(styleId);
        materials.fill(s, colors, at);
        List<DisplaySource.Sku> skus = mapper.findSkus(styleId);
        List<DisplaySource.Media> media = mapper.findVisibleMedia(styleId, at);
        List<DisplaySource.Sku> visibleSkus = DisplayContents.shownSkus(skus, colors.stream().filter(c -> c.firstDisplayedAt != null).map(c -> c.styleColorId).collect(java.util.stream.Collectors.toSet()));

        Map<String, DisplayContents.Entry> want = new LinkedHashMap<>();
        for (DisplayContents.Entry e : DisplayContents.styleEntries(s, visibleSkus, media.stream().filter(m -> m.styleColorId == null).toList()))
            want.put(key(e.styleColorId(), e.typeCd()), e);
        for (DisplaySource.Color c : colors) {
            if (c.firstDisplayedAt == null) continue;
            for (DisplayContents.Entry e : DisplayContents.colorEntries(c, media.stream().filter(m -> Objects.equals(m.styleColorId, c.styleColorId)).toList()))
                if (!"SHIPMENT_SCHEDULE".equals(e.typeCd())) want.put(key(e.styleColorId(), e.typeCd()), e);
        }
        Map<String, DisplaySource.OpenHist> open = new LinkedHashMap<>();
        for (DisplaySource.OpenHist h : mapper.findOpenHist(styleId)) open.put(key(h.styleColorId, h.styleDisplayContentTypeCd), h);
        if (onlyType != null) {
            want.values().removeIf(e -> !onlyType.equals(e.typeCd()));
            open.values().removeIf(h -> !onlyType.equals(h.styleDisplayContentTypeCd));
        }

        LocalDateTime retain = at.plusMonths(6);
        int replaced = 0, added = 0, closed = 0;
        for (Map.Entry<String, DisplayContents.Entry> w : want.entrySet()) {
            DisplaySource.OpenHist old = open.remove(w.getKey());
            DisplayContents.Entry e = w.getValue();
            if (old != null && Arrays.equals(old.contentHash, e.hash())) continue;
            if (old != null) {
                close(old, "UNPUBLISHED", at, retain);                                   // ①
                long next = insert(styleId, e, at, meta, changedKeys(old, e));   // ②
                mapper.markReplaced(old.styleDisplayContentHistId, next, new DisplayAudit());   // ③
                replaced++;
            } else {
                insert(styleId, e, at, meta, null);
                added++;
            }
        }
        for (DisplaySource.OpenHist old : open.values()) {
            // 공개된 대상에서 사라진 유형만 내린다 (공개 전 컬러의 행은 없음)
            if (old.styleColorId != null && colors.stream().noneMatch(c -> c.styleColorId.equals(old.styleColorId) && c.firstDisplayedAt != null)) continue;
            close(old, "UNPUBLISHED", at, retain);
            closed++;
        }
        return new Result(replaced, added, closed);
    }

    /**
     * 단종한 상품의 진행 중 표시 기록을 모두 끝낸다. 사유는 단종, 종료는 단종 일시, 보존은 그 뒤 6개월 (PC-200 A, PC-301 A, STB-122).
     * 호출자가 DisplayPublisher.lock으로 SKU → 스타일 → 컬러를 잠근 트랜잭션 안에서 부른다. 하나라도 못 닫으면 예외로 단종까지 되돌린다.
     */
    int closeDiscontinued(long styleId, LocalDateTime at) {
        List<DisplaySource.OpenHist> open = mapper.findAllOpenHist(styleId);
        for (DisplaySource.OpenHist h : open) close(h, "DISCONTINUED", at, at.plusMonths(6));
        return open.size();
    }

    private void close(DisplaySource.OpenHist old, String reasonCd, LocalDateTime at, LocalDateTime retain) {
        if (!at.isAfter(old.displayStartAt))
            throw new IllegalStateException("게시 시각이 진행 중 버전 시작보다 늦지 않음: " + old.styleDisplayContentHistId);
        if (mapper.closeHist(old.styleDisplayContentHistId, reasonCd, at, retain, new DisplayAudit()) != 1)
            throw new IllegalStateException("진행 중 버전을 닫지 못함: " + old.styleDisplayContentHistId);
        Set<Long> ids = mediaIds(old.mediaEvidenceJson);
        if (!ids.isEmpty()) mapper.extendMediaRetain(ids, retain, new DisplayAudit());
    }

    private long insert(long styleId, DisplayContents.Entry e, LocalDateTime at, Meta meta, String changedKeys) {
        DisplayHistInsert h = new DisplayHistInsert();
        h.styleId = styleId;
        h.styleColorId = e.styleColorId();
        h.skuId = e.skuId();
        h.styleDisplayContentTypeCd = e.typeCd();
        h.contentVer = mapper.nextVersionNo(h);
        h.contentJson = e.contentJson();
        h.contentHash = e.hash();
        h.contentSchemaVer = e.schemaVer();
        h.mediaEvidenceJson = e.mediaEvidenceJson();
        h.displayStartAt = at;
        h.displayChangeReasonCd = meta.reasonCd();
        h.displayChangeReasonCn = meta.reasonCn();
        h.changedItemKeyJson = changedKeys;
        h.contentAuthorAdminUserId = meta.authorAdminId();
        h.approvedByAdminUserId = meta.approvedByAdminUserId();
        h.approvalStatusHistId = meta.approvalStatusHistId();
        if ("ITEM_NOTICE".equals(e.typeCd())) {
            h.itemNoticeGroupCd = e.noticeGroupCd();
            h.noticeRegulationRevisionDt = props.noticeRegulationRevisionDt();
        }
        h.sourceVersionRefJson = e.sourceRefsJson();
        mapper.insertHist(h);
        return h.styleDisplayContentHistId;
    }

    /** 바뀐 항목 키: 내용이 객체면 최상위 키 중 값이 다른 것, 목록이면 "목록", 증빙만 다르면 "미디어 증빙" (IM-194 A) */
    static String changedKeys(DisplaySource.OpenHist old, DisplayContents.Entry e) {
        Set<String> keys = new TreeSet<>();
        Object a = old.contentJson == null ? null : DisplayContents.JSON.readValue(old.contentJson, Object.class);
        Object b = DisplayContents.JSON.readValue(e.contentJson(), Object.class);
        if ("SIZE_GUIDE".equals(e.typeCd())) {
            a = sizeItems(a);
            b = sizeItems(b);
        }
        if (a instanceof Map<?, ?> ma && b instanceof Map<?, ?> mb) {
            Set<Object> all = new HashSet<>(ma.keySet());
            all.addAll(mb.keySet());
            for (Object k : all) if (!Objects.equals(ma.get(k), mb.get(k))) keys.add(k.toString());
        } else if (!Objects.equals(a, b)) keys.add("목록");
        Object ea = old.mediaEvidenceJson == null ? null : DisplayContents.JSON.readValue(old.mediaEvidenceJson, Object.class);
        Object eb = e.mediaEvidenceJson() == null ? null : DisplayContents.JSON.readValue(e.mediaEvidenceJson(), Object.class);
        if (!Objects.equals(ea, eb)) keys.add("미디어 증빙");
        return DisplayContents.canonical(new ArrayList<>(keys));
    }

    /** 실측표의 두 모양을 같은 항목으로 편다: 사이즈마다 하나, 따로 있는 컬러마다 "컬러 {번호}" 하나 (STB-106) */
    private static Object sizeItems(Object v) {
        if (!(v instanceof Map<?, ?> m) || !(m.get("컬러별") instanceof Map<?, ?> colors)) return v;
        Map<Object, Object> out = new HashMap<>();
        if (m.get("공통") instanceof Map<?, ?> common) out.putAll(common);
        colors.forEach((id, table) -> out.put("컬러 " + id, table));
        return out;
    }

    @SuppressWarnings("unchecked")
    static Set<Long> mediaIds(String evidenceJson) {
        Set<Long> out = new TreeSet<>();
        if (evidenceJson == null) return out;
        for (Object o : DisplayContents.JSON.readValue(evidenceJson, List.class))
            if (o instanceof Map<?, ?> m && m.get("미디어 ID") instanceof Number n) out.add(n.longValue());
        return out;
    }

    private static String key(Long colorId, String type) {
        return (colorId == null ? "-" : colorId) + ":" + type;
    }
}
