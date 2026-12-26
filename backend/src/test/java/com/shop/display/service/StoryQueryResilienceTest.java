package com.shop.display.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.core.read.ListAppender;
import com.shop.common.web.SalesChannel;
import com.shop.display.domain.DisplayRows.Kind;
import com.shop.display.domain.DisplayRows.Version;
import com.shop.display.mapper.DisplayMapper;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class StoryQueryResilienceTest {
    @Test
    void malformedSnapshotsAreSkippedWithWarningWhileHealthyStoryRemains() {
        DisplayMapper mapper = mock(DisplayMapper.class);
        DisplayFlowService flow = mock(DisplayFlowService.class);
        ProductQueryService products = mock(ProductQueryService.class);
        LocalDateTime now = LocalDateTime.of(2026, 12, 26, 18, 0);
        when(flow.now()).thenReturn(now);
        String good = """
                {"contentNo":"CNT2612-9001","type":"LOOK","title":"정상 글","image":"contents/a.jpg",
                 "blocks":[{"kind":"PHOTO","image":"contents/a.jpg","products":[{"styleNo":"COAT","styleColorId":1}]}]}
                """;
        Version healthy = version(1, good, now);
        Logger logger = (Logger) LoggerFactory.getLogger(StoryQueryService.class);
        ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            for (String bad : List.of("{", "null", "{\"title\":\"출근룩 코디 5가지\",\"sponsored\":\"광고\"}",
                    good.replace("\"products\":[{\"styleNo\":\"COAT\",\"styleColorId\":1}]", "\"products\":{}"),
                    good.replace("\"styleColorId\":1", "\"styleColorId\":null"),
                    good.replace("\"styleColorId\":1", "\"styleColorId\":1,\"x\":12"))) {
                when(mapper.findOpenAll(Kind.CONTENT, now)).thenReturn(List.of(version(2, bad, now), healthy));
                StoryQueryService service = new StoryQueryService(mapper, products, flow);
                assertThat(service.ofProduct(SalesChannel.PC, "COAT")).extracting(StoryQueryService.StoryLink::contentNo)
                        .containsExactly("CNT2612-9001");
                assertThat(service.list(SalesChannel.PC, null, null, null).items()).extracting(StoryQueryService.StoryView::contentNo)
                        .containsExactly("CNT2612-9001");
                assertThat(service.story(SalesChannel.PC, "CNT2612-9001").blocks()).hasSize(1);
            }
            assertThat(logs.list).hasSize(18).allSatisfy(event -> {
                assertThat(event.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
                assertThat(event.getFormattedMessage()).contains("contentId=2", "publishHistId=2");
            });
            verify(products, times(6)).cards(SalesChannel.PC, List.of("COAT"));
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    private static Version version(long id, String json, LocalDateTime now) {
        Version v = new Version();
        v.displayContentId = id;
        v.displayPublishHistId = id;
        v.firstStartAt = now;
        v.contentJson = json;
        return v;
    }
}
