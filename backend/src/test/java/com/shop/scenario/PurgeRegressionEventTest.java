package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

/** 같은 파기 비교를 DB 이벤트의 격리 수준(REPEATABLE READ)으로 한 번 더 (4번 세션, STB-12) */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class PurgeRegressionEventTest extends PurgeRegressionTest {
    @Override boolean eventIsolation() { return true; }
}
