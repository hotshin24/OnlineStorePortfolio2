// 백엔드 (구현 결정 IM-1 A, IM-16 A Gradle Kotlin DSL, IM-18 A 단일 모듈)
plugins {
    // 이 컴퓨터에 없는 Java 25를 toolchain이 내려받게 한다
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
rootProject.name = "shop-backend"
