package com.shop.payment.api;

import com.shop.admin.web.AdminPermission;
import com.shop.payment.mapper.PaymentMapper;
import com.shop.payment.pg.PgClient;
import com.shop.payment.pg.TossTestPgClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/admin/pg-settings")
public class PgEnvironmentController {
    private final PaymentMapper mapper;
    private final List<PgClient> clients;
    private final String type;
    public PgEnvironmentController(PaymentMapper mapper, List<PgClient> clients, @Value("${shop.payment.pg.client:fake}") String type) {
        this.mapper = mapper; this.clients = clients; this.type = type;
    }
    @GetMapping("/environment")
    @AdminPermission(menu = "PAY_PG_SETTING", action = "READ")
    public Map<String, Object> environment() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("pg", "toss-test".equals(type) ? "TOSS_TEST" : "FAKE");
        result.put("counts", mapper.pgEnvironmentCounts());
        result.put("countSource", "PERSISTED_PAYMENT_ROWS");
        result.put("connection", clients.stream().filter(c -> c instanceof TossTestPgClient)
                .map(c -> ((TossTestPgClient)c).connectionStatus()).findFirst().orElse(Map.of("status", "LOCAL_FAKE")));
        return result;
    }
}
