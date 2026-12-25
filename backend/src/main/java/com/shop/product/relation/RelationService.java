package com.shop.product.relation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.FeaturedCard;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 담당자가 고른 연관 상품 (PC-403 A, PC-406 A). 저절로 고른 것은 저장하지 않는다.
 * 고른 것이 없거나 모두 살 수 없으면 빈 목록을 주고, 화면이 같은 분류의 신상품을 대신 보인다.
 */
@Service
public class RelationService {

    /** 상세의 "어울리는 상품" */
    static final List<String> PAIRS = List.of("COORDINATION", "SETUP_PAIR");
    static final Set<String> TYPES = Set.of("COORDINATION", "SETUP_PAIR", "SUBSTITUTE", "SUCCESSOR");
    static final int MAX_PER_STYLE = 60;

    /** @param styleColorId 이 컬러를 골랐을 때 보인다. null이면 모든 컬러 */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Group(Long styleColorId, List<Item> items) {}

    /** @param title 담당자가 적은 말. null이면 화면의 기본 말 */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(@com.fasterxml.jackson.annotation.JsonUnwrapped FeaturedCard card, String relationTypeCd, String title) {}

    /** @param rowVer 고칠 때만 */
    public record Input(Long styleColorId, String relatedStyleNo, Long relatedStyleColorId, String relationTypeCd, String title, Integer sortSn, LocalDateTime displayStartAt, LocalDateTime displayEndAt,
                        String useYn, Integer rowVer) {}

    private final RelationMapper mapper;
    private final ProductQueryService products;
    private final NamedLock names;
    private final Clock clock;

    public RelationService(RelationMapper mapper, ProductQueryService products, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.products = products;
        this.names = names;
        this.clock = clock;
    }

    /** 지금 살 수 있는 것만. 판매 중지, 단종, 품절, 숨긴 컬러는 빠진다 */
    public List<Group> pairings(SalesChannel channel, String styleNo) {
        List<RelationMapper.Pick> picks = mapper.findPicks(styleNo, PAIRS, LocalDateTime.now(clock));
        if (picks.isEmpty()) return List.of();
        Map<String, ProductCard> cards = products.cards(channel, picks.stream().map(RelationMapper.Pick::styleNo).distinct().toList()).stream()
                .collect(Collectors.toMap(c -> c.styleNo, Function.identity()));
        Map<Long, List<Item>> groups = new LinkedHashMap<>();
        for (RelationMapper.Pick p : picks) {
            ProductCard card = cards.get(p.styleNo());
            if (card == null || card.colors.stream().noneMatch(c -> (p.relatedStyleColorId() == null || p.relatedStyleColorId().equals(c.styleColorId)) && c.sizes.stream().anyMatch(z -> z.purchasable))) continue;
            List<Item> items = groups.computeIfAbsent(p.styleColorId(), k -> new ArrayList<>());
            if (items.stream().anyMatch(i -> i.card().card().styleNo.equals(p.styleNo()) && Objects.equals(i.card().featuredStyleColorId(), p.relatedStyleColorId()))) continue;   // 코디와 셋업에 함께 고른 것
            items.add(new Item(new FeaturedCard(card, p.relatedStyleColorId()), p.relationTypeCd(), p.relationTitleNm()));
        }
        return groups.entrySet().stream().map(e -> new Group(e.getKey(), e.getValue())).toList();
    }

    public List<RelationMapper.AdminRow> list(long styleId) { return mapper.findForAdmin(styleId); }

    public long styleOf(long id) {
        RelationMapper.Row r = mapper.find(id);
        if (r == null) throw notFound();
        return r.styleId;
    }

    @Transactional
    public long add(long adminId, long styleId, Input in) {
        return ActorContext.callAs(Actor.admin(adminId), () -> {
            RelationMapper.Row r = new RelationMapper.Row();
            r.styleId = styleId;
            r.registeredByAdminUserId = adminId;
            fill(r, in);
            if (mapper.countOfStyle(styleId) >= MAX_PER_STYLE) throw invalid("연관 상품은 한 상품에 " + MAX_PER_STYLE + "개까지입니다.");
            save(() -> mapper.insert(r));
            return r.styleRelationId;
        });
    }

    @Transactional
    public void change(long adminId, long id, Input in) {
        ActorContext.runAs(Actor.admin(adminId), () -> {
            RelationMapper.Row r = mapper.find(id);
            if (r == null) throw notFound();
            if (in.rowVer() == null) throw invalid("행 버전은 필수입니다.");
            r.rowVer = in.rowVer();
            fill(r, in);
            save(() -> RowVersions.requireUpdated(mapper.update(r), "PRD_STYLE_RELATION", id));
        });
    }

    @Transactional
    public void remove(long id, int rowVer) { RowVersions.requireUpdated(mapper.delete(id, rowVer), "PRD_STYLE_RELATION", id); }

    private void fill(RelationMapper.Row r, Input in) {
        String title = in.title() == null || in.title().isBlank() ? null : in.title().strip();
        if (!TYPES.contains(String.valueOf(in.relationTypeCd())) || title != null && title.length() > 50 || in.sortSn() != null && in.sortSn() < 1 || in.useYn() != null && !Set.of("Y", "N").contains(in.useYn())
                || in.displayStartAt() != null && in.displayEndAt() != null && !in.displayEndAt().isAfter(in.displayStartAt())) throw invalid("연관 상품의 내용을 확인해 주세요.");
        // 두 상품을 서로 잇는 저장이 겹치면 짝이 두 번 생기거나 후속이 돌 수 있어 한 줄로 세운다. 관리자가 드물게 하는 일이다
        names.lock(List.of("PRD_STYLE_RELATION"));
        if (mapper.lockStyle(r.styleId) == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "상품을 찾을 수 없습니다.");
        RelationMapper.Ref to = in.relatedStyleNo() == null ? null : mapper.findStyleByNo(in.relatedStyleNo().strip().toUpperCase());
        if (to == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "이을 상품을 찾을 수 없습니다.");
        if (to.styleId() == r.styleId) throw invalid("같은 상품은 이을 수 없습니다.");
        boolean moved = r.styleRelationId == null || r.relatedStyleId != to.styleId();
        if (moved && Set.of("SUSPENDED", "DISCONTINUED", "PRE_LAUNCH_DROPPED").contains(to.saleStatusCd())) throw invalid("판매 중지되거나 단종된 상품은 이을 수 없습니다.");
        if (in.styleColorId() != null && mapper.countColor(r.styleId, in.styleColorId()) == 0 || in.relatedStyleColorId() != null && mapper.countColor(to.styleId(), in.relatedStyleColorId()) == 0) throw invalid("컬러가 그 상품의 것이 아닙니다.");
        r.styleColorId = in.styleColorId();
        r.relatedStyleId = to.styleId();
        r.relatedStyleColorId = in.relatedStyleColorId();
        r.relationTypeCd = in.relationTypeCd();
        r.relationTitleNm = title;
        r.sortSn = in.sortSn() == null ? 1 : in.sortSn();
        r.displayStartAt = in.displayStartAt();
        r.displayEndAt = in.displayEndAt();
        r.useYn = in.useYn() == null ? "Y" : in.useYn();
        if (r.relationTypeCd.equals("SETUP_PAIR") && mapper.countReversed(r) > 0) throw duplicate();
        if (r.relationTypeCd.equals("SUCCESSOR") && mapper.reaches(r.relatedStyleId, r.styleId, r.styleRelationId)) throw invalid("후속 상품이 돌고 돌아 이 상품으로 옵니다.");
    }

    private static void save(Runnable write) {
        try {
            write.run();
        } catch (DuplicateKeyException e) {
            throw duplicate();
        }
    }

    private static BusinessException duplicate() { return new BusinessException(ErrorCode.STYLE_RELATION_DUPLICATE, "이미 이어 둔 상품입니다."); }
    private static BusinessException invalid(String why) { return new BusinessException(ErrorCode.STYLE_INPUT_INVALID, why); }
    private static BusinessException notFound() { return new BusinessException(ErrorCode.STYLE_NOT_FOUND, "연관 상품을 찾을 수 없습니다."); }
}
