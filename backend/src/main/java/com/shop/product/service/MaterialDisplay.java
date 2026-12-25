package com.shop.product.service;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.product.domain.DisplaySource;
import com.shop.product.domain.FabricRows.*;
import com.shop.product.mapper.FabricMapper;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.*;

/** 상품의 표시 내용을 만들 때 원단에서 나온 소재 글과 게시 중인 기능성 표시를 더한다. 표시 이력과 관리자의 미리 보기가 같은 글을 쓴다 */
@Component
public class MaterialDisplay {

    private final FabricMapper mapper;
    private final CodeCache codes;

    public MaterialDisplay(FabricMapper mapper, CodeCache codes) {
        this.mapper = mapper;
        this.codes = codes;
    }

    public void fill(DisplaySource.Style s, List<DisplaySource.Color> colors, LocalDateTime at) {
        List<StyleFabric> rows = mapper.findCurrent(s.styleId);
        s.materialText = text(s.styleId, rows, colors);
        s.materialRowIds = s.materialText == null ? List.of() : rows.stream().map(r -> r.styleFabricId).sorted().toList();
        s.claims = mapper.findPosted(s.styleId, at.toLocalDate());
    }

    /** 승인된 컬러마다. 승인된 컬러가 없으면 만들지 않는다 */
    public String text(long styleId, List<StyleFabric> rows, List<DisplaySource.Color> colors) {
        if (rows.isEmpty()) return null;
        Map<Long, String> names = new LinkedHashMap<>();
        for (DisplaySource.Color c : colors) if (c.firstApprovedAt != null) names.put(c.styleColorId, c.colorDisplayNm);
        return MaterialText.of(rows, names, pieces(styleId), this::name);
    }

    private Map<Integer, String> pieces(long styleId) {
        StyleRef s = mapper.findStyle(styleId);
        if (!"SET".equals(s.styleCompositionTypeCd)) return Map.of(1, "");
        Map<Integer, String> given = new HashMap<>(), out = new LinkedHashMap<>();
        for (Piece p : mapper.findPieces(styleId)) if (p.nm != null) given.put(p.pieceSn, p.nm);
        for (int i = 1; i <= s.pieceQty; i++) out.put(i, given.getOrDefault(i, "구성품 " + i));
        return out;
    }

    private String name(String group, String code) {
        CodeRows.Value v = codes.find(group, code);
        return v == null ? code : v.codeNm;
    }
}
