import java.security.MessageDigest

// 백엔드 빌드 (구현 결정 IM-2 A Java 25 + Spring Boot 4.x, IM-3 A MyBatis, IM-5 A Testcontainers, IM-16 A, IM-18 A)
plugins {
    java
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.shop"
version = "0.0.1-SNAPSHOT"

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

repositories { mavenCentral() }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    // 관측 (구현 IM-1050): JVM·GC·연결 풀·API 지표. 관리 주소는 HTTP로 열지 않는다 (application.yml management)
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // 인증 (IM-7 A, IM-20 A Spring Security + 리소스 서버, IM-21 A Nimbus HS256, IM-22 A Argon2PasswordEncoder + BouncyCastle)
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-mysql")
    implementation("org.mybatis.spring.boot:mybatis-spring-boot-starter:4.1.0")
    // 통계 엑셀 내려받기 (구현 IM-223 A, 스트리밍 SXSSF)
    implementation("com.anthropic:anthropic-java:3.24.0")   // AI 모델 호출 (기본은 꺼짐)
    implementation("org.apache.poi:poi-ooxml:5.4.1")
    runtimeOnly("com.mysql:mysql-connector-j")
    // API 문서 (구현 IM-342 A): OpenAPI 명세 → 화면 앱의 openapi-typescript 타입. 로컬에서만 켬 (shop.openapi.enabled)
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.3.0")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-mysql")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Flyway 파일은 저장소의 db/migration/ (DDL 생성기 출력, IM-1 A·IM-4 A)을 classpath:db/migration으로 넣는다
// AI 서비스의 검증 상태(센터-2 A): 검증에 영향을 주는 소스마다 지문을 세어 앱에 넣는다. 검증한 때의 지문과 다르면 앱이 재검증 대기로 보인다.
// 같은 셈을 tools/ai_verification.py가 옛 커밋에서도 한다. 검증 기록과 그 규칙(verify 폴더, verification*.tsv)은 세지 않는다
val aiSources by tasks.registering {
    val root = layout.projectDirectory.dir("src/main").asFile
    val rules = layout.projectDirectory.file("src/main/resources/ai/verification_sources.tsv").asFile
    val out = layout.buildDirectory.file("ai-sources/ai/source_files.tsv")
    inputs.files(fileTree("src/main") { include("**/*.java", "**/*.xml", "resources/ai/**"); exclude("**/._*") }).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(out)
    doLast {
        val prefixes = rules.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore('\t') }
        val lines = root.walkTopDown().filter { it.isFile && !it.name.startsWith("._") && it.name != ".DS_Store" }
            .map { it.relativeTo(root).invariantSeparatorsPath to it }
            .filter { (path, _) -> prefixes.any { path.startsWith(it) } && !path.startsWith("java/com/shop/ai/verify/") && !path.startsWith("resources/ai/verification") }
            .map { (path, f) -> path + "\t" + MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) } }
            .sorted().toList()
        out.get().asFile.apply { parentFile.mkdirs(); writeText(lines.joinToString("\n", postfix = "\n")) }
    }
}

tasks.processResources {
    from(aiSources) { into("ai") }
    from("../db/migration") { into("db/migration") }
    from("../db/callback") { into("db/callback") }   // 마이그레이션 뒤 앱 계정 권한 (SY-29 A)
    from("../db/accounts") { into("db/accounts") }   // 작업 계정의 표 권한 (STB-117)
}
// 테스트 DB 서버 설정: 로컬 DB와 같은 db/conf/my.cnf. Testcontainers MySQL은 /etc/mysql/conf.d를 통째로 덮으므로 설정 폴더로 넘긴다
tasks.processTestResources {
    from("../db/conf") { into("mysql-conf") }
    from("../tools/pdfgen/util/policy_keys_later.tsv") { into("policy") }   // 2차 표시 정책 키 목록 (구현 IM-966 B, 단일 출처)
    from("../tools/pdfgen/util/policy_keys_next.tsv") { into("policy") }   // 2~4차 정책 키 목록 (next)
}

tasks.withType<Test> {
    useJUnitPlatform()
    maxHeapSize = "1536m"   // 기본 512MB로는 시험 묶음 30개를 한 번에 돌릴 때 모자랐다 (GitHub 51726296543, 2번)
    systemProperty("user.timezone", "Asia/Seoul")
    testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// 로컬 첫 관리자 손 SQL 값 계산 (IM-120 A, 로컬 DB 사용법 5-3). 테스트 소스의 도구라 운영 jar에는 들어가지 않는다
tasks.register<JavaExec>("adminSecrets") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.shop.admin.tool.AdminSecrets")
}

// 마이그레이션만 하고 끝남 (STB-117): 소유 계정의 비밀번호를 서버에 주지 않으려고 따로 돌린다 (com.shop.DbMigrate)
tasks.register<JavaExec>("dbMigrate") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.shop.DbMigrate")
}

// 로컬 화면용 데모 데이터 (구현 IM-337 A, IM-344 A): db/demo/demo.sql + 시안 이미지 복사 + 데모 회원·관리자 비밀번호. 빈 로컬 DB에 한 번
tasks.register<JavaExec>("demoSeed") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.shop.demo.DemoSeed")
}

// 관리자 화면용 데모 주문 (관리자 02 뒤): demoSeed 뒤 빈 주문에 한 번. 실제 서비스를 시계를 옮겨 가며 부른다 (com.shop.demo.DemoOrders)
tasks.register<JavaExec>("demoOrders") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.shop.demo.DemoOrders")
}

// 관리자 08 검수 흐름 데모 (IM-617 B): demoOrders 뒤 한 번. 검수 대기 사진·수정 검수·판매 중지를 실제 서비스로 (com.shop.demo.DemoProducts)
tasks.register<JavaExec>("demoProducts") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.shop.demo.DemoProducts")
}

// 운영 담당자가 환경 변수를 주입하여 명시적으로 실행한다.
tasks.register<JavaExec>("tossTestConnectionCheck") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.shop.payment.pg.TossTestConnectionCheck")
}

// C42-012: 오너 승인 뒤 shop-expo에서만. 기본 실행은 없고 명세/구간/승인 표지가 필수.
tasks.register<JavaExec>("expoOrders") {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.shop.demo.ExpoOrders")
}
