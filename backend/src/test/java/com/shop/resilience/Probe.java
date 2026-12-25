package com.shop.resilience;

import com.shop.ai.run.AiEngine;
import com.sun.management.OperatingSystemMXBean;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.tomcat.util.threads.ThreadPoolExecutor;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;

/** 어디서 기다렸는지 가리려고 0.25초마다 메모리의 값만 읽어 적는다 (구현 IM-1076). DB는 읽지 않는다. 파일이 정해졌을 때만 켠다 */
final class Probe {

    private Probe() {}

    static void start(ConfigurableApplicationContext ctx, String file) {
        if (file == null || file.isBlank()) return;
        var pool = ctx.getBean(HikariDataSource.class);
        var ai = ctx.getBean(AiEngine.class);
        var tomcat = (ThreadPoolExecutor) ((TomcatWebServer) ((WebServerApplicationContext) ctx).getWebServer()).getTomcat().getConnector().getProtocolHandler().getExecutor();
        var os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        Thread.ofPlatform().daemon().name("chaos-probe").start(() -> {
            try (var out = new PrintWriter(Files.newBufferedWriter(Path.of(file), StandardOpenOption.CREATE, StandardOpenOption.APPEND), true)) {
                while (true) {
                    var p = pool.getHikariPoolMXBean();
                    var l = ai.load();
                    long gc = ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(GarbageCollectorMXBean::getCollectionTime).sum();
                    out.printf(Locale.ROOT, "{\"t\":%.3f,\"dbActive\":%d,\"dbWaiting\":%d,\"http\":%d,\"threads\":%d,\"cpuMs\":%d,\"systemCpu\":%.3f,\"gcMs\":%d,\"aiRuns\":%d,\"aiCalls\":%d,\"aiDb\":%d}%n", System.currentTimeMillis() / 1000.0,
                            p.getActiveConnections(), p.getThreadsAwaitingConnection(), tomcat.getActiveCount(), ManagementFactory.getThreadMXBean().getThreadCount(), os.getProcessCpuTime() / 1_000_000, os.getCpuLoad(), gc, l.runs(), l.modelCalls(), l.dbAccesses());
                    Thread.sleep(250);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }
}
