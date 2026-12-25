package com.shop.inquiry.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.review.domain.ReviewRows.VisibleStyle;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

/** 고객에게 보이는 상품인지. 상품평 목록과 같은 판정을 쓴다 */
@Component
class QuestionStyles {

    private final ReviewMapper mapper;
    private final Clock clock;

    QuestionStyles(ReviewMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    long visible(SalesChannel channel, String styleNo) {
        VisibleStyle s = mapper.findVisibleStyle(styleNo, channel.name(), LocalDateTime.now(clock));
        if (s == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품이 없습니다.");
        return s.styleId;
    }
}
