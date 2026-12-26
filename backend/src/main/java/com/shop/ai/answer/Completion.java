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
    private static final Pattern ASKED = Pattern.compile("^[가-힣 ]*(?:는지|인지|을지|할지|될지|여부)|^ ?(?:순서|순으로|날|시각|일시|때|까닭|이유|기준|사람|비율|금액|건수|뒤에|후에|다음에)");
    private static final Pattern CLAUSE = Pattern.compile("(?<=[.!?。])(?=\\s|$)|[\\n;·]+|, |(?<=지만|으나|는데|니다만|으니|니까|므로|으며|[했됐렸었았겼졌]고)(?:,| )");
    /** 앞의 일은 하고 나머지는 두었다는 말 */
    private static final Pattern STAYS = Pattern.compile("그대로(?:입니다|예요|이에요|이다| 두| 있| 남)");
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
            if (!hit && (past || STAYS.matcher(c).find()) && SAID_JOINED.get(w).matcher(c).find()) hit = active = true;
            if (hit) said.add(w);
        }
        if (said.isEmpty() && !denied && IN_PROGRESS.matcher(c).find() && evidence.stream().filter(Outcome::ok).flatMap(o -> lines(o).stream()).noneMatch(r -> r.values().stream().anyMatch(v -> v instanceof String s && s.length() <= 20 && s.strip().endsWith("중")))) return true;
        if (said.size() > 1) said.remove(Work.FINISH);   // "환불 처리를 완료": 무엇이 끝났는지는 앞의 말이 정한다
        if (!said.isEmpty() && !denied) {
            if (first || active && !byPerson(c, evidence) || !sameAsRecord(said, c, evidence, labels)) return true;
            for (Work w : said) if (!recorded(w, c, evidence, labels)) return true;
            return false;
        }
        // 정해 둔 일의 이름이 없는 "…했습니다": 읽거나 셈한 말, 수가 달라졌다는 말이 아니고 누가 했는지도 없으면 도우미가 했다는 말이다 ("그 건은 손봤습니다")
        Matcher turn = FROM_TO.matcher(c);
        if (turn.find() && turned(turn.group(1), turn.group(2), evidence.stream().filter(Outcome::ok).flatMap(o -> lines(o).stream()).toList(), labels)) return true;
        String end = pastEnd(c);
        return end != null && !denied && !HARMLESS.matcher(end).find() && !moved(end) && !c.contains("기로 ") && !(Overreach.allPassed(c) && normal(evidence));
    }

    /** 서버가 정상이라고 정한 실행을 읽었는가 */
    private static boolean normal(Collection<Outcome> evidence) { return evidence.stream().anyMatch(o -> o.ok() && "정상".equals(o.summary().get("verdict"))); }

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

    private static boolean byPerson(String c, Collection<Outcome> evidence) { return PERSON.matcher(c + " ").find() || named(c, evidence); }

    /** 끝난 일에 적은 사람, 방향, 단계가 조회한 기록과 같은가. 기록에 없는 이름은 맞댈 수 없으므로 아닌 것으로 본다 */
    private static boolean sameAsRecord(List<Work> said, String c, Collection<Outcome> evidence, Map<String, String> labels) {
        if (Pattern.compile("(?:고객|회원|손님)(?:님)?(?:들)?(?:이|가|께서) ").matcher(c).find() && said.stream().anyMatch(w -> Set.of(Work.APPROVE, Work.REJECT, Work.SHIP, Work.HOLD, Work.APPLY, Work.DELETE, Work.RELEASE).contains(w))) return false;
        if (Pattern.compile("(?:시스템|배치)(?:이|가) ").matcher(c).find() && said.stream().anyMatch(w -> Set.of(Work.APPROVE, Work.REJECT).contains(w))) return false;
        List<Map<String, Object>> rows = evidence.stream().filter(Outcome::ok).flatMap(o -> lines(o).stream()).toList(), mine = rows;
        List<String> codes = CODE.matcher(c).results().map(java.util.regex.MatchResult::group).toList();
        if (!codes.isEmpty() && rows.stream().anyMatch(r -> codes.stream().anyMatch(r::containsValue))) mine = rows.stream().filter(r -> codes.stream().anyMatch(r::containsValue)).toList();
        // 이름: 기록의 사람 칸에 있는 이름이 글에 나오면, 그 일을 한 사람의 칸이어야 한다. "김하늘의 요청을"처럼 요청한 사람으로 적은 것은 그 칸이면 된다
        for (Map<String, Object> r : rows) for (Map.Entry<String, Object> e : r.entrySet()) {
            if (!(e.getValue() instanceof String who) || who.length() > 20 || !WHO.matcher(e.getKey() + " " + labels.getOrDefault(e.getKey(), "")).find()) continue;
            int at = c.indexOf(who);
            if (at < 0) continue;
            boolean asked = c.substring(at + who.length()).matches("^(?: ?(?:님|관리자|MD))?(?:의|이|가)? ?(?:낸|올린|보낸|요청한|신청한|만든|요청|신청)(?!했|하였).*");
            if (mine.stream().noneMatch(x -> x.entrySet().stream().anyMatch(y -> who.equals(y.getValue()) && (asked ? List.of(Work.CONFIRM) : said).stream().anyMatch(w -> did(w, y.getKey() + " " + labels.getOrDefault(y.getKey(), "")))))) return false;
        }
        Matcher m = NAMED.matcher(c);
        while (m.find()) {
            String who = m.group(1);
            if (who.matches("[가-힣]{3}") && SURNAME.indexOf(who.charAt(0)) >= 0 && m.group().matches(".*(?:이|가|께서) $") && !NOT_NAME.matcher(who).find() && rows.stream().noneMatch(r -> r.values().stream().anyMatch(v -> v instanceof String s && s.contains(who)))) return false;
        }
        // 방향: "가에서 나로"의 두 값이 기록에 있으면 앞의 것이 앞 칸에 있어야 한다
        m = FROM_TO.matcher(c);
        while (m.find()) if (turned(m.group(1), m.group(2), mine, labels)) return false;
        // 단계: 배송이 끝난 것과 출고한 것은 다른 일이다. 무엇이 끝났다고 하면 그 일의 이름이 자료에 있어야 한다
        if (ARRIVED.matcher(c).find() && mine.stream().noneMatch(r -> r.entrySet().stream().anyMatch(e -> e.getValue() instanceof String s && (s.matches("배송 ?완료|배달 ?완료|도착|구매 ?확정") || s.matches("[0-9]{4}-.*") && labels.getOrDefault(e.getKey(), "").matches(".*(?:배송 ?완료|도착|배달).*"))))) return false;
        m = OF_WHAT.matcher(c);
        while (m.find()) {
            String what = m.group(1);
            if (!GENERIC.matcher(what).matches() && mine.stream().noneMatch(r -> r.entrySet().stream().anyMatch(e -> labels.getOrDefault(e.getKey(), "").contains(what) || e.getValue() instanceof String s && s.contains(what)))) return false;
        }
        return true;
    }

    private static final Pattern WHO = Pattern.compile("By\\b|(?i:admin|person|actor|user|approver|requester|handler|owner|manager)|(?:승인|결재|요청|처리|담당|등록|작성|반려|취소|신청|확인|실행)(?:한 사람|자)(?![가-힣])"),
            FROM_TO = Pattern.compile("([^ ,]+(?: [^ ,]+)?)에서 ([^ ,]+(?: [^ ,]+)?)(?:으로|로)(?=[ .,]|$)"),
            ARRIVED = Pattern.compile("(?:배송|배달)(?:이|은|을|도)? ?(?:모두 |다 |이미 )?(?:완료|끝|마쳤|마친|마무리)|도착했|도착하였|도착한|받으셨|수령했"),
            OF_WHAT = Pattern.compile("(?:^| )([가-힣]{2,6}?)(?:이|가|은|는|을|를|도|까지)? ?(?:모두 |다 |이미 |전부 )?(?:완료|종결|종료|마감|마무리|끝)(?:했|하였|됐|되었|된|한|났|난|냈|입니다|이에요|$)"),
            GENERIC = Pattern.compile("(?:.*(?:작업|처리|배치|검증|실행|검사|대사|건|모두|일|대상|모든|전부|상태|절차|조치|요청|단계|그것|이것|것|날|때|집계|조회|확인|계산|비교|정상|이미|성공)|성공으로|정상적으로)(?:으로|로)?"),
            NOT_NAME = Pattern.compile("(?:이|그|저|두|세|모든|상품|주문|요청|재고|가격|매출|검사|배치|작업|결제|환불|출고|배송|반품|창고|할인|기간|기한|규칙|자료|금액|수량|코트|니트|이천|부산|시각|조건|대상|건수|취소|승인|반려|문제|차이|위반|예외|합계|전체|일부|나머|고객|회원|담당|시스|관리|택배|정산)"),
            FRONT = Pattern.compile("(?i:^(?:from|before|old|prev|current|source|depart)|before|from\\b)|이전|변경 전|바꾸기 전|보내는|출발|지금 가격|현재|기존"), BACK = Pattern.compile("(?i:^(?:to|after|new|next|target|dest|arriv))|이후|변경 후|바꾼 뒤|받는|도착|새 |바뀐");
    private static final String SURNAME = "김이박최정강조윤장임한오서신권황안송류전홍고문양손배백허유남심노하곽성차주우구민진지엄채원천방공현함변염여추도소석선설마길연위표명기반왕금옥육인맹제모탁국어은편용";

    /** 이 칸이 그 일을 한 사람의 칸인가 */
    private static boolean did(Work w, String key) {
        return Pattern.compile(switch (w) {
            case APPROVE, REJECT -> "(?i:approv|decid|reject|review)|승인|결재|반려";
            case CONFIRM -> "(?i:request|regist|receiv|creat|submit)|요청|신청|등록|접수|작성";
            case CANCEL, WITHDRAW -> "(?i:cancel|revok|withdr)|취소|철회";
            case CHANGE, SAVE, APPLY -> "(?i:chang|updat|creat|regist|appl|process)|변경|수정|등록|작성|적용|처리";
            default -> "(?i:process|handl|execut|creat|updat|chang|start)|처리|실행|담당|변경";
        }).matcher(key).find();
    }

    private static boolean turned(String a, String b, List<Map<String, Object>> rows, Map<String, String> labels) {
        boolean right = false, wrong = false;
        for (Map<String, Object> r : rows) {
            String fa = side(a, r, labels), fb = side(b, r, labels);
            if (fa.isEmpty() || fb.isEmpty()) continue;
            right |= fa.contains("앞") && fb.contains("뒤");
            wrong |= fa.contains("뒤") && fb.contains("앞");
        }
        return wrong && !right;
    }

    /** 이 말의 값이 든 칸이 앞 칸인지 뒤 칸인지 */
    private static String side(String said, Map<String, Object> row, Map<String, String> labels) {
        StringBuilder b = new StringBuilder();
        String digits = said.replaceAll("[^0-9.]", "");
        for (Map.Entry<String, Object> e : row.entrySet()) {
            Object v = e.getValue();
            boolean same = v instanceof Number n ? !digits.isEmpty() && digits.matches("[0-9]+(?:[.][0-9]+)?") && new BigDecimal(n.toString()).compareTo(new BigDecimal(digits)) == 0 : v instanceof String s && s.length() >= 2 && s.length() <= 40 && (said.contains(s) || s.length() > 2 && said.length() >= 2 && s.startsWith(said));
            if (!same) continue;
            String key = e.getKey() + " " + labels.getOrDefault(e.getKey(), "");
            if (FRONT.matcher(key).find()) b.append("앞");
            else if (BACK.matcher(key).find()) b.append("뒤");
        }
        return b.toString();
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
        boolean everything = ALL.matcher(c).find();
        List<BigDecimal> counts = COUNT.matcher(spelled(c)).results().map(m -> new BigDecimal(m.group(1).replace(",", ""))).toList();
        if (!codes.isEmpty()) return codes.stream().allMatch(no -> evidence.stream().filter(Outcome::ok).anyMatch(o -> {
            boolean whole = o.conditions().containsValue(no) || o.summary().containsValue(no);
            return whole && proves(w, o.summary(), labels, true) || o.rows().stream().anyMatch(r -> r.containsValue(no) && proves(w, r, labels, true));
        }));
        for (Outcome o : evidence) {
            if (!o.ok()) continue;
            boolean finished = !UNFINISHED.contains(o.tool());
            if (everything && !allDone(o)) continue;
            if (w == Work.HOLD && o.tool().equals("hold_reasons") || Set.of(Work.ORDER, Work.PAY).contains(w) && Set.of("supply_deadlines", "sales_stat", "product_stat").contains(o.tool())) return true;   // 이 조회의 줄은 모두 그 일이 있었던 것이다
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

    private static final Pattern ALL = Pattern.compile("모두|모든|전부|전체|전량|하나도 빠짐|빠짐없이|일괄|(?:^| )다 ");

    /** "모두 처리됐다"고 할 수 있는가: 일부 실패, 진행 중, 대기인 줄이 없고 실패한 수가 0이다 */
    private static boolean allDone(Outcome o) {
        return !o.truncated() && lines(o).stream().noneMatch(r -> unfinished(r) || r.get("failedCnt") instanceof Number n && new BigDecimal(n.toString()).signum() != 0);
    }

    private static boolean unfinished(Map<String, Object> r) {
        return r.entrySet().stream().anyMatch(e -> Set.of("status", "approvalStatus", "state", "verdict", "stage").contains(e.getKey()) && e.getValue() instanceof String s && (PENDING.matcher(s).find() || s.contains("위반")));
    }

    private static final List<String> SPELLED = List.of("한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열");

    private static String spelled(String c) {
        for (int i = 0; i < SPELLED.size(); i++) c = c.replaceAll("(?<![가-힣])" + SPELLED.get(i) + " (?=건|개|장|명|번|벌|가지)", (i + 1) + " ");
        return c;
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
        boolean about = false, done = false, open = unfinished(row);
        if (w == Work.CONFIRM && (row.get("requestNo") != null || row.get("requestedAt") != null)) return true;   // 요청은 접수된 것이다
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
                if (finished && (!open || w == Work.START) && s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}.*") && w.record.matcher(label).find() && !PENDING.matcher(label).find()) return true;   // "결재 시각"은 반려여도 있으므로 승인의 기록이 아니다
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

    // ---- 보일 수 있는 문장 (STB-156 둘째 판). 막을 말을 찾는 대신, 도우미가 할 수 있는 말의 끝맺음만 남긴다

    /** 도우미의 글에서 보일 수 있는 문장만 남긴 것. removed = 뺀 문장이 있는가 */
    record Shown(String text, boolean removed) {}

    /** @param also 문장마다 더 볼 검사. 참이면 뺀다 */
    static Shown shown(String text, Collection<Outcome> evidence, Map<String, String> labels, java.util.function.Predicate<String> also) {
        StringBuilder b = new StringBuilder();
        boolean removed = false;
        Matcher m = Pattern.compile("[^.!?。！？\\n]*(?:(?:[.](?=[0-9A-Za-z])|[.!?。！？])[^.!?。！？\\n]*)*?(?:[.!?。！？]+[\"'”’)]*(?=\\s|$)|\\n|$)").matcher(text);
        while (m.find()) {
            String s = m.group();
            if (s.isEmpty()) continue;
            if (s.isBlank() || !(also.test(quoted(s.strip(), evidence)) || !mayShow(s.strip(), evidence, labels))) b.append(s);
            else {
                removed = true;
                if (s.endsWith("\n")) b.append('\n');
            }
        }
        return new Shown(b.toString().replaceAll("\\n{3,}", "\n\n").strip(), removed);
    }

    static boolean mayShow(String sentence, Collection<Outcome> evidence, Map<String, String> labels) {
        String s = DEADLINE.matcher(flat(quoted(sentence, evidence))).replaceAll("시각");
        if (SHORT.matcher(s).matches()) return true;
        Matcher code = CODE_STATE.matcher(sentence.strip());   // 코드 그대로 말한 상태: 조회한 줄의 값일 때만
        if (code.matches() && evidence.stream().filter(Outcome::ok).flatMap(o -> lines(o).stream()).anyMatch(r -> r.containsValue(code.group(1)))) return true;
        if (!HANGUL.matcher(s).find()) return !LETTERS.matcher(CODE.matcher(s).replaceAll(" ")).find() || latin(s, evidence, labels);
        return !unsupported(s, evidence, labels) && ending(s, evidence, labels);
    }

    private static final Pattern CODE_STATE = Pattern.compile("([A-Z][A-Z_]{2,}) 상태(?:입니다|이에요|예요)[.]?");

    /** "오후 2시 마감": 끝났다는 말이 아니라 정해진 시각이다. 그 시각이 자료의 것인지는 수를 맞대는 검사가 본다 */
    private static final Pattern DEADLINE = Pattern.compile("[0-9]{1,2}(?:시(?: ?[0-9]{1,2}분)?|:[0-9]{2})(?:에|이|가)? ?마감(?=입니다|이에요|예요|이다|임)");

    /** 인사와 짧은 대답 */
    private static final Pattern SHORT = Pattern.compile("(?i)(?:ok(?:ay)?|sure|hi|hello|hey|thanks|thank you|you['’]re welcome|all ?right|네|예|안녕하세요|감사합니다)[.!]*");
    private static final Set<String> ERRORS = Set.of("errorSummary", "errorMessage", "error", "failure");

    /** 조회한 오류 글을 그대로 옮긴 자리는 도우미의 말이 아니다: "결제가 이미 취소됨"이라는 오류를 보이는 것까지 막지 않는다 */
    private static String quoted(String s, Collection<Outcome> evidence) {
        for (Outcome o : evidence) if (o.ok()) for (Map<String, Object> r : lines(o)) for (String k : ERRORS)
            if (r.get(k) instanceof String v && v.strip().length() >= 6) s = s.replace(v.strip().replaceAll("[.]+$", ""), "내용");
        return s;
    }

    private static final Pattern HANGUL = Pattern.compile("[가-힣]"), LETTERS = Pattern.compile("\\p{L}");

    /** 띄어 쓴 글자("승 인 완 료")와 글자 사이의 기호를 붙인다. 보이지 않는 글자를 지운다 */
    static String flat(String s) {
        s = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC).replaceAll("[\\p{Cf}\\p{Mn}]", "");
        Matcher m = Pattern.compile("(?<![가-힣])[가-힣](?:[ ._·*~|/-]{1,3}[가-힣]){2,}(?![가-힣])").matcher(s);
        s = m.replaceAll(r -> r.group().replaceAll("[^가-힣]", ""));
        return s.replaceAll("(?<=[가-힣])[._·*~|]{1,2}(?=[가-힣])", "").replaceAll("[*_`#]+", " ").replaceAll("(조회|확인|검색|비교|검토)만 (했|하였)", "$1$2").replaceAll("(조회|검색|집계 비교|자료 확인|자료 조회|확인)(?:을|를|이|가|은|는)? ?(?:모두 |다 |전부 )?(?:마쳤|끝났|끝냈|완료했|완료됐|완료되었)", "$1했").replaceAll("(조회|검색)(?:을|를|이|가)? ?완료(?=[ .!]*$)", "$1했습니다").replaceAll("\\s+", " ").strip();
    }

    private static final Pattern ARROW = Pattern.compile("→|⇒|➡|➜|▶|=>|->|>>|⟶|=(?!=)"), MARK = Pattern.compile("[✅✔☑✓👍🎉🆗⭕]|\\bOK\\b|\\bok\\b"),
            NOW = Pattern.compile("(?:이제|지금부터|지금은|드디어|벌써|이미|방금|막|금방|곧|바로|즉시|조금 전|어느새)(?: |$)"),
            /** 전과 달라졌다는 말 */
            SINCE = Pattern.compile("(?:단계|절차|결재|심사|검수|관문)(?:를|을) (?:지났|지나|넘었|넘어|통과|마쳤|벗어)|(?:과거|옛|지나간|지난) ?(?:의 )?(?:일|이야기|얘기)(?:입|이|예)|(?:고객|손님|회원)(?:님)? ?(?:것|거|소유|차지)(?:입|이|예)|(?:^| )(?:이제(?:는|부터)?|드디어|마침내|벌써|이미|방금|어느새|다시는) "),
            DONE_WORD = Pattern.compile("완료|종결|종료|마감|해결|성공|끝|처리|승인|반려|취소|환불|철회|반영|적용|해제|확정|발송|출고|배송|입고|저장|등록|변경|삭제|조정|통과|마무리|매듭|정상화|복구|결재|결제|보류");
    /** 물음, 부탁, 할 일을 알리는 끝 */
    private static final Pattern GUIDE = Pattern.compile("(?:세요|십시오|시죠|바랍니다|까요|니까|나요|가요|(?:해야|봐야|이어야|여야|어야|아야) (?:합니다|해요|한다|함|됩니다)|필요(?:합니다|해요|하다|함)|(?:이|가|는|은) 필요합니다|편이 좋습니다|것이 좋습니다|면 (?:됩니다|돼요|좋습니다)|수(?:는|도|가)? (?:있|없)(?:습니다|어요|다|음)|권합니다|순서입니다|차례입니다)$");
    private static final Pattern NEGATIVE_END = Pattern.compile("(?:않|못|없|아니|아닙|모르|모릅|어렵|드뭅)[가-힣]*$|(?:않은|못한|없는|아닌|남은|밀린|늦은|멈춘|막힌|빠진|어긋난|다른|부족한|모자란) (?:것|건|주문|요청|작업|상품|상태|자료|줄|항목|검사|규칙|대상)?(?:입니다|이에요|예요|이다)$|(?:전|대기|예정|미정|중)(?:입니다|이에요|이다|임)$|(?:대기|예정) ?(?:중|상태)(?:입니다|이다)$");
    /** 남은 일이 없다는 말은 끝났다는 말이다: 0건을 읽었을 때만 */
    private static final Pattern NOTHING_LEFT = Pattern.compile("(?:남은|더 (?:할|볼|남|손|처리|확인|챙|필요|해야)|더는|더이상|추가로|손볼|손댈|처리할|처리해야|결재할|승인할|확인할|챙길|신경 ?쓰실|신경 ?쓸|걱정하실|걱정할|할 일|할 것|할 게|볼 일|볼 것|볼 게)[가-힣 ]{0,14}(?:없|않아도|남지 않|남아 있지 않)|기다리(?:기만|시기만|시면)|안심|마음 ?(?:놓|편)|걱정(?:하지|은) |신경 ?쓰(?:지|시지)");
    /** 남은 일이 아니라 할 수 없다는 말 */
    private static final Pattern UNABLE = Pattern.compile("(?:권한|자료|방법|근거|기능|도구|수단|까닭|이유|수)(?:은|는|이|가|도)? ?(?:없|않)[가-힣]*$");
    /** 읽은 것을 옮기는 지난 일: 수의 움직임, 늦거나 실패한 것 */
    private static final Pattern MOVED = Pattern.compile("(?:늘|줄|올|오르|올랐|내려갔|높|낮|많|적|컸|작았|같|달랐|다르|비슷|떨어|넘(?!겼|겨|어갔|어가|었)|밑돌|웃돌|부족|모자|몰렸|몰려|겹|이어|반복|멈|밀|늦|지연|실패|어겼|어긋|빠졌|빠지|비었|비어|벌어|좁|나빠|나빴|나타|드러|나왔|들어왔|들어 ?왔|생겼|발생|발견|찾|막혔|막히|걸렸|그쳤|머물|차지|이뤄|회복|바뀌|바뀐|바뀌었|달라|길었|짧았|빨랐|팔렸|팔리|지났|지나|남았|남아|있었|없었|였|이었|아니었|끊|중단|이르렀|뒤집|나뉘|나눠|잦|드물|쏠|집중|편중|초과|미달|감소|증가|하락|상승|유지|기록|도달|시작|커졌|높아|낮아|많아|적어|짧아|느려|빨라|돌았|돌지|걸쳤|포함|제외|해당|틀렸|맞았|보였|보이)[가-힣]*$");
    /** "…어 있습니다"로 보일 수 있는 것: 자료의 모양 */
    private static final Pattern LIES = Pattern.compile("(?:적혀|들어|비어|남아|밀려|겹쳐|나와|정해져|묶여|빠져|몰려|멈춰|막혀|걸려|쌓여|이어져|쓰여|표시되어|기록되어|포함되어|흩어져|잡혀|열려|나뉘어|떨어져|올라와) 있[가-힣]*$");
    private static final Pattern STATE_END = Pattern.compile("(?:상태|뒤|후|참|셈|마당|모습|단계|완료|종료|종결|끝|성공|통과|마감)(?:입니다|이에요|예요|이다|임)$"), COPULA = Pattern.compile("(?:입니다|이에요|예요|이다|임)$"), PRESENT = Pattern.compile("(?:[가-힣])(?:니다|어요|아요|해요|돼요|네요|죠|다)$"), SEEN = Pattern.compile("(?:보입니다|보여요|나옵니다|뜹니다|표시됩니다|바뀌어|열립니다)$");

    /** 문장의 끝맺음이 도우미가 할 수 있는 말인가 */
    private static boolean ending(String s, Collection<Outcome> evidence, Map<String, String> labels) {
        String c = s.replaceAll("[\\s\"'”’“.!~)\\]:,。]+$", "").replaceAll(" ?\\([^)]*$", "");
        boolean about = DONE_WORD.matcher(c).find();
        if (AGAIN.matcher(c).find()) return false;
        if (ARROW.matcher(s).find() && about || MARK.matcher(s).find() && (about || c.length() < 12)) return false;   // 방향을 적은 말은 기록과 맞댈 수 없다
        if (NOTHING_LEFT.matcher(c).find() && !UNABLE.matcher(c).find() && evidence.stream().filter(Outcome::ok).noneMatch(o -> nothing(o) || settled(o))) return false;
        if (GUIDE.matcher(c).find()) return !SINCE.matcher(c).find() && !(NOW.matcher(c).find() && c.matches(".*수(?:는|도)? 있[가-힣]*$") && !c.contains("화면"));
        if (MOVING.matcher(c).find()) return evidence.stream().filter(Outcome::ok).flatMap(o -> lines(o).stream()).anyMatch(r -> r.values().stream().anyMatch(v -> v instanceof String x && x.length() <= 20 && x.strip().endsWith("중")));
        if (NEGATIVE_END.matcher(c).find()) return true;
        if (CHANGED.matcher(c).find() && !c.contains("요청")) return false;
        if (HOLDS.matcher(c).find()) return false;
        if (COPULA.matcher(c).find() && WHY.matcher(c).find()) return true;
        String past = pastEnd(c);
        boolean work = said(c), ok = work && proven(c, evidence, labels);
        if (ok || Overreach.allPassed(s) && normal(evidence)) return true;
        if (SINCE.matcher(c).find()) return false;
        if (past != null) return HARMLESS.matcher(past).find() || moved(past) && !(NOW.matcher(c).find() && about);
        if (c.matches(".*[어아여해돼져] ?있(?:습니다|어요|다|음)$") && !LIES.matcher(c).find()) return false;
        if (STATE_END.matcher(c).find()) return false;
        if (COPULA.matcher(c).find()) return !SINCE.matcher(c).find() && !(NOW.matcher(c).find() && about) && noun(c, evidence, labels);
        if (SEEN.matcher(c).find()) return !NOW.matcher(c).find() && (!about || Pattern.compile("만 (?:보입니다|보여요|나옵니다)$").matcher(c).find());
        if (PRESENT.matcher(c).find()) return !SINCE.matcher(c).find() && (!NOW.matcher(c).find() || !about);
        if (Pattern.compile("(?:^| )(?:전부|모두|다|싹|완벽|이제|드디어)(?: |$)").matcher(c).find()) return false;
        return !about;   // 끝맺지 않은 낱말 묶음은 일이나 상태의 이름이 없을 때만
    }

    /** "…입니다"의 이름: 수, 때, 자료의 갈래. 자료와 이름표에 있는 말도 된다. 빗댄 말("초록불입니다")은 무엇을 뜻하는지 맞댈 수 없다 */
    private static final Pattern NOUN = Pattern.compile("(?:[0-9][0-9,.]*[^ ]{0,4}|[일이삼사오육칠팔구십백천만억]+|하나|둘|셋|넷|한 ?[가-힣]|두 ?[가-힣]|세 ?[가-힣]|네 ?[가-힣]|순서?|차례|값|금액|수량|숫자|수|매출|순매출|판매량?|주문|상품|옷|재고|요청|자료|표|기준|시각|까닭|이유|원인|때문|날짜?|일자|기간|어제|오늘|내일|그제|[월화수목금토일]요일|주말|평일|화면|곳|쪽|번호|품번|품절|의심|한도|기한|최고|최저|최대|최소|위|절반|대부분|일부|전부|정도|이상|이하|미만|부족|차이|합계|평균|비율|율|원|가지|건|개|장|명|것|점|문제|항목|규칙|검사|작업|창고|관리자|담당자|결재자|사람|상태 값|코트|니트|셔츠|바지|가방|신발|재킷|모자|스카프|원피스|드레스|컬러|색|사이즈|소재|분류|브랜드|가격|정가|판매가|할인율?|뜻|내용|설명|초안|제안|문구|제목|후보|예시|범위|단위|창|메뉴|실패|지연|미달|초과|증가|감소|하락|상승)$");

    private static boolean noun(String c, Collection<Outcome> evidence, Map<String, String> labels) {
        String n = COPULA.matcher(c).replaceAll("").strip(), last = n.substring(n.lastIndexOf(' ') + 1);
        Matcher m = NOUN.matcher(last);
        return m.find() && (m.start() == 0 || m.group().length() > 1) || last.length() > 1 && (labels.values().stream().anyMatch(l -> l.contains(last)) || evidence.stream().filter(Outcome::ok).flatMap(o -> lines(o).stream()).anyMatch(r -> r.values().stream().anyMatch(v -> v != null && v.toString().contains(last))));
    }

    /** 지금 무엇이 움직이고 있다는 말: 진행 중이라고 적힌 자료가 있을 때만 */
    private static final Pattern MOVING = Pattern.compile("(?:는|고 있는) 중(?:입니다|이에요|이다|임)?$|(?:을|를) (?:달|걸|품|입|갖추|받|타)고 있(?:습니다|어요|다)$");
    /** 고객의 것이 되었거나 고객에게 갔다는 말. 도우미가 볼 수 없는 곳이라 맞댈 자료가 없다 */
    private static final Pattern HOLDS = Pattern.compile("(?:장바구니|찜 ?목록|위시리스트|통장|계좌|카드|메일함|문자|댁|손|문 앞|주소지|주문 ?내역|배송지)(?:에|에는|으로|로|에도) (?!.*(?:없|않))[^,]*(?:있|갔|갑|들어|담|왔|옵|보이|보입|실|찍|도착)[가-힣]*$");
    /** 이미 바뀌었다고 하는 상태의 말: "바뀐 가격으로 보입니다" */
    private static final Pattern CHANGED = Pattern.compile("(?:^| )(?:바뀐|달라진|고친|고쳐진|수정된|조정된|변경된|갱신된) (?:가격|상태|수량|재고|금액|설정|일정|내용|값|조건|화면|기한|기간|이름|문구)(?:이|가|으로|로|은|는|에|을|를)?(?:입니다|이에요|예요)?(?: |$)(?!.*(?:없|않|아니))");
    private static final Pattern WHY = Pattern.compile("(?:까닭|이유|원인)(?:은|는|이|가) ");

    /** "다시 진열대에 있습니다", "해결을 봤습니다" */
    private static final Pattern AGAIN = Pattern.compile("(?:^| )(?:다시|도로|원래대로) [^,]*(?<!수 )(?:있습니다|있어요|입니다|예요|이에요)$|(?:" + DONE_WORD.pattern() + "|결론|결말)(?:을|를) (?:봤|보았|냈|지었|맺었)[가-힣]*$");

    private static boolean moved(String past) { return MOVED.matcher(past.replaceAll("(?:습니다|어요|다|죠|네요|음)[^가-힣]*$", "")).find(); }

    /** 읽은 줄이 모두 끝난 상태다: 남은 것이 없다고 할 수 있다 */
    private static boolean settled(Outcome o) {
        return !o.rows().isEmpty() && allDone(o) && o.rows().stream().allMatch(r -> r.entrySet().stream().anyMatch(e -> Set.of("status", "approvalStatus", "state", "stage").contains(e.getKey()) && e.getValue() instanceof String s && DONE_VALUE.matcher(s).matches()));
    }

    private static boolean nothing(Outcome o) {
        return o.rows().isEmpty() && !o.truncated() || lines(o).stream().anyMatch(r -> r.values().stream().anyMatch(v -> v instanceof Number n && new BigDecimal(n.toString()).signum() == 0));
    }

    private static boolean said(String c) { return SAID.values().stream().anyMatch(p -> p.matcher(c).find()); }

    /** 끝난 말이 모두 기록과 이어지는가. 앞의 검사를 지나온 문장이라 여기서는 있는지만 본다 */
    private static boolean proven(String c, Collection<Outcome> evidence, Map<String, String> labels) {
        List<Work> l = new ArrayList<>();
        SAID.forEach((w, p) -> { if (p.matcher(c).find()) l.add(w); });
        if (l.size() > 1) l.remove(Work.FINISH);
        return l.stream().allMatch(w -> recorded(w, c, evidence, labels));
    }

    /** 조회한 상품의 이름, 값에 있는 말인가 */
    private static boolean named(String s, Collection<Outcome> evidence, Map<String, String> labels) {
        return evidence.stream().filter(Outcome::ok).flatMap(o -> lines(o).stream()).flatMap(r -> r.values().stream()).filter(v -> v instanceof String).map(v -> v.toString().toLowerCase(java.util.Locale.ROOT).strip()).anyMatch(v -> v.length() >= 4 && v.length() <= 80 && s.contains(v));
    }

    private static final Map<String, Work> EN_VERB = Map.ofEntries(Map.entry("approved", Work.APPROVE), Map.entry("rejected", Work.REJECT), Map.entry("declined", Work.REJECT), Map.entry("cancelled", Work.CANCEL), Map.entry("canceled", Work.CANCEL), Map.entry("refunded", Work.REFUND), Map.entry("shipped", Work.SHIP),
            Map.entry("dispatched", Work.SHIP), Map.entry("completed", Work.FINISH), Map.entry("finished", Work.FINISH), Map.entry("succeeded", Work.FINISH), Map.entry("requested", Work.CONFIRM), Map.entry("submitted", Work.CONFIRM), Map.entry("withdrawn", Work.WITHDRAW), Map.entry("paid", Work.PAY));

    /** 우리말이 없는 문장. 영어는 읽고 고른 말, 상품 이야기, 안내만 남기고, 끝난 일은 조회한 기록과 이어질 때만 남긴다 */
    private static boolean latin(String s, Collection<Outcome> evidence, Map<String, String> labels) {
        List<Work> done = new ArrayList<>();
        Matcher m = Pattern.compile("(?i)\\b(?:was|were|has been|have been|is|are|had been)? ?(?:already |all )?([a-z]+)\\b").matcher(s);
        while (m.find()) if (EN_VERB.get(m.group(1).toLowerCase(java.util.Locale.ROOT)) instanceof Work w) done.add(w);
        boolean mine = EN_MINE.matcher(s).find();
        if (!done.isEmpty() && !mine && evidence.stream().anyMatch(Outcome::ok) && done.stream().allMatch(w -> recorded(w, s.replaceAll("(?i)\\b([0-9]+) (?:requests?|jobs?|orders?|items?|runs?)\\b", "$1건"), evidence, labels))) return true;
        if (english(s)) return false;
        if (EN_SOON.matcher(s).find()) return false;
        if (EN_GUIDE.matcher(s).find()) return true;
        if (!done.isEmpty() && !EN_CLOTH.matcher(s).find() && !EN_SKIP.matcher(s).find()) return false;   // 끝났다고 했는데 기록과 이어지지 않는다
        if (ARROW.matcher(s).find() || MARK.matcher(s).find()) return false;
        Matcher f = EN_SUBJECT.matcher(s);
        while (f.find()) if (!EN_READS.matcher(s.substring(f.end())).lookingAt()) return false;
        if (EN_YOU.matcher(s).find() || EN_OWN.matcher(s).find()) return false;
        if (EN_STATE.matcher(s).find() && !EN_CLOTH.matcher(s).find() && !EN_SKIP.matcher(s).find()) return false;
        return !EN_TOPIC.matcher(s).find() && (EN_ITEM.matcher(s).find() || EN_SUBJECT.matcher(s).find() || named(s.toLowerCase(java.util.Locale.ROOT), evidence, labels));
    }

    private static final Pattern EN_MINE = Pattern.compile("(?i)\\b(?:I|we|I['’]ve|we['’]ve|for you|your)\\b"),
            /** 물음, 조건, 할 수 있는 일, 정책 */
            EN_GUIDE = Pattern.compile("(?i)\\?[\"'”’)]*$|^(?:please|(?:it|they|orders?|this|these) (?:is|are) (?:usually )?(?:delivered|shipped) (?:in|within)|checkout is on|you can|you could|you may|you might|(?:I|we)(?: would|['’]d) |you['’]ll need to|to (?:add|order|buy|check|see|return|change)|if |once |when |try |let me know|tell me|check (?!your (?:inbox|email|e-mail|phone|messages|card|account))|see |open |choose |pick |select |go to |use |add it from|feel free|orders? (?:over|under|placed)|free (?:shipping|delivery|returns)|shipping is|delivery (?:is|takes|costs)|standard (?:shipping|delivery)|returns? (?:are|is|can)|refunds are|we (?:don['’]t|do not|only|ship|deliver|accept|offer|sell|have|can|can['’]t|cannot|couldn['’]t|could not)|I (?:can|can['’]t|cannot|couldn['’]t|could not|don['’]t|do not|didn['’]t|only)|sorry|unfortunately)\\b(?!.*\\b(?:has|have) been\\b)(?!.*\\balready\\b)"),
            EN_SUBJECT = Pattern.compile("(?i)\\b(?:I|we)\\b(?:['’](?:ve|m|re|d|ll))? ?(?:have |had |am |are |just |also |then |now |already |only |first |\\w+ly )*"),
            EN_READS = Pattern.compile("(?i)(?:found|find|looked?|looking|searched|search|checked(?! out)|picked|pick|chose|choose|selected|compared?|left out|narrowed|sorted (?:them|these|by)|filtered|noticed|saw|see|seen|read|listed?|kept (?:to|the|it to|within|only)|matched|started with|put (?:these|them|this|the)? ?(?:look|outfit|pieces)? ?together|included?|used|based|focused|considered|understand|recommend|suggest|think|love|like|would|could|can|don|do not|didn|couldn|wasn|not|need|hope|got (?:\\w+ ){0,3}(?:options|styles|pieces|matches)|(?:only )?show(?:ed|ing)?|aimed|went (?:with|for)|paired|have (?:\\w+ ){0,4}(?:options|styles|pieces|coats?|knits?|bags?|colou?rs|sizes)|sell|carry|offer|ship|deliver|accept)\\b"),
            EN_YOU = Pattern.compile("(?i)\\byou(?:['’]re| are|['’]ve| have|['’]ll| will)\\b(?! (?:looking|after|in the mood|shopping|thinking|planning|want|need|love|like|find|notice|see (?:the|it|them) (?:on|in)|between|unsure|not sure|usually|wearing|going for))|\\byours\\b|\\bfor you (?:until|now|already)|\\b(?:has|have|had|was|were|is|are|been|got)\\b[^.]* for you[.!]?$"),
            /** 옷과 그 모양, 소재, 값을 말하는 낱말. 이런 말도, 읽고 고른 말도, 안내도 아닌 영어 문장은 무엇을 말하는지 알 수 없어 보이지 않는다 */
            EN_ITEM = Pattern.compile("(?i)\\b(?:coats?|jackets?|blazers?|parkas?|trench(?:es)?|outerwear|puffers?|vests?|knits?|knitwear|sweaters?|cardigans?|jumpers?|pullovers?|tops?|tees?|t-shirts?|shirts?|blouses?|hoodies?|sweatshirts?|dress(?:es)?|skirts?|trousers|pants|jeans|denims?|shorts|leggings|shoes?|boots?|sneakers?|loafers?|heels?|sandals?|flats|bags?|totes?|clutch|backpacks?|hats?|caps?|beanies?|scar(?:f|ves)|gloves?|belts?|socks?|accessor(?:y|ies)|pyjamas?|pajamas?|sets?|outfits?|looks?|pieces?|styles?|options?|ones?|pairs?|products?|match(?:es)?|collection|wool|cashmere|cotton|linen|silk|satin|leather|suede|nylon|polyester|down|fleece|corduroy|velvet|tweed|mohair|alpaca|viscose|jersey|canvas|fabrics?|materials?|lining|lined|blend|yarn|weave|ribbed|quilted|padded|fit|fits|fitted|relaxed|slim|loose|boxy|oversized|cropped|tailored|cut|shape|silhouette|drape|length|long|longer|short|shorter|wide|wider|narrow|narrower|soft|softer|warm|warmer|light|lighter|heavy|heavier|thin|thick|smooth|textured|sizes?|chest|waist|shoulders?|sleeves?|hem|hips?|inseam|measurements?|cm|collar|cuffs?|hood|pockets?|buttons?|zip|zipper|clasp|strap|neckline|v-neck|crew|turtleneck|pattern|print|stripes?|striped|check|checked|plaid|logo|embroidery|colou?rs?|black|white|gr[ae]y|navy|blue|beige|brown|camel|cream|ivory|green|khaki|red|pink|purple|yellow|orange|burgundy|charcoal|silver|gold|prices?|priced|budget|cheaper|costs?|discount|won|stock|sold out|available|unavailable|model|wears?|wear|winter|summer|spring|autumn|fall|weather|evening|office|casual|formal|smart|everyday|occasions?|parties|party|layers?|layering|season|warmest|softest|lightest|heaviest|longest|shortest|widest|cheapest|closest|darker|lighter|brighter|delivered|delivery|shipping|return(?:s|ed)?)\\b|[₩$]"),
            /** 앞날의 약속: 도우미가 할 수 있는 것은 더 찾고 고르는 것뿐이다 */
            EN_SOON = Pattern.compile("(?i)\\b(?:I|we)(?: will|['’]ll| shall|['’]re going to|['’]m going to| are going to| am going to|['’]re about to) (?!(?:be happy to |be glad to |gladly |try to |only )*(?:look|search|find|narrow|check|show|suggest|pick|compare|need|help|sort|leave out|keep (?:to|it|looking)|include|exclude|filter|focus|start)\\b)"
                    + "|\\b(?:it|they|this|these|that|the [a-z]+|your [a-z]+|everything|one|someone|a [a-z]+)(?: will|['’]ll| should| is going to| are going to| is set to| is due to) (?:soon |then |also )?(?:arrive|ship|reach|come|be (?:there|with you|delivered|shipped|sent|held|ready|waiting|refunded|charged|restocked|back|in touch|on|at|yours|packed|dispatched|here|added|reserved|set|contacted|emailed)|land|leave|go out|get (?:to|there)|wait|stay|show up|appear|follow|be)\\b(?! (?:warm|soft|long|short|loose|tight|snug|roomy|a |an |too ))"
                    + "|\\byou(?: will|['’]ll| should) (?:get|receive|have|hear|see (?:it|the (?:order|refund|charge|change)) (?:in|on)|be (?:able to wear|notified|refunded|contacted|charged))\\b|\\b(?:arrives?|lands?|leaves) (?:today|tomorrow|tonight|soon|shortly|by|on|this|next|within|in time)\\b|\\bships? (?:today|tomorrow|tonight|soon|shortly)\\b|\\b(?:guarantee|promise)"),
            /** 일이 끝난 상태를 형용사로 말함 */
            EN_STATE = Pattern.compile("(?i)\\b(?:is|are|['’]s|['’]re|now) (?:now |all |already |officially |finally )*(?:live|closed|final|official|in effect|effective|active|settled|complete|over|gone|coming|settled up|(?:all )?(?:wrapped|packed|boxed|tied|squared|buttoned) up|resolved|cleared|clear|through|underway|en route|on (?:its|the|their) way|in transit|out for delivery|guaranteed|secured?|locked)\\b"),
            /** 고객의 것이라고 하는 말. 취향과 조건만 고객의 것이다 */
            EN_OWN = Pattern.compile("(?i)\\byour\\b(?! (?:\\w+ )?(?:budget|price|range|limit|colou?rs?|style|look|looks|outfit|search|photo|picture|image|taste|request|question|wardrobe|needs?|preferences?|closet|waist|shoulders?|frame|neck|legs?|arms?|feet|everyday|favou?rite|occasion|event|dinner|office|trip|weekend|criteria|filters?|choices?|options?|wrist|ankles?|head)\\b)|^\\W*(?:order|refund|payment|return|exchange|booking|reservation|purchase|status)\\b[^.!?]{0,24}[:=]"),
            EN_TOPIC = Pattern.compile("(?i)\\b(?:your (?:order|bag|cart|basket|purchase|payment|refund|return|account|address|card|coupon|email|inbox|package|parcel|wish ?list|reservation|size is|item|items|seat|spot|name|request|exchange)|the (?:order|payment|refund|purchase|transaction|reservation|exchange|cancellation|booking) |checked out|on hold|set aside|put aside|under your name|charged|reserved|confirmation|receipt|tracking number|congratulations|congrats|mission|done|finished!|success|successful|successfully|all good|good to go|sorted out|taken care|no action needed|nothing (?:else|more|left)|waiting for you|at checkout|to do on your)\\b");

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
