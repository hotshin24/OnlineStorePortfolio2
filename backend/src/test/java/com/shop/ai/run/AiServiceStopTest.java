package com.shop.ai.run;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.run.AiRunService.Stop;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** 서버의 설정이 새 요청을 막는 까닭. DB와 모델을 쓰지 않는다 */
class AiServiceStopTest {

    private static Map<String, AiDefinition> definitions(String vendor) {
        return new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions(vendor);
    }

    private static AiProperties props(String customerOpen, boolean photoExternal, List<String> hidden, boolean photoOpen) {
        return new AiProperties(new com.shop.ai.model.AiModelSettings(com.shop.ai.model.AiModelSettings.Mode.ANTHROPIC, false, null, null, null), "t", null, null, null, customerOpen, photoExternal, true, hidden, null, photoOpen);
    }

    @Test
    @DisplayName("까닭 넷이 저마다 나오고, 겹치면 모두 나온다")
    void reasons() {
        Map<String, AiDefinition> real = definitions("ANTHROPIC"), fake = definitions("FAKE");
        AiProperties closed = props(null, false, List.of("SALES_ANALYST", "IMAGE_PRODUCT_FINDER"), false), open = props("true", true, List.of(), true);
        assertThat(AiRunService.stops(closed, real.get("IMAGE_PRODUCT_FINDER"))).containsExactly(Stop.HIDDEN, Stop.PHOTO_CLOSED, Stop.PHOTO_NOT_EXTERNAL, Stop.CUSTOMER_CLOSED);
        assertThat(AiRunService.stops(closed, fake.get("IMAGE_PRODUCT_FINDER"))).containsExactly(Stop.HIDDEN, Stop.PHOTO_CLOSED);
        assertThat(AiRunService.stops(closed, real.get("PRODUCT_FINDER"))).containsExactly(Stop.CUSTOMER_CLOSED);
        assertThat(AiRunService.stops(closed, real.get("SALES_ANALYST"))).containsExactly(Stop.HIDDEN);
        assertThat(AiRunService.stops(closed, real.get("PRICE_REVIEW"))).as("관리자 것은 고객에게 여는 값과 관계없다").isEmpty();
        real.values().forEach(d -> assertThat(AiRunService.stops(open, d)).as(d.code()).isEmpty());
    }

    @Test
    @DisplayName("실제 모델은 숨김 목록에서 제외한 도우미만 열고 일괄 설정은 닫는다")
    void selectiveOpening() {
        Map<String, AiDefinition> real = definitions("ANTHROPIC");
        List<String> hidden = AiProperties.HIDDEN.stream().filter(a -> !a.equals("VOICE_SHOPPING")).toList();
        AiProperties selected = props("true", false, hidden, true).closed(real.keySet());
        assertThat(selected.hiddenChats()).containsExactlyElementsOf(hidden);
        assertThat(AiRunService.stops(selected, real.get("VOICE_SHOPPING"))).isEmpty();
        hidden.forEach(a -> assertThat(AiRunService.stops(selected, real.get(a))).contains(Stop.HIDDEN));
        for (List<String> value : List.of(List.of("NONE"), List.<String>of(), List.of("UNKNOWN"))) {
            AiProperties closed = props("true", false, value, true).closed(real.keySet());
            assertThat(closed.hiddenChats()).containsAll(AiProperties.HIDDEN);
        }
    }

    @Test
    @DisplayName("등록되는 도우미는 모두 서비스 목록에 있고 고객·관리자의 나눔이 정의와 같다. 목록은 15개이고 겹치지 않는다")
    void listed() {
        definitions("FAKE").values().forEach(d -> assertThat(d.forAdmin() ? AiServiceStatus.ADMIN : AiServiceStatus.CUSTOMER).contains(d.code()));
        List<String> all = Stream.of(AiServiceStatus.CUSTOMER, AiServiceStatus.ADMIN, AiServiceStatus.TEST).flatMap(List::stream).toList();
        assertThat(all).hasSize(15);
        Set<String> once = new HashSet<>(all);
        assertThat(once).hasSize(15).containsAll(AiMeeting.MEMBERS);
    }
}
