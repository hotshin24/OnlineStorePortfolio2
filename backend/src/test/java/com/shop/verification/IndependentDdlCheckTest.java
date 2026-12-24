package com.shop.verification;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번의 독립 대조 스크립트를 GitHub의 db-test에서 돌리는 껍데기. s23 브랜치에만 두고 main과 next에는 넣지 않는다. 맥북에서는 돌지 않는다 */
@EnabledIfEnvironmentVariable(named = "GITHUB_ACTIONS", matches = "true")
class IndependentDdlCheckTest {

    @Test
    @DisplayName("2차 V파일이 1차 자료를 바꾸지 않고, 제약의 판정이 23번의 기대값과 같다")
    void phase2() throws Exception {
        run("run_prm.py");
    }

    @Test
    @DisplayName("상품평 V파일이 앞의 자료를 바꾸지 않고, 제약의 판정이 23번의 기대값과 같다")
    void review() throws Exception {
        run("run_rvw.py");
    }

    private static void run(String script) throws Exception {
        Path root = Path.of("..").toRealPath();
        Path log = Path.of("build", script + ".log").toAbsolutePath();
        Process p = new ProcessBuilder("python3", "-u", "docs/db/2-4차검증/도구/" + script).directory(root.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        boolean done = p.waitFor(40, TimeUnit.MINUTES);
        String out = java.nio.file.Files.readString(log);
        System.out.println(out);
        assertThat(done).as("40분 안에 끝남").isTrue();
        assertThat(p.exitValue()).as(out).isZero();
        assertThat(out).contains("끝: 모두 맞음");
    }
}
