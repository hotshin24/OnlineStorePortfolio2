package com.shop.ops;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 미리 잰 시험 결과 읽기 (구현 IM-1056) */
class TestResultServiceTest {

    /** docs/AI발표시연_시스템고도화.md 3장의 예시 줄 그대로 (커밋과 accelerated를 채움) */
    static final String RACE = "{\"block\":\"RACE\",\"result\":\"PASS\",\"commit\":\"abcdef12\",\"at\":\"2026-12-26 10:00\",\"env\":\"격리 DB shop-chaos, 맥북 한 대\",\"model\":\"없음\",\"accelerated\":false,\"runs\":3,"
            + "\"values\":{\"buyers\":50,\"sold\":1,\"stockNegative\":0,\"duplicateOrders\":0,\"duplicatePayments\":0},\"evidence\":\"결과 파일 이름\",\"note\":\"\"}";

    @TempDir Path dir;

    private TestResultService.Results read(String name, String... lines) throws Exception {
        Files.write(dir.resolve(name), List.of(lines));
        return new TestResultService(dir.toString()).read();
    }

    @Test
    @DisplayName("폴더를 정하지 않으면 꺼짐이고, 폴더가 없어도 오류가 아니다")
    void off() {
        assertThat(new TestResultService("").read().enabled()).isFalse();
        assertThat(new TestResultService(dir.resolve("none").toString()).read().items()).isEmpty();
    }

    @Test
    @DisplayName("시험마다 마지막 줄을 쓰고 앞의 실패도 센다. 마지막이 실패면 실패다")
    void last() throws Exception {
        String fail = RACE.replace("PASS", "FAIL");
        var r = read("시험결과_14번.jsonl", fail, RACE, "", RACE.replace("RACE", "RESTART"), fail.replace("RACE", "RESTART"));
        assertThat(r.items()).extracting(TestResultService.Result::block).containsExactly("RACE", "RESTART");
        assertThat(r.items().get(0).passed()).isTrue();
        assertThat(r.items().get(0).failedCnt()).isEqualTo(1);
        assertThat(r.items().get(0).recordedCnt()).isEqualTo(2);
        assertThat(r.items().get(0).values()).containsEntry("buyers", 50);
        assertThat(r.items().get(1).passed()).isFalse();
        assertThat(TestResultService.parse(RACE.replace("\"accelerated\":false", "\"accelerated\":true")).accelerated()).isTrue();
        assertThat(r.unreadableLineCnt()).isZero();
    }

    @Test
    @DisplayName("마지막이 판정 불가면 앞의 통과가 아니라 판정 불가로 나오고, 통과로도 실패로도 세지 않는다. 처음 보는 시험 이름도 나온다")
    void undecided() throws Exception {
        String cost = RACE.replace("RACE", "METRICS_COST");
        var r = read("시험결과_14번.jsonl", cost, cost.replace("PASS", "UNDECIDED"), RACE.replace("RACE", "RESTART_TOOL"));
        assertThat(r.items()).extracting(TestResultService.Result::block).containsExactly("METRICS_COST", "RESTART_TOOL");
        assertThat(r.items().get(0).result()).isEqualTo("UNDECIDED");
        assertThat(r.items().get(0).passed()).isFalse();
        assertThat(r.items().get(0).failedCnt()).isZero();
        assertThat(r.unreadableLineCnt()).isZero();
    }

    @Test
    @DisplayName("같은 시험에 가속 줄이 뒤에 와도 실제 시간의 줄이 그대로 나온다. 둘은 따로 센다")
    void acceleratedApart() throws Exception {
        var r = read("시험결과_14번.jsonl", RACE.replace("PASS", "FAIL"), RACE.replace("\"accelerated\":false", "\"accelerated\":true"));
        assertThat(r.items()).extracting(TestResultService.Result::accelerated).containsExactly(false, true);
        assertThat(r.items()).extracting(TestResultService.Result::result).containsExactly("FAIL", "PASS");
        assertThat(r.items()).extracting(TestResultService.Result::recordedCnt).containsExactly(1, 1);
    }

    @Test
    @DisplayName("깨진 줄, 날짜·환경·커밋이 없는 줄, 값에 글이 든 줄은 쓰지 않고 몇 줄인지 알린다")
    void unreadable() throws Exception {
        var r = read("시험결과_14번.jsonl", "{\"block\":", RACE.replace("2026-12-26 10:00", ""), RACE.replace("격리 DB shop-chaos, 맥북 한 대", " "), RACE.replace("abcdef12", "없음"),
                RACE.replace("\"sold\":1", "\"sold\":\"20261209-EC9BUU\""), RACE.replace("\"runs\":3", "\"runs\":0"), "[]", RACE.replace("\"accelerated\":false,", ""));
        assertThat(r.items()).isEmpty();
        assertThat(r.unreadableLineCnt()).isEqualTo(8);
    }

    @Test
    @DisplayName("정해진 두 파일만 읽는다. 맥이 풀어 쓴 한글 이름도 읽고, 다른 파일과 바로가기는 읽지 않는다")
    void files() throws Exception {
        Path other = Files.writeString(dir.resolve("other.jsonl"), RACE);
        assertThat(new TestResultService(dir.toString()).read().items()).isEmpty();
        Files.createSymbolicLink(dir.resolve("시험결과_13번.jsonl"), other);
        assertThat(new TestResultService(dir.toString()).read().items()).isEmpty();
        assertThat(read(Normalizer.normalize("시험결과_14번.jsonl", Normalizer.Form.NFD), RACE).items()).hasSize(1);
    }
}
