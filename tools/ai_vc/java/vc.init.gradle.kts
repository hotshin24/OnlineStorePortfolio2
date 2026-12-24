// 시험용 복사본에서만 쓴다: 테스트 클래스를 컴파일하고 데모 작업과 같은 실행 경로를 파일로 적는다
allprojects { afterEvaluate { if (tasks.findByName("demoOrders") != null) tasks.register("vcClasspath") {
    val cp = tasks.named("demoOrders", JavaExec::class.java).get().classpath; dependsOn("testClasses"); val out = System.getenv("VC_CP_FILE"); doLast { File(out).writeText(cp.asPath) } } } }
