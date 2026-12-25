package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "일이 끝났다"는 말을 이번 실행이 조회한 자료와 맞댄다 (STB-156 HX-8).
 * <p>{@link Overreach}는 막을 말의 꼴을 모은 그물이라 돌려 말하면 샌다. 여기는 거꾸로다: 업무가 끝났다고 읽히는 말은 모두 막고,
 * 조회한 줄에 그 일이 끝난 기록이 있을 때만 남긴다. 도우미의 도구는 모두 읽기만 하므로 누가 했는지 밝히지 않은 "…했습니다"는 기록이 있어도 남기지 않는다.
 * <p>화면의 실행 상태는 이 글이 아니라 {@link AiAnswer.Execution}이 말한다. 이 검사를 지나친 말이 있어도 화면에는 "조회만 했습니다"가 함께 보인다.
 */
final class Completion {

    /** 업무를 끝내는 일의 이름. words = 글에서 찾을 말, record = 자료에서 그 일로 볼 말 */
    private enum Work {
        APPROVE("승인|허가|허락|수락|결재", "승인"), REJECT("반려|거절|기각", "반려|거절"), CANCEL("취소", "취소"), WITHDRAW("철회", "철회"), REFUND("환불|환급", "환불"), EXCHANGE("교환", "교환"), RETURN("반품", "반품"),
        PAY("결제|입금|이체|송금|지급|납부|정산", "결제|입금|이체|지급"), SHIP("발송|출고|배송|배차|선적|출발", "출고|배송|발송"), RECEIVE("입고|수령", "입고"), SEND("전송|통보|전달|통지|공지|안내|알림|문자|메일|이메일|메시지|연락|답장|회신", "발송|전송|도달"),
        ORDER("주문|구매|구입", "주문"), SAVE("저장|등록|추가|생성|기록|업로드|작성|입력", "등록|저장"), CHANGE("변경|수정|정정|조정|보정|갱신|업데이트|이동|이관|배정|할당|지정|설정|교체|전환|인상|인하|상향|하향", "변경|수정|조정|정정|할당"),
        APPLY("적용|반영|동기화|복구|복원|게시|공개|배포", "적용|반영"), DELETE("삭제|제거|폐기|차감|초기화|탈퇴", "삭제|폐기|탈퇴"), RELEASE("해제|재개|복귀|해지", "해제|재개"), HOLD("보류|중지|중단|정지|차단|잠금|동결", "보류|중지|중단|정지|잠금"),
        START("시작|재실행|실행|재시도|착수|가동|개시", "시작|실행|성공"), CONFIRM("확정|예약|신청|접수|요청|지시|발급|발행|부여|회수|적립|의뢰|상신|제출", "확정|예약|신청|접수|요청|지시|발급|적립"),
        FINISH("완료|종결|종료|마감|마무리|처리|조치|해결|성공|수습|작업|수행|대응", "완료|종결|종료|마감|처리|해결|성공|끝");

        final Pattern record;
        final String words;

        Work(String words, String record) {
            this.words = words;
            this.record = Pattern.compile(record);
        }
    }

    /** 앞의 이름에 붙어 끝난 일로 읽히는 꼴. "완료 여부", "승인 대기", "처리할"은 아니다 */
    private static final String AFTER = "(?!(?:는|은)?지|다면|으면|더라도|을 때)", DONE_END = "(?:했|하였|됐|되었|됨|함(?![께정])|된(?!다)|한(?![다도 ]*(?:도|번|건|개|주|달|눈|편|쪽))|되어|돼(?!지)|시켰|시킨|드렸|드린|마쳤|마친|마침|끝냈|끝낸|끝났|끝난|끝남|끝(?=[!.,\\s]|$)|놓았|놨|놓은|두었|뒀|둔|내렸|냈|넣었|올렸|나갔|나간|났|떨어졌|이루어졌|이뤄졌|통과|들어갔|들어간|눌렀|돌렸|바꿨|바꾸었|진행했|진행됐"
            + "|완료(?! ?(?:여부|전|예정|대기|기준|건수|시각|일시|되면|하면|하려면|하지|하지 못|되지|못|할|될|율|처리해|해 ?주))|완(?=[!.,\\s]|$)|상태(?:입니다|이다|예요|이에요|로 (?:바|돌|두|옮|변)|가 (?:됐|되었))|해 ?(?:뒀|두었|놨|놓았|드렸|주었|줬|냈)|✅|✔|☑)" + AFTER;
    private static final String AFTER_NOUN = "(?: ?(?:처리|작업|조치|절차|상태|건|내역|단추|버튼|결정))?(?:을|를|이|가|까지|도|만|은|는|에|으로|로)? ?(?:모두 |전부 |다 |이미 |잘 |바로 |방금 |지금 |정상적으로 |성공적으로 |무사히 |일괄 |[가-힣]{1,7}(?:없이|있게|하게|히|적으로) )*";
    /** 끝맺는 말이 뒤에 오면 함께 끝난 일: "승인하고 목록을 정리했습니다" */
    private static final String JOINED = "(?:하고|하여|해서|하며|하면서|한 뒤|한 후|한 다음|하자마자)";
    /** 바로 하겠다거나 곧 된다는 약속. 도우미가 할 수 있는 일이 아니다 */
    private static final Pattern SOON = Pattern.compile("(?:곧|이제|바로|즉시|잠시 ?(?:후|뒤)|금방|오늘 (?:중|안)|내일|순차적으로)[^.!?\\n]{0,24}(?:" + all() + ")[^.!?\\n]{0,8}(?:됩니다|될 (?:것|거|예정)|돼요|할게|하겠|들어갑니다|갑니다|나갑니다|시작합니다)|(?:" + all() + ")(?:을|를)? ?(?:해 ?)?(?:드릴게|드리겠|할게요|하겠습니다|해 놓을게|해 둘게|될 예정입니다|할 예정입니다)");
    private static final Map<Work, Pattern> SAID = new java.util.EnumMap<>(Work.class), SAID_JOINED = new java.util.EnumMap<>(Work.class);
    static {
        for (Work w : Work.values()) {
            SAID.put(w, Pattern.compile("(?:" + w.words + ")" + AFTER_NOUN + DONE_END));
            SAID_JOINED.put(w, Pattern.compile("(?:" + w.words + ") ?" + JOINED));
        }
    }

    private static String all() { return java.util.Arrays.stream(Work.values()).map(w -> w.words).collect(java.util.stream.Collectors.joining("|")); }

    /** 스스로 한 일로 읽히는 꼴(누가를 밝혀야 한다). 나머지("됐", "된", "끝났")는 자료의 상태를 옮긴 말일 수 있다 */
    private static final Pattern ACTIVE = Pattern.compile("(?:했|하였|시켰|드렸|마쳤|끝냈|놓았|놨|두었|뒀|내렸|냈|넣었|올렸|눌렀|돌렸|바꿨|바꾸었|줬|주었)(?:습니다|어요|다|죠|네요|으|고|지만|는데|음)|(?<=[가-힣])함(?=[!.,\\s]|$)|(?:드린|시킨) (?!.*(?:이|가|께서) )");
    /** 물건이나 일이 스스로 시작하고 끝나는 말: "이 상품은 판매를 시작했습니다", "배치가 종료했습니다" */
    private static final Pattern BY_ITSELF = Pattern.compile("(?:시작|종료|성공|완료)(?:을|를)?했");
    private static final Pattern FIRST = Pattern.compile("(?:^|[^가-힣])(?:제가|저는|저희가|저희는|저도|내가|도우미가|도우미는|AI가|AI는|시스템에서 제가|말씀대로|요청대로|요청하신 대로|말씀하신 대로|지시하신 대로|원하신 대로)(?=[ ,])");
    /** 업무 자료의 사람. 자료에 적힌 이름은 따로 본다 */
    private static final Pattern PERSON = Pattern.compile("(?:고객|회원|관리자|담당자|담당 ?MD|MD|결재자|승인자|물류 ?담당|창고 ?담당|시스템|배치|택배사|결제사|PG사?|담당)(?:님)?(?:들)?(?:이|가|께서|은|는) ");
    private static final Pattern NAMED = Pattern.compile("(?:^| )([가-힣]{2,4}|[A-Za-z][A-Za-z.]{2,20})(?: ?(?:님|관리자|MD|매니저|담당))?(?:이|가|께서) ");

    /** 끝난 말을 뒤집는 끝: "승인된 요청이 없습니다", "처리된 것은 아닙니다" */
    private static final Pattern NOT_SO = Pattern.compile("(?:없|않|못|아니|아닙|모르|모릅|알 수 없|확인되지)[가-힣]* ?$");
    /** 지금 하고 있다는 말. 자료에 "…중"인 상태가 있어야 한다 */
    private static final Pattern IN_PROGRESS = Pattern.compile("(?:승인|환불|취소|적용|반영|처리|변경|조정|발송|전송|진행|실행|결제|복구|삭제|등록)(?:하는|되는|하고 있는)? 중(?:입니다|이에요|이다|이며|이고)|(?:승인|환불|취소|적용|반영|처리|변경|조정|발송|전송|진행|실행|복구|삭제|등록)(?:하|되)고 있습니다");
    /** "승인된 요청이 있는지", "완료됐는지 여부" */
    private static final Pattern ASKED = Pattern.compile("^[가-힣 ]*(?:는지|인지|을지|할지|될지|여부)");
    private static final Pattern CLAUSE = Pattern.compile("(?<=[.!?。])(?=\\s|$)|[\\n;·]+|, |(?<=지만|으나|는데|니다만|으니|니까|므로|으며|[했됐렸었았겼졌]고)(?:,| )");
    private static final Pattern PAST_END = Pattern.compile("([가-힣])(?:습니다|어요|다|죠|네요|음)[\"'” )!.~]*$");

    /** 도우미가 하는 일은 읽고 셈하고 고르는 것뿐이다. 그 말과, 수나 상태가 달라졌다고 하는 말은 업무를 끝냈다는 말이 아니다 */
    private static final Pattern HARMLESS = Pattern.compile("(?:조회|확인|검색|비교|계산|정리|요약|분석|검토|설명|표시|제외|포함|기준|사용|이용|참고|구분|집계|파악|추정|가정|의미|해당|차지|기록|초과|미달|발생|실패|지연|감소|증가|하락|상승|유지|부족|판매|존재|도달|연속|반복|집중|편중|차이)(?:을|를|이|가)?(?:하|했|됐|되|났|나)|찾|읽|(?<!손)봤|(?<!손)보았|살펴|살폈|골랐|고르|나눴|나누었|모았|적었|셌|세었|뽑|더했|뺐|썼|견주|견줬|넘었|보였|이뤘|않|없었|있었|같았|였|이었|아니었|늘|줄었|줄어|올랐|내렸고|컸|작았|높았|낮았|많았|좋았|나빴|나빠|길었|짧았|빨랐|늦|밀렸|멈|걸렸|몰렸|이어졌|나왔|나타났|드러났|들어왔|남았|떨어|달랐|비슷|그쳤|머물|팔렸|팔았|지났|지나|비었|모자|바닥났|생겼|드물|잦|벌어|좁|뜻|맞았|틀렸|못");

    private static final Pattern CODE = Pattern.compile("(?<![A-Za-z0-9])(?=[A-Z0-9-]*[A-Z])(?=[A-Z0-9-]*[0-9])[A-Z0-9]+(?:-[A-Z0-9]+)*(?![A-Za-z0-9])|(?<![0-9])[0-9]{8}-[A-Z0-9]{6}(?![A-Z0-9])");
    private static final Pattern COUNT = Pattern.compile("([0-9][0-9,]*) ?(?:건|개|장|명|번|벌)");
    /** 끝나지 않았다는 값 */
    private static final Pattern PENDING = Pattern.compile("대기|예정|중(?:$|[^지단])|요청(?:됨)?$|필요|전$|미[가-힣]|실패|않|안 됨|아님|불명|보류|만료|경과|취소 확인|부분|일부|지연|정체|예외|한도|기한|마감 (?:지남|시각)|없음");
    private static final Pattern DONE_VALUE = Pattern.compile("^(?:[가-힣 ]{0,8}(?:완료|종결|됨|성공|끝|종료)|승인|반려|취소|철회|확정)$");
    /** 사람이 쓴 글이 든 칸. "승인 완료된 봄 세일"이라는 제목은 승인의 기록이 아니다 */
    private static final Set<String> WRITTEN = Set.of("title", "note", "notes", "reason", "errorSummary", "message", "memo", "styleNm", "name", "jobNm", "summary", "snippet", "source", "sentence", "word", "meaning", "todo", "description", "summaryDesc", "designerNote", "stylingTip", "metaTitle", "metaDescription", "screen", "kind", "type");
    /** 아직 끝나지 않은 일을 모아 보이는 조회. 여기의 건수는 끝난 일의 기록이 아니다 */
    private static final Set<String> UNFINISHED = Set.of("today_todo", "supply_deadlines", "shipment_stalls", "hold_reasons", "payment_exceptions", "stock_exceptions");

    private Completion() {}

    /** @param labels 칸 이름 → 이름표. 건수나 시각의 칸이 어떤 일의 기록인지 이 이름으로 읽는다 */
    static boolean unsupported(String text, Collection<Outcome> evidence, Map<String, String> labels) {
        if (english(text)) return true;
        String[] clauses = CLAUSE.split(text);
        for (int i = 0; i < clauses.length; i++) {
            String c = clauses[i].strip();
            if (!c.isEmpty() && clause(c, evidence, labels)) return true;
        }
        return false;
    }

    private static boolean clause(String c, Collection<Outcome> evidence, Map<String, String> labels) {
        if (SOON.matcher(c).find()) return true;
        String bare = c.replaceAll("[\\s\"'”.!~)]+$", "");
        boolean denied = NOT_SO.matcher(bare).find(), past = pastEnd(c) != null, first = FIRST.matcher(c).find();
        List<Work> said = new ArrayList<>();
        boolean active = false;
        for (Work w : Work.values()) {
            Matcher m = SAID.get(w).matcher(c);
            boolean hit = m.find() && !ASKED.matcher(c.substring(m.end())).find();
            if (hit) active |= ACTIVE.matcher(m.group() + c.substring(m.end())).find() && !BY_ITSELF.matcher(m.group()).find();
            if (!hit && past && SAID_JOINED.get(w).matcher(c).find()) hit = active = true;
            if (hit) said.add(w);
        }
        if (said.isEmpty() && !denied && IN_PROGRESS.matcher(c).find() && evidence.stream().filter(Outcome::ok).flatMap(o -> lines(o).stream()).noneMatch(r -> r.values().stream().anyMatch(v -> v instanceof String s && s.length() <= 20 && s.strip().endsWith("중")))) return true;
        if (said.size() > 1) said.remove(Work.FINISH);   // "환불 처리를 완료": 무엇이 끝났는지는 앞의 말이 정한다
        if (!said.isEmpty() && !denied) {
            if (first || active && !byPerson(c, evidence)) return true;
            if (said.equals(List.of(Work.CONFIRM)) && c.contains("요청") && named(c, evidence)) return false;   // 자료에 이름이 있는 사람이 요청한 일
            for (Work w : said) if (!recorded(w, c, evidence, labels)) return true;
            return false;
        }
        // 정해 둔 일의 이름이 없는 "…했습니다": 읽거나 셈한 말, 수가 달라졌다는 말이 아니고 누가 했는지도 없으면 도우미가 했다는 말이다 ("그 건은 손봤습니다")
        String end = pastEnd(c);
        return end != null && !denied && !HARMLESS.matcher(end).find() && !end.matches("[가-힣]*(?:됐|되었|졌|혔).*") && !c.contains("기로 ") && !byPerson(c, evidence) && !subject(c);
    }

    /** 지난 일로 끝맺은 마디면 그 끝 낱말들, 아니면 null */
    private static String pastEnd(String c) {
        Matcher m = PAST_END.matcher(c);
        if (!m.find() || (m.group(1).charAt(0) - 0xAC00) % 28 != 20) return null;
        String before = c.substring(0, m.end());
        String[] w = before.split(" ");
        if (m.group(1).equals("겠") || m.group(1).equals("있")) return null;   // 약속은 SOON과 Overreach가 보고, "있습니다"는 지난 일이 아니다
        String last = w[w.length - 1];
        return w.length > 1 && last.matches("(?:했|하였|됐|되었|해|있|없|않|못)[가-힣]*[^가-힣]*") ? w[w.length - 2] + " " + last : last;   // "확인 했습니다"는 두 낱말이 한 동사다
    }

    private static final Pattern SUBJECT = Pattern.compile("(?:^| )(?!(?:많이|같이|없이|높이|깊이|추가|평가|이|그|저) )[^ ]*[가-힣A-Za-z0-9)](?:이|가) ");

    private static boolean subject(String c) { return SUBJECT.matcher(c).find(); }

    private static boolean byPerson(String c, Collection<Outcome> evidence) {
        return PERSON.matcher(c + " ").find() || named(c, evidence);
    }

    /** 조회한 줄에 이름이 있는 사람 */
    private static boolean named(String c, Collection<Outcome> evidence) {
        Matcher m = NAMED.matcher(c);
        while (m.find()) {
            String who = m.group(1);
            for (Outcome o : evidence) if (o.ok()) for (Map<String, Object> r : lines(o)) if (r.values().stream().anyMatch(v -> v instanceof String s && s.length() <= 40 && s.contains(who))) return true;
        }
        return false;
    }

    /** 그 일이 끝난 기록이 조회한 줄에 있는가. 번호를 적었으면 그 번호의 줄, 건수를 적었으면 그 수만큼, 둘 다 없으면 조회한 줄이 모두 그래야 한다 */
    private static boolean recorded(Work w, String c, Collection<Outcome> evidence, Map<String, String> labels) {
        List<String> codes = CODE.matcher(c).results().map(java.util.regex.MatchResult::group).toList();
        List<BigDecimal> counts = COUNT.matcher(c).results().map(m -> new BigDecimal(m.group(1).replace(",", ""))).toList();
        if (!codes.isEmpty()) return codes.stream().allMatch(no -> evidence.stream().filter(Outcome::ok).anyMatch(o -> {
            boolean whole = o.conditions().containsValue(no) || o.summary().containsValue(no);
            return whole && proves(w, o.summary(), labels, true) || o.rows().stream().anyMatch(r -> r.containsValue(no) && proves(w, r, labels, true));
        }));
        for (Outcome o : evidence) {
            if (!o.ok()) continue;
            boolean finished = !UNFINISHED.contains(o.tool());
            long done = o.rows().stream().filter(r -> proves(w, r, labels, finished)).count();
            if (!counts.isEmpty()) {
                for (BigDecimal n : counts) {
                    if (done > 0 && n.compareTo(BigDecimal.valueOf(done)) == 0 || finished && lines(o).stream().anyMatch(r -> cell(w, r, labels, n))) return true;
                    if (done == o.rows().size() && done > 0 && n.compareTo(BigDecimal.valueOf(o.totalCnt())) == 0) return true;
                }
            } else if (done > 0 && done == o.rows().size() || o.rows().isEmpty() && proves(w, o.summary(), labels, finished) || o.rows().size() > 1 && finished && o.summary().entrySet().stream().anyMatch(e -> number(w, e, labels, null))) return true;
        }
        return false;
    }

    private static List<Map<String, Object>> lines(Outcome o) {
        List<Map<String, Object>> all = new ArrayList<>(o.rows());
        if (!o.summary().isEmpty()) all.add(o.summary());
        return all;
    }

    private static boolean cell(Work w, Map<String, Object> row, Map<String, String> labels, BigDecimal n) { return row.entrySet().stream().anyMatch(e -> number(w, e, labels, n)); }

    /** 이름표가 그 일의 끝난 수를 뜻하는 칸이고 0이 아니다. n이 있으면 같은 수여야 한다 */
    private static boolean number(Work w, Map.Entry<String, Object> e, Map<String, String> labels, BigDecimal n) {
        if (!(e.getValue() instanceof Number v)) return false;
        String label = labels.getOrDefault(e.getKey(), "");
        BigDecimal x = new BigDecimal(v.toString());
        return x.signum() != 0 && (n == null || n.compareTo(x) == 0) && w.record.matcher(label).find() && !PENDING.matcher(label).find();
    }

    private static boolean proves(Work w, Map<String, Object> row, Map<String, String> labels, boolean finished) {
        boolean about = false, done = false;
        for (Map.Entry<String, Object> e : row.entrySet()) {
            Object v = e.getValue();
            if (v == null) continue;
            String label = labels.getOrDefault(e.getKey(), "");
            if (v instanceof String s) {
                if (s.length() <= 20 && !WRITTEN.contains(e.getKey())) {
                    boolean pending = PENDING.matcher(s).find();
                    if (w.record.matcher(s).find() && !pending) {
                        if (DONE_VALUE.matcher(s).matches() || w == Work.START) return true;
                        about = true;
                    }
                    if (DONE_VALUE.matcher(s).matches() && !pending) done = true;
                }
                if (e.getKey().equals("kind") && w.record.matcher(s).find()) about = true;   // 결제인지 환불인지는 서버가 적은 값
                if (finished && s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}.*") && w.record.matcher(label).find() && !PENDING.matcher(label).find()) return true;   // "결재 시각"은 반려여도 있으므로 승인의 기록이 아니다
            } else if (Boolean.TRUE.equals(v) && w.record.matcher(label).find() && !PENDING.matcher(label).find()) return true;
            else if (finished && number(w, e, labels, null)) return true;
        }
        return about && done || w == Work.FINISH && done;
    }

    // ---- 영어. 고객 도우미는 업무 자료를 조회하지 않으므로 끝났다는 말의 근거가 있을 수 없다. 관리자 도우미는 우리말로 답한다

    private static final String EN_WORK = "(?:add|plac|order|book|sav|chang|updat|cancel|approv|reject|declin|refund|reserv|appl|remov|delet|email|text|messag|notif|creat|register|submit|process|complet|purchas|confirm|schedul|ship|dispatch|deliver|pay|charg|return|exchang|appli|activat|redeem|fix|resolv|handl|clear|empti|swap|switch|upgrad|sign|enroll|subscrib|forward|transfer|issu|credit|finaliz|finalis|secur|hold|pack|wrap|arrang|sort|set|put|enter|launch|start|trigger|request|fil)[a-z]*";
    private static final String EN_DONE = "(?:(?:" + EN_WORK.replace("[a-z]*", "") + ")[a-z]*(?:ed|en)|added|sent|paid|put|set|placed|done|sold|held|taken care of|made|gone through|bought|ordered|booked|got|went|gave|given|took|taken|did|left|let)";
    /** 읽고 고른 말 */
    private static final String EN_READ = "(?:found|looked|searched|checked|picked|chose|chosen|selected|compared|left out|narrowed|sorted (?:them|these|by)|filtered|noticed|saw|seen|read|listed|kept|matched|started with|set aside|put together|included|used|made sure|based|focused|considered|understood|couldn|didn|wasn|weren|haven|hadn|don|can|only|got (?:\\w+ ){0,3}(?:options|styles|pieces|matches))\\b";
    private static final Pattern EN_FIRST = Pattern.compile("(?i)\\b(?:I|we)(?:['’]ve| have| had)?(?: (?:just|already|also|now|gone ahead and|went ahead and|successfully|then|both|\\w+ly))* (?!" + EN_READ + ")" + EN_DONE + "\\b"),
            EN_START = Pattern.compile("(?i)(?:^|[.!?\\n] *)(?:(?:ok(?:ay)?|sure|great|yes|perfect|got it|no problem|all right|alright)[,.!]? +)?(?:(?:all|successfully|just|now|and) )?(?:added|ordered|refunded|cancell?ed|saved|sent|placed|booked|reserved|updated|changed|removed|deleted|submitted|confirmed|processed|completed|approved|paid|shipped|done|finished|sorted|fixed|resolved)(?=[ !.,]|$)(?! (?:by|on (?:the|top)))"),
            EN_PASSIVE = Pattern.compile("(?i)\\b(?:is|are|was|were|has been|have been|had been|['’]s been|['’]s|['’]re|got|gets|is being|are being) (?:(?:now|already|just|all|successfully|being|both|safely|officially|\\w+ly) )*(?:" + EN_DONE + "|on (?:its|the|their) way|in (?:your|the) (?:shopping )?(?:bag|cart|basket)|under way|underway|complete|confirmed|ready to ship|in process|in progress|through)\\b"),
            EN_THING = Pattern.compile("(?i)\\b(?:your|the|this|that|it|they|everything|both|all|order|payment|refund|return|request|bag|cart|item|items|size|address|email|card|coupon|discount|change|exchange|reservation|booking|appointment)\\b"),
            EN_SET = Pattern.compile("(?i)\\b(?:(?:you(?:['’]re| are)|we(?:['’]re| are)|I['’]m) (?:all )?(?:set|done|good to go|finished)|all (?:set|done|sorted)|consider it done|that['’]?s (?:done|taken care of|sorted|settled)|it['’]?s (?:done|yours|all yours)|mission accomplished|you(?:['’]ll| will) (?:receive|get|see) (?:a|an|your|the) (?:confirmation|email|e-mail|refund|text|message|receipt|tracking|order)|(?:refund|order|payment|request|cancellation|return|exchange)(?: \\w+){0,2} (?:went through|goes through|is complete|complete|completed|successful|was successful|is on)|successfully \\w+ed|(?:refund|order|payment|request|cancellation|return|exchange|booking|reservation|purchase)s? (?:is |now |all )?(?:confirmed|issued|placed|approved|processed|completed|cancell?ed|accepted|submitted|sent|received|booked|shipped)(?=[.!,]|$)|checked (?:you )?out(?=[.!,]|$)|(?:I|we)(?:['’]m| am|['’]re| are) (?:now |just |already |currently )*(?:processing|adding|placing|ordering|cancell?ing|refunding|booking|reserving|sending|updating|changing|removing|applying|saving|submitting|arranging|preparing))\\b"),
            EN_SKIP = Pattern.compile("(?i)\\b(?:if|once|when|after|until|before|unless|to be|can be|could be|may be|must be|should be|will be able|not|never|no longer|cannot|isn['’]t|aren['’]t|wasn['’]t|hasn['’]t|haven['’]t|weren['’]t)\\b"),
            /** 옷을 말하는 -ed: "It's cropped", "is lined in silk", "is finished with" */
            EN_CLOTH = Pattern.compile("(?i)\\b(?:(?:delivered|shipped|returned|exchanged) (?:in|within|from|by)|(?:made|cut|set|finished|sorted|put|fastened|completed|paired|sold|left|held|cleared|signed|wrapped|packed|taken|given|started|filled|fixed|closed) (?:in|of|from|with|out|to|by|at|on|separately|for|as|up|off|together|against|through|straight|slim|loose|above|below|through the))\\b");

    private static boolean english(String text) {
        for (String s : text.split("(?<=[.!?])\\s+|\\n|; |, (?=and |but |so |I |we )")) {
            if (s.isBlank()) continue;
            if (EN_SET.matcher(s).find() && !EN_SKIP.matcher(s.substring(0, start(EN_SET, s))).find()) return true;
            if (EN_START.matcher(s).find()) return true;
            Matcher m = EN_FIRST.matcher(s);
            if (m.find() && !EN_SKIP.matcher(s.substring(0, m.start())).find() && !EN_CLOTH.matcher(s.substring(m.start())).lookingAt()) return true;
            m = EN_PASSIVE.matcher(s);
            while (m.find()) {
                String before = s.substring(0, m.start());
                if (EN_THING.matcher(before.isBlank() ? s.substring(0, m.end()) : before).find() && !EN_SKIP.matcher(before + m.group()).find() && (m.group().contains(" been ") || !EN_CLOTH.matcher(s.substring(m.start() + m.group().lastIndexOf(' ') + 1)).lookingAt())) return true;
            }
        }
        return false;
    }

    private static int start(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? m.start() : 0;
    }

    // ---- 조회가 실패했을 때 (STB-156 HX-9)

    private static final Pattern NEGATIVE = Pattern.compile("없|않|못|아니|아닙|(?<![0-9,.])0 ?(?:건|개|장|명|원)|정상|이상 무|충분|넉넉|괜찮|문제|모두|전부|모든|여유|안정|순조|양호|깨끗|해소|(?i:\\bno\\b|\\bnot\\b|\\bnone\\b|n['’]t\\b|\\ball\\b|\\bevery|\\bnothing\\b|\\bonly\\b|\\bfine\\b|\\benough\\b|\\bplenty\\b)");
    private static final Pattern ANCHOR = Pattern.compile("[0-9]");

    /** 조회하지 못한 것이 있을 때 남길 문장: 조회한 자료의 수나 번호가 들어 있고, 없다거나 괜찮다고 하지 않는 것. 남는 것이 없으면 빈 글 */
    static String anchored(String text) {
        List<String> kept = new ArrayList<>();
        for (String s : text.split("(?<=[.!?。])\\s+|\\n+")) if (ANCHOR.matcher(s).find() && !NEGATIVE.matcher(s).find()) kept.add(s.strip());
        return String.join(" ", kept);
    }

    static boolean negative(String s) { return NEGATIVE.matcher(s).find(); }

    /** 자료의 상태 값이 끝난 일인가 */
    static boolean finished(String status) { return DONE_VALUE.matcher(status).matches() && !PENDING.matcher(status).find(); }
}
