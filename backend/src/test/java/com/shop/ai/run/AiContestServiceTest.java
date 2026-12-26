package com.shop.ai.run;

import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 쇼핑 대회의 기록 읽기 (DB 없음) */
class AiContestServiceTest {

    @TempDir
    Path dir;

    private AiContestService service() { return new AiContestService(new AiProperties(null, "t", "시험", dir.toString(), null, null, false)); }

    private static String customer(String persona, boolean fake, String model, String commit, boolean success) {
        return "{\"personaCd\":\"%s\",\"personaNm\":\"고객\",\"goalNm\":\"과제\",\"fake\":%s,\"modelNm\":\"%s\",\"commit\":\"%s\",\"started\":true,\"success\":%s,\"steps\":[],\"route\":[],\"problems\":[]}".formatted(persona, fake, model, commit, success);
    }

    private void write(String name, String... customers) throws IOException {
        Files.createDirectories(dir.resolve("contests"));
        Files.writeString(dir.resolve("contests").resolve(name), "{\"contestNo\":\"r11\",\"openedAt\":\"2026-12-27T10:00:00\",\"modelNm\":\"m\",\"fake\":false,\"commit\":\"abc\",\"notes\":[\"메모\"],\"total\":{\"costUsd\":0.01},\"customers\":[" + String.join(",", customers) + "]}");
    }

    @Test
    @DisplayName("새것부터 보이고 깨진 파일은 수만 세며, 고객은 성공과 상관없이 번호 차례다. 한 명이라도 가짜면 가짜로 적는다")
    void listAndOrder() throws IOException {
        write("r11_20261227-100000.json", customer("P7", false, "m", "abc", true), customer("P1", false, "m", "abc", false));
        write("r02_20261227-120000.json", customer("P1", true, "fake", "abc", false));
        Files.writeString(dir.resolve("contests/r12_20261227-130000.json"), "{\"contestNo\":\"r12\",\"customers\":[{}]}");
        Files.writeString(dir.resolve("contests/notes.json"), "{}");
        Map<String, Object> l = service().list();
        assertThat((List<?>) l.get("items")).extracting(x -> ((Map<?, ?>) x).get("id") + "/" + ((Map<?, ?>) x).get("fake") + "/" + ((Map<?, ?>) x).get("successCnt")).containsExactly("r02_20261227-120000/true/0", "r11_20261227-100000/false/1");
        assertThat(l).containsEntry("unreadableCnt", 1);
        Map<String, Object> one = service().get("r11_20261227-100000");
        assertThat(one).containsEntry("comparable", true).containsEntry("notes", List.of("메모"));
        assertThat(one.get("customers").toString()).matches("(?s).*P1.*P7.*");
    }

    @Test
    @DisplayName("모델, 코드 버전, 가짜 여부가 섞이면 나란히 견줄 수 없다고 알리고, 가짜가 섞인 회차는 가짜로 적는다")
    void mixed() throws IOException {
        write("r11_20261227-100000.json", customer("P1", false, "m", "abc", true), customer("P4", true, "fake", "abd", true));
        Map<String, Object> one = service().get("r11_20261227-100000");
        assertThat(one).containsEntry("comparable", false).containsEntry("fake", true);
        assertThat((List<?>) one.get("differ")).hasSize(3);
    }

    @Test
    @DisplayName("이름이 맞는 파일만 열고, 폴더 밖의 이름과 없는 회차, 정하지 않은 폴더는 없는 것으로 답한다")
    void names() throws IOException {
        write("r11_20261227-100000.json", customer("P1", false, "m", "abc", true));
        Files.writeString(dir.resolve("secret.json"), "{}");
        for (String id : List.of("../secret", "r11_20261227-100000.json", "r99_20261227-100000", "")) assertThatThrownBy(() -> service().get(id)).isInstanceOf(BusinessException.class);
        assertThat(new AiContestService(new AiProperties(null, "t", "시험", null, null, null, false)).list()).containsEntry("items", List.of());
    }
}
