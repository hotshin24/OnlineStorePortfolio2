package com.shop.product.service;

import com.shop.common.history.StatusHistRow;
import com.shop.common.history.StatusHistory;
import com.shop.product.ProductPolicy;
import com.shop.product.domain.DisplayAudit;
import com.shop.product.domain.DisplayHistInsert;
import com.shop.product.domain.DisplaySource;
import com.shop.product.mapper.ProductDisplayMapper;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 스타일·컬러·SKU 첫 공개의 공용 코어 (IM-169 A, IM-173 A). 공개 시작 배치와 노출 N → Y 전환이 같은 코드를 쓴다 (PC-308 A).
 * 호출자 트랜잭션 안에서 lock()으로 SKU → 스타일 → 컬러를 잠그고, 그 뒤 시계를 한 번 읽은 게시 시각을 관련 행 모두에 쓴다 (PC-306 A).
 */
@Component
public class DisplayPublisher {

    private final ProductDisplayMapper mapper;
    private final ProductPolicy props;
    private final Clock clock;
    private final StatusHistory history;
    private final DisplayVersioner versioner;
    private final MaterialDisplay materials;

    public DisplayPublisher(ProductDisplayMapper mapper, ProductPolicy props, Clock clock, StatusHistory history, DisplayVersioner versioner, MaterialDisplay materials) {
        this.materials = materials;
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
        this.history = history;
        this.versioner = versioner;
    }

    /** 잠근 스타일과 그 컬러·SKU. at = 잠금·검증 뒤 한 번 읽은 게시 시각 */
    public static final class Locked {
        public final DisplaySource.Style style;
        public final List<DisplaySource.Color> colors;
        public final List<DisplaySource.Sku> skus;
        public final LocalDateTime at;

        Locked(DisplaySource.Style style, List<DisplaySource.Color> colors, List<DisplaySource.Sku> skus, LocalDateTime at) {
            this.style = style;
            this.colors = colors;
            this.skus = skus;
            this.at = at;
        }

        public DisplaySource.Color color(long id) {
            return colors.stream().filter(c -> c.styleColorId == id).findFirst().orElseThrow();
        }
    }

    /** 결과: 처음 공개한 스타일 여부, 컬러 ID, SKU 고지 ID, 넣은 첫 버전 행 수 */
    public record Published(boolean style, List<Long> colorIds, List<Long> skuIds, int histRows) {
        public boolean any() {
            return style || !colorIds.isEmpty() || !skuIds.isEmpty();
        }
    }

    public Locked lock(long styleId) {
        mapper.lockStyleSkus(styleId);
        DisplaySource.Style s = mapper.lockStyle(styleId);
        if (s == null) return null;
        List<DisplaySource.Color> colors = mapper.lockColors(styleId);
        List<DisplaySource.Sku> skus = mapper.findSkus(styleId);
        LocalDateTime at = LocalDateTime.now(clock);
        materials.fill(s, colors, at);
        return new Locked(s, colors, skus, at);
    }

    /**
     * 잠근 스타일에서 지금 처음 공개할 것을 모두 공개한다. 스타일이 공개 전이면 공개 조건일 때만 스타일과 공개할 컬러를 같은 게시 시각으로 쓰고,
     * 스타일이 공개된 뒤면 공개 조건이 된 컬러만 쓴다 (PC-305 A, PC-308 A). 컬러를 공개할 때 노출 SKU의 출고 예정 고지도 시작한다.
     */
    public Published publish(Locked l) {
        DisplaySource.Style s = l.style;
        if (s.discontinued()) return new Published(false, List.of(), List.of(), 0);   // STB-122
        boolean styleNew = s.firstDisplayedAt == null && s.publishable(l.at);
        if (s.firstDisplayedAt == null && !styleNew) return new Published(false, List.of(), List.of(), 0);
        List<DisplaySource.Media> media = mapper.findVisibleMedia(s.styleId, l.at);
        int rows = 0;
        if (styleNew) {
            Set<Long> shown = l.colors.stream().filter(c -> c.firstDisplayedAt != null || c.publishable(s, l.at)).map(c -> c.styleColorId).collect(Collectors.toSet());
            rows += write(l, DisplayContents.styleEntries(s, DisplayContents.shownSkus(l.skus, shown), media.stream().filter(m -> m.styleColorId == null).toList()));
            mapper.markStyleDisplayed(s.styleId, l.at, new DisplayAudit());
            s.firstDisplayedAt = l.at;
        }
        List<Long> colorIds = new ArrayList<>();
        List<Long> skuIds = new ArrayList<>();
        for (DisplaySource.Color c : l.colors) {
            if (c.firstDisplayedAt != null || !c.publishable(s, l.at)) continue;
            rows += publishColor(l, c, media, skuIds);
            colorIds.add(c.styleColorId);
        }
        for (Long id : styleNew ? List.<Long>of() : colorIds) if (sizeGuideChanged(l, id)) rows++;
        return new Published(styleNew, colorIds, skuIds, rows);
    }

    /** 판매를 시작한 스타일 여부, 컬러 ID, SKU ID */
    public record SaleStarted(boolean style, List<Long> colorIds, List<Long> skuIds) {
        public boolean any() {
            return style || !colorIds.isEmpty() || !skuIds.isEmpty();
        }
    }

    /**
     * 잠근 스타일에서 판매 시작 시각이 된 것을 판매 준비 → 판매 중으로 바꾸고 처음이면 출시일을 쓴다 (PC-45 A, PC-126 A, PC-139 A, 구현 IM-715 A).
     * 스타일 → 컬러 → SKU 순으로 바꿔, 같은 시각에 시작하는 하위 행도 한 번에 열린다. 이력은 행마다 1행.
     */
    public SaleStarted startSale(Locked l) {
        long styleId = l.style.styleId;
        boolean style = false;
        for (long id : mapper.findSaleStartStyles(styleId, l.at)) style = started("PRD_STYLE", id, mapper.startStyleSale(id, l.at, new DisplayAudit()), l.at);
        List<Long> colors = mapper.findSaleStartColors(styleId, l.at);
        for (long id : colors) started("PRD_STYLE_COLOR", id, mapper.startColorSale(id, l.at, new DisplayAudit()), l.at);
        List<Long> skus = mapper.findSaleStartSkus(styleId, l.at);
        for (long id : skus) started("PRD_SKU", id, mapper.startSkuSale(id, l.at, new DisplayAudit()), l.at);
        return new SaleStarted(style, colors, skus);
    }

    private boolean started(String table, long id, int updated, LocalDateTime at) {
        if (updated != 1) throw new IllegalStateException("판매 시작 전이가 " + updated + "행: " + table + " " + id);
        history.record(table, id, "SALE_STATUS_CD", "READY", "ON_SALE", "판매 시작 일시 도래", at);
        return true;
    }

    private int publishColor(Locked l, DisplaySource.Color c, List<DisplaySource.Media> media, List<Long> skuIds) {
        int rows = write(l, DisplayContents.colorEntries(c, media.stream().filter(m -> Objects.equals(m.styleColorId, c.styleColorId)).toList()));
        mapper.markColorDisplayed(c.styleColorId, l.at, c.shipmentExpectedStartDt != null, new DisplayAudit());
        c.firstDisplayedAt = l.at;
        if (c.shipmentExpectedStartDt != null) c.shipmentScheduleDisplayStartAt = l.at;
        for (DisplaySource.Sku k : l.skus)
            if (Objects.equals(k.styleColorId, c.styleColorId) && startSkuSchedule(l, k)) {
                skuIds.add(k.skuId);
                rows++;
            }
        return rows;
    }

    /** 노출 SKU의 출고 예정 고지 시작 (SKU 예외 일정이 있고 아직 시작 전일 때, PC-305 A). 컬러가 공개된 뒤에만 부른다 */
    public boolean startSkuSchedule(Locked l, DisplaySource.Sku k) {
        if (l.style.discontinued() || !"Y".equals(k.displayYn) || k.shipmentExpectedStartDt == null || k.shipmentScheduleDisplayStartAt != null) return false;
        write(l, List.of(DisplayContents.skuSchedule(k)));
        mapper.markSkuSchedule(k.skuId, l.at, new DisplayAudit());
        k.shipmentScheduleDisplayStartAt = l.at;
        return true;
    }

    /** 이미 공개된 스타일에서 컬러나 사이즈가 새로 보여 화면의 실측표가 달라지면 실측표 기록도 새 버전으로 (STB-106). 같으면 아무것도 하지 않는다 */
    boolean sizeGuideChanged(Locked l, long styleColorId) {
        StatusHistRow ap = approval(l.style.styleId, styleColorId);
        Long approver = ap != null && "ADMIN".equals(String.valueOf(ap.getCreatedByTypeCd())) ? Long.valueOf(ap.getCreatedBy()) : null;
        return versioner.refreshSizeGuide(l, new DisplayVersioner.Meta("SOURCE_VALUE_CHANGED", "컬러나 사이즈를 공개해 실측표가 달라짐",
                l.style.responsibleMdAdminUserId, approver, ap == null ? null : ap.statusHistId));
    }

    /** 단종한 상품의 진행 중 표시 기록을 끝낸다 (STB-122) */
    int closeDiscontinued(Locked l, LocalDateTime at) {
        return versioner.closeDiscontinued(l.style.styleId, at);
    }

    private int write(Locked l, List<DisplayContents.Entry> entries) {
        for (DisplayContents.Entry e : entries) {
            DisplayHistInsert h = new DisplayHistInsert();
            h.styleId = l.style.styleId;
            h.styleColorId = e.styleColorId();
            h.skuId = e.skuId();
            h.styleDisplayContentTypeCd = e.typeCd();
            h.contentVer = mapper.nextVersionNo(h);
            h.contentJson = e.contentJson();
            h.contentHash = e.hash();
            h.contentSchemaVer = e.schemaVer();
            h.mediaEvidenceJson = e.mediaEvidenceJson();
            h.displayStartAt = l.at;
            // 작성 관리자는 담당 MD, 출고 예정일은 자동 반영이라 NULL (IM-174 A). 승인 근거는 컬러 행이면 컬러 승인, 없으면 스타일 승인 이력 (IM-178 A)
            boolean auto = "SHIPMENT_SCHEDULE".equals(e.typeCd());
            h.contentAuthorAdminUserId = auto ? null : l.style.responsibleMdAdminUserId;
            StatusHistRow ap = auto ? null : approval(l.style.styleId, e.styleColorId());
            if (ap != null) {
                h.approvalStatusHistId = ap.statusHistId;
                h.approvedByAdminUserId = "ADMIN".equals(String.valueOf(ap.getCreatedByTypeCd())) ? Long.valueOf(ap.getCreatedBy()) : null;
            }
            if ("ITEM_NOTICE".equals(e.typeCd())) {
                h.itemNoticeGroupCd = e.noticeGroupCd();
                h.noticeRegulationRevisionDt = props.noticeRegulationRevisionDt();
            }
            h.sourceVersionRefJson = e.sourceRefsJson();
            mapper.insertHist(h);
        }
        return entries.size();
    }

    /** 표시 버전의 근거 검수 승인 이력: 컬러는 그 컬러의 승인(나중 컬러, IM-184 A), 없으면 스타일의 마지막 승인 */
    private StatusHistRow approval(long styleId, Long styleColorId) {
        if (styleColorId != null) {
            StatusHistRow c = history.last("PRD_STYLE_COLOR", styleColorId, "FIRST_APPROVED_AT", "APPROVED");
            if (c != null) return c;
        }
        return history.last("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "APPROVED");
    }
}
