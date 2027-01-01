package my.prac.core.baby.service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Resource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import my.prac.core.baby.dao.BabyDAO;
import my.prac.core.baby.dto.BabyAlertDto;
import my.prac.core.baby.dto.BabyDto;
import my.prac.core.baby.dto.BabyLogDto;
import my.prac.core.baby.dto.BabyMemberDto;
import my.prac.core.car.push.CarPushService;

/** 육아 기록: 아기/보호자/기록 관리, 일일 요약 계산, 보호자 알림 */
@Service("core.baby.BabyService")
public class BabyService {

    private static final Logger logger = LoggerFactory.getLogger(BabyService.class);

    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    public static final String APP = "BABY";
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";   // 헷갈리는 0/O/1/I 제외
    private static final int INVITE_HOURS = 72;
    /** 이 시간보다 오래된 시각의 기록(나중에 채워 넣는 기록)은 보호자 알림을 보내지 않음 */
    private static final long LIVE_WINDOW_MIN = 180;

    private final SecureRandom random = new SecureRandom();

    @Resource(name = "core.baby.BabyDAO")
    private BabyDAO dao;

    @Resource(name = "core.car.CarPushService")
    private CarPushService pushService;

    // ===== 시간 =====

    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE).withSecond(0).withNano(0);
    }

    public static String fmt(LocalDateTime t) {
        return t.format(DT);
    }

    static LocalDateTime parse(String s) {
        return LocalDateTime.parse(s.trim().replace(' ', 'T'));
    }

    // ===== 아기 / 보호자 =====

    public List<BabyDto> myBabies(String me) {
        return dao.getBabiesByMember(me);
    }

    public boolean isMember(int babyId, String me) {
        return me != null && dao.getMember(babyId, me) != null;
    }

    public boolean isOwner(int babyId, String me) {
        BabyMemberDto m = me == null ? null : dao.getMember(babyId, me);
        return m != null && m.getIsOwner() == 1;
    }

    public BabyDto getBaby(int babyId) {
        return dao.getBaby(babyId);
    }

    public BabyDto createBaby(String me, String name, String birthDate, String gender, String relation) {
        BabyDto b = new BabyDto();
        b.setName(name);
        b.setBirthDate(birthDate);
        b.setGender(gender);
        b.setFeedRemindHours(0);
        b.setCreatedBy(me);
        dao.insertBaby(b);
        dao.insertMember(b.getBabyId(), me, relation, 1);
        return b;
    }

    public boolean updateBaby(int babyId, String name, String birthDate, String gender, double remindHours) {
        BabyDto b = new BabyDto();
        b.setBabyId(babyId);
        b.setName(name);
        b.setBirthDate(birthDate);
        b.setGender(gender);
        b.setFeedRemindHours(remindHours);
        return dao.updateBaby(b) > 0;
    }

    public List<BabyMemberDto> members(int babyId) {
        return dao.getMembers(babyId);
    }

    public boolean updateMember(int babyId, String me, String relation, String notifyActivity, String notifyRemind) {
        return dao.updateMember(babyId, me, relation, "N".equals(notifyActivity) ? "N" : "Y", "N".equals(notifyRemind) ? "N" : "Y") > 0;
    }

    /** 보호자 초대 코드 발급 (72시간, 1회용) */
    public String createInvite(int babyId, String me) {
        for (int attempt = 0; attempt < 5; attempt++) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 6; i++) b.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
            try {
                dao.insertInvite(b.toString(), babyId, me, INVITE_HOURS);
                return b.toString();
            } catch (Exception e) {
                logger.warn("초대 코드 중복, 재시도", e);   // 코드가 겹친 경우만 재시도
            }
        }
        return null;
    }

    /** 초대 코드로 보호자 합류. 합류한 아기 ID, 실패하면 null */
    public Integer joinByCode(String code, String me, String relation) {
        if (code == null) return null;
        String c = code.trim().toUpperCase();
        Integer babyId = dao.getInviteBabyId(c);
        if (babyId == null) return null;
        if (dao.getMember(babyId, me) != null) return babyId;   // 이미 보호자면 그대로 성공 처리 (코드는 소모하지 않음)
        if (dao.useInvite(c, me) == 0) return null;             // 동시에 쓴 다른 사람이 먼저 썼다면 실패
        dao.insertMember(babyId, me, relation, 0);
        return babyId;
    }

    /** 보호자 탈퇴. 마지막 보호자였다면 아기 기록을 숨김 처리 */
    public void leave(int babyId, String me) {
        dao.deleteMember(babyId, me);
        if (dao.getMembers(babyId).isEmpty()) dao.hideBaby(babyId);
    }

    // ===== 기록 =====

    public List<BabyLogDto> logsOfDay(int babyId, LocalDate day) {
        return dao.getLogsRange(babyId, fmt(day.atStartOfDay()), fmt(day.plusDays(1).atStartOfDay()));
    }

    public List<BabyLogDto> growth(int babyId) {
        return dao.getGrowthLogs(babyId);
    }

    public BabyLogDto getLog(int logId) {
        return dao.getLog(logId);
    }

    /** 베이비브레짜 세척기 한 번 도는 시간(분) */
    private static final int WASH_MIN = 88;

    /** 입력값 검증/정리. 문제가 있으면 오류 메시지 */
    public String normalize(BabyLogDto d) {
        String t = d.getLogType();
        if (!Arrays.asList("FORMULA", "BREAST", "SOLID", "SLEEP", "DIAPER", "GROWTH", "TEMP", "MEDICINE", "PAIN", "WASH").contains(t)) return "기록 종류를 확인해 주세요.";
        LocalDateTime start, end = null;
        try {
            start = parse(d.getStartAt());
            if (d.getEndAt() != null && !d.getEndAt().trim().isEmpty()) end = parse(d.getEndAt());
        } catch (Exception e) {
            return "시간을 확인해 주세요.";
        }
        if (start.isAfter(now().plusDays(1))) return "미래 시간은 입력할 수 없습니다.";
        if (end != null && end.isBefore(start)) return "끝나는 시간이 시작 시간보다 빠릅니다.";
        d.setStartAt(fmt(start));
        d.setEndAt(end == null ? null : fmt(end));
        if (!"SLEEP".equals(t) && !"BREAST".equals(t) && !"PAIN".equals(t)) d.setEndAt(null);
        if ("WASH".equals(t)) d.setEndAt(fmt(start.plusMinutes(WASH_MIN)));   // 세척은 정해진 시간 뒤에 끝남

        String memo = stripEmoji(d.getMemo());
        d.setMemo(memo.length() > 300 ? memo.substring(0, 300) : memo);

        // 종류와 상관없는 값은 비움
        if (!"FORMULA".equals(t) && !"SOLID".equals(t)) d.setMl(null);
        if (!"GROWTH".equals(t)) { d.setWeightKg(null); d.setHeightCm(null); d.setHeadCm(null); }
        if (!"TEMP".equals(t)) d.setTempC(null);
        if (!"BREAST".equals(t) && !"DIAPER".equals(t)) d.setDetail(null);

        switch (t) {
            case "FORMULA":
                if (d.getMl() == null || d.getMl() <= 0 || d.getMl() > 1000) return "분유량(ml)을 입력해 주세요.";
                break;
            case "SOLID":
                if (d.getMl() != null && (d.getMl() < 0 || d.getMl() > 2000)) return "이유식 양을 확인해 주세요.";
                break;
            case "BREAST":
                if (!Arrays.asList("L", "R", "B").contains(d.getDetail())) return "수유한 쪽(좌/우/양쪽)을 선택해 주세요.";
                break;
            case "DIAPER":
                if (!Arrays.asList("PEE", "POOP", "BOTH").contains(d.getDetail())) return "기저귀 종류를 선택해 주세요.";
                break;
            case "GROWTH":
                if (d.getWeightKg() == null && d.getHeightCm() == null && d.getHeadCm() == null) return "체중, 키, 머리둘레 중 하나는 입력해 주세요.";
                if (d.getWeightKg() != null && (d.getWeightKg() < 0.3 || d.getWeightKg() > 40)) return "체중을 확인해 주세요.";
                if (d.getHeightCm() != null && (d.getHeightCm() < 20 || d.getHeightCm() > 130)) return "키를 확인해 주세요.";
                if (d.getHeadCm() != null && (d.getHeadCm() < 20 || d.getHeadCm() > 60)) return "머리둘레를 확인해 주세요.";
                break;
            case "TEMP":
                if (d.getTempC() == null || d.getTempC() < 30 || d.getTempC() > 43) return "체온을 확인해 주세요.";
                break;
            case "MEDICINE":
                if (d.getMemo().isEmpty()) return "약 이름을 입력해 주세요.";
                break;
            default:
                break;
        }
        return null;
    }

    /**
     * 기록 저장 (id 가 0이면 등록). 검증 오류가 있으면 오류 메시지 반환, 성공이면 null.
     * 저장 후 다른 보호자에게 알림(최근 시각의 기록만).
     */
    public String saveLog(BabyLogDto d, String me) {
        String err = normalize(d);
        if (err != null) return err;
        BabyLogDto before = null;
        if (d.getLogId() > 0) {
            before = dao.getLog(d.getLogId());
            if (before == null || before.getBabyId() != d.getBabyId()) return "기록을 찾을 수 없습니다.";
        }
        if ("SLEEP".equals(d.getLogType()) && d.getEndAt() == null) {   // 자는 중 기록은 아기당 하나만
            BabyLogDto open = dao.getOpenSleep(d.getBabyId());
            if (open != null && open.getLogId() != d.getLogId()) return "이미 자는 중으로 기록되어 있습니다.";
        }
        if ("PAIN".equals(d.getLogType()) && d.getEndAt() == null) {    // 아픈 중 기록도 하나만
            BabyLogDto open = dao.getOpenPain(d.getBabyId());
            if (open != null && open.getLogId() != d.getLogId()) return "이미 배가 아픈 중으로 기록되어 있습니다.";
        }
        if ("WASH".equals(d.getLogType()) && before == null) {           // 세척기는 한 번에 하나만
            BabyLogDto last = dao.getLastOfType(d.getBabyId(), "WASH");
            if (last != null && parse(last.getEndAt()).isAfter(now())) return "이미 세척 중이에요.";
        }
        if (before == null) {
            d.setCreatedBy(me);
            dao.insertLog(d);
        } else {
            if (dao.updateLog(d) == 0) return "기록을 찾을 수 없습니다.";
        }
        notifyActivity(d, before, me);
        return null;
    }

    public boolean deleteLog(int logId, int babyId, String me) {
        BabyLogDto before = dao.getLog(logId);
        boolean ok = dao.hideLog(logId, babyId) > 0;
        if (ok && before != null && before.getBabyId() == babyId) {
            try { sendToMembers(babyId, me, typeLabel(before.getLogType()) + " 기록을 삭제했어요"); } catch (Exception e) { logger.warn("삭제 알림 실패", e); }
        }
        return ok;
    }

    // ===== 일일 요약 =====

    /** 하루 요약 + 현재 상태(마지막 수유, 수면 상태) */
    public Map<String, Object> summary(int babyId, LocalDate day) {
        LocalDateTime now = now();
        Map<String, Object> m = summarize(logsOfDay(babyId, day), day, now);
        BabyLogDto lastFeed = dao.getLastFeed(babyId);
        BabyLogDto openSleep = dao.getOpenSleep(babyId);
        BabyLogDto lastWake = dao.getLastSleepEnd(babyId);
        Map<String, Object> status = new LinkedHashMap<String, Object>();
        status.put("now", fmt(now));
        if (lastFeed != null) {
            status.put("lastFeedAt", lastFeed.getStartAt());
            status.put("lastFeedType", lastFeed.getLogType());
            status.put("lastFeedMl", lastFeed.getMl());
            status.put("lastFeedMinAgo", Duration.between(parse(lastFeed.getStartAt()), now).toMinutes());
        }
        if (openSleep != null) {
            status.put("sleeping", true);
            status.put("sleepStartAt", openSleep.getStartAt());
            status.put("sleepLogId", openSleep.getLogId());
            status.put("sleepMin", Duration.between(parse(openSleep.getStartAt()), now).toMinutes());
        } else {
            status.put("sleeping", false);
            if (lastWake != null) status.put("awakeMin", Duration.between(parse(lastWake.getEndAt()), now).toMinutes());
        }
        BabyLogDto openPain = dao.getOpenPain(babyId);
        if (openPain != null) {
            status.put("paining", true);
            status.put("painStartAt", openPain.getStartAt());
            status.put("painLogId", openPain.getLogId());
        }
        BabyLogDto wash = dao.getLastOfType(babyId, "WASH");
        if (wash != null && wash.getEndAt() != null) {
            LocalDateTime washEnd = parse(wash.getEndAt());
            if (washEnd.isAfter(now)) {
                status.put("washing", true);
                status.put("washLog", wash);
                status.put("washLeftMin", (Duration.between(now, washEnd).getSeconds() + 59) / 60);
                status.put("washTotalMin", WASH_MIN);
                if (lastFeed != null) {    // 세척이 끝나는 시점에 마지막 수유가 얼마나 지나 있을지
                    status.put("feedAtWashEndMin", Duration.between(parse(lastFeed.getStartAt()), washEnd).toMinutes());
                }
            } else {
                status.put("washDoneAt", wash.getEndAt());
            }
        }
        m.put("status", status);
        return m;
    }

    /** 최근 7일(마지막 날 포함) 일별 요약 */
    public List<Map<String, Object>> week(int babyId, LocalDate endDay) {
        LocalDate start = endDay.minusDays(6);
        List<BabyLogDto> logs = dao.getLogsRange(babyId, fmt(start.atStartOfDay()), fmt(endDay.plusDays(1).atStartOfDay()));
        LocalDateTime now = now();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 7; i++) {
            LocalDate d = start.plusDays(i);
            Map<String, Object> s = summarize(logs, d, now);
            s.put("date", d.toString());
            out.add(s);
        }
        return out;
    }

    /** 해당 날짜(day)에 대한 합계. logs 에는 그날과 겹치는 기록이 들어 있어야 한다 */
    static Map<String, Object> summarize(List<BabyLogDto> logs, LocalDate day, LocalDateTime now) {
        LocalDateTime dayStart = day.atStartOfDay(), dayEnd = day.plusDays(1).atStartOfDay();
        double formulaMl = 0, solidMl = 0;
        int formulaCnt = 0, breastCnt = 0, solidCnt = 0, pee = 0, poop = 0, feedCnt = 0;
        long breastMin = 0, sleepMin = 0, napMin = 0, nightMin = 0;
        int sleepCnt = 0;
        List<LocalDateTime> feedTimes = new ArrayList<LocalDateTime>();

        for (BabyLogDto l : logs) {
            LocalDateTime s = parse(l.getStartAt());
            boolean startsToday = !s.isBefore(dayStart) && s.isBefore(dayEnd);
            switch (l.getLogType()) {
                case "FORMULA":
                    if (startsToday) { formulaCnt++; formulaMl += l.getMl() == null ? 0 : l.getMl(); feedTimes.add(s); }
                    break;
                case "BREAST":
                    if (startsToday) {
                        breastCnt++;
                        if (l.getEndAt() != null) breastMin += Math.max(0, Duration.between(s, parse(l.getEndAt())).toMinutes());
                        feedTimes.add(s);
                    }
                    break;
                case "SOLID":
                    if (startsToday) { solidCnt++; solidMl += l.getMl() == null ? 0 : l.getMl(); }
                    break;
                case "DIAPER":
                    if (startsToday) {
                        if ("PEE".equals(l.getDetail()) || "BOTH".equals(l.getDetail())) pee++;
                        if ("POOP".equals(l.getDetail()) || "BOTH".equals(l.getDetail())) poop++;
                    }
                    break;
                case "SLEEP": {
                    LocalDateTime e = l.getEndAt() == null ? now : parse(l.getEndAt());
                    LocalDateTime a = s.isAfter(dayStart) ? s : dayStart;
                    LocalDateTime b = e.isBefore(dayEnd) ? e : dayEnd;
                    long min = Duration.between(a, b).toMinutes();
                    if (min > 0) {
                        sleepMin += min;
                        int h = s.getHour();
                        if (h >= 19 || h < 6) nightMin += min; else napMin += min;   // 시작 시각 기준 밤잠/낮잠
                    }
                    if (startsToday) sleepCnt++;
                    break;
                }
                default:
                    break;
            }
        }
        feedCnt = formulaCnt + breastCnt;
        long avgGap = 0;
        if (feedTimes.size() >= 2) {
            java.util.Collections.sort(feedTimes);
            long total = 0;
            for (int i = 1; i < feedTimes.size(); i++) total += Duration.between(feedTimes.get(i - 1), feedTimes.get(i)).toMinutes();
            avgGap = total / (feedTimes.size() - 1);
        }
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("formulaMl", Math.round(formulaMl * 10) / 10.0);
        m.put("formulaCount", formulaCnt);
        m.put("breastCount", breastCnt);
        m.put("breastMin", breastMin);
        m.put("solidCount", solidCnt);
        m.put("solidMl", Math.round(solidMl * 10) / 10.0);
        m.put("feedCount", feedCnt);
        m.put("avgFeedGapMin", avgGap);
        m.put("sleepMin", sleepMin);
        m.put("napMin", napMin);
        m.put("nightMin", nightMin);
        m.put("sleepCount", sleepCnt);
        m.put("pee", pee);
        m.put("poop", poop);
        return m;
    }

    // ===== 보호자 알림 =====

    private void notifyActivity(BabyLogDto d, BabyLogDto before, String me) {
        try {
            String type = d.getLogType();
            LocalDateTime now = now();
            String text = null;
            boolean live;
            if ("SLEEP".equals(type)) {
                boolean woke = d.getEndAt() != null && (before == null || before.getEndAt() == null);
                if (woke) {
                    live = Duration.between(parse(d.getEndAt()), now).toMinutes() <= LIVE_WINDOW_MIN;
                    long min = Duration.between(parse(d.getStartAt()), parse(d.getEndAt())).toMinutes();
                    text = "아기가 깼어요 (" + durationText(min) + " 잤어요)";
                } else if (d.getEndAt() == null && before == null) {
                    live = Duration.between(parse(d.getStartAt()), now).toMinutes() <= LIVE_WINDOW_MIN;
                    text = "아기가 잠들었어요 (" + parse(d.getStartAt()).toLocalTime() + ")";
                } else {
                    text = "수면 기록을 수정했어요";
                    live = true;
                }
                if (!live) return;
            } else if ("PAIN".equals(type)) {
                boolean eased = d.getEndAt() != null && (before == null || before.getEndAt() == null);
                if (eased) {
                    if (Duration.between(parse(d.getEndAt()), now).toMinutes() > LIVE_WINDOW_MIN) return;
                    long min = Duration.between(parse(d.getStartAt()), parse(d.getEndAt())).toMinutes();
                    text = "엄마 배아픔이 괜찮아졌어요 (" + durationText(min) + " 동안)";
                } else if (d.getEndAt() == null && before == null) {
                    if (Duration.between(parse(d.getStartAt()), now).toMinutes() > LIVE_WINDOW_MIN) return;
                    text = "엄마 배가 아프기 시작했어요 (" + parse(d.getStartAt()).toLocalTime() + ")";
                } else {
                    text = "배아픔 기록을 수정했어요";
                }
            } else {
                if (before != null) { sendToMembers(d.getBabyId(), me, typeLabel(type) + " 기록을 수정했어요"); return; }   // 다른 기기 화면 동기화 겸 알림
                live = Duration.between(parse(d.getStartAt()), now).toMinutes() <= LIVE_WINDOW_MIN;
                if (!live) return;
                LocalTime t = parse(d.getStartAt()).toLocalTime();
                if ("FORMULA".equals(type)) text = "분유 " + trimNum(d.getMl()) + "ml를 먹였어요 (" + t + ")";
                else if ("BREAST".equals(type)) text = "모유 수유를 했어요 (" + sideText(d.getDetail()) + ", " + t + ")";
                else if ("SOLID".equals(type)) text = "이유식을 먹였어요 (" + t + ")";
                else if ("TEMP".equals(type)) text = "체온 " + trimNum(d.getTempC()) + "℃를 기록했어요";
                else if ("MEDICINE".equals(type)) text = "투약을 기록했어요 (" + d.getMemo() + ")";
                else if ("DIAPER".equals(type)) text = ("PEE".equals(d.getDetail()) ? "소변" : "POOP".equals(d.getDetail()) ? "대변" : "소변·대변") + " 기저귀를 갈았어요 (" + t + ")" + diaperWarn(d.getMemo());
                else if ("WASH".equals(type)) text = "브레짜 세척을 시작했어요 (" + parse(d.getEndAt()).toLocalTime() + "에 끝나요)";
                else if ("GROWTH".equals(type)) text = "성장을 기록했어요 (" + growthText(d) + ")";
                else return;
            }
            sendToMembers(d.getBabyId(), me, text);
        } catch (Exception e) {
            logger.warn("보호자 알림 실패", e);   // 알림 실패가 기록 저장에 영향을 주지 않도록
        }
    }

    private static String typeLabel(String t) {
        if ("FORMULA".equals(t)) return "분유";
        if ("BREAST".equals(t)) return "모유";
        if ("SOLID".equals(t)) return "이유식";
        if ("SLEEP".equals(t)) return "수면";
        if ("DIAPER".equals(t)) return "기저귀";
        if ("GROWTH".equals(t)) return "성장";
        if ("TEMP".equals(t)) return "체온";
        if ("MEDICINE".equals(t)) return "투약";
        if ("PAIN".equals(t)) return "배아픔";
        if ("WASH".equals(t)) return "브레짜 세척";
        return "";
    }

    /** 활동 알림을 켠 보호자 모두에게 발송 (앱이 열려 있는 기기는 알림과 함께 화면도 즉시 갱신) */
    private void sendToMembers(int babyId, String me, String text) {
        BabyDto baby = dao.getBaby(babyId);
        if (baby == null) return;
        BabyMemberDto actor = dao.getMember(babyId, me);
        String who = actor == null ? "" : (actor.getRelation() != null ? actor.getRelation() : actor.getNickname());
        String body = (who == null || who.isEmpty() ? "" : "[" + who + "] ") + text;   // 조사 문제를 피하려고 대괄호 표기
        for (BabyMemberDto m : dao.getMembers(babyId)) {
            if (!"Y".equals(m.getNotifyActivity())) continue;
            pushService.sendToUserApp(m.getKakaoId(), APP, "BABY", "👶 " + baby.getName(), body, "main", "icon/192.png",
                    "baby-" + babyId + "-" + System.currentTimeMillis());
        }
    }

    /** 수유 간격 알림: 마지막 수유 후 설정한 시간이 지나면 보호자 모두에게 한 번 알림 */
    public int sendFeedReminders() {
        int sent = 0;
        LocalDateTime now = now();
        for (BabyDto baby : dao.getRemindBabies()) {
            try {
                BabyLogDto last = dao.getLastFeed(baby.getBabyId());
                if (last == null) continue;
                if (baby.getLastRemindLogId() != null && baby.getLastRemindLogId() == last.getLogId()) continue;   // 이 수유에 대해 이미 알림
                LocalDateTime lastAt = parse(last.getStartAt());
                long elapsed = Duration.between(lastAt, now).toMinutes();
                long threshold = Math.round(baby.getFeedRemindHours() * 60);
                if (elapsed < threshold || elapsed > 24 * 60) continue;   // 기록이 하루 넘게 비었으면 알리지 않음
                dao.updateLastRemind(baby.getBabyId(), last.getLogId());   // 먼저 기록해 중복 발송 방지
                String body = "마지막 수유 후 " + durationText(elapsed) + "이 지났어요 (" + lastAt.toLocalTime()
                        + (last.getMl() != null ? ", " + trimNum(last.getMl()) + "ml" : "") + ")";
                for (BabyMemberDto m : dao.getMembers(baby.getBabyId())) {
                    if (!"Y".equals(m.getNotifyRemind())) continue;
                    pushService.sendToUserApp(m.getKakaoId(), APP, "BABY", "🍼 " + baby.getName() + " 수유 시간", body, "main",
                            "icon/192.png", "baby-remind-" + baby.getBabyId());
                    sent++;
                }
            } catch (Exception e) {
                logger.warn("수유 알림 처리 실패 baby={}", baby.getBabyId(), e);
            }
        }
        return sent;
    }

    // ===== 수면 시간표 =====

    private static boolean isNightStart(LocalDateTime s) {
        int h = s.getHour();
        return h >= 19 || h < 6;   // 시작 시각 기준 밤잠 (일일 요약과 같은 기준)
    }

    /** 최근 days일의 일자별 수면 구간(그날 0시 기준 분)과 평균 취침/기상 시각 */
    public Map<String, Object> sleepMap(int babyId, LocalDate endDay, int days) {
        days = Math.max(1, Math.min(30, days));
        LocalDate start = endDay.minusDays(days - 1);
        LocalDateTime now = now();
        List<BabyLogDto> sleeps = new ArrayList<BabyLogDto>();
        for (BabyLogDto l : dao.getLogsRange(babyId, fmt(start.atStartOfDay()), fmt(endDay.plusDays(1).atStartOfDay()))) {
            if ("SLEEP".equals(l.getLogType())) sleeps.add(l);
        }

        List<Map<String, Object>> dayList = new ArrayList<Map<String, Object>>();
        long totalMin = 0;
        int daysWithData = 0;
        for (int i = 0; i < days; i++) {
            LocalDate d = start.plusDays(i);
            LocalDateTime ds = d.atStartOfDay(), de = d.plusDays(1).atStartOfDay();
            List<Map<String, Object>> segs = new ArrayList<Map<String, Object>>();
            long dayMin = 0;
            for (BabyLogDto l : sleeps) {
                LocalDateTime s = parse(l.getStartAt());
                LocalDateTime e = l.getEndAt() == null ? now : parse(l.getEndAt());
                LocalDateTime a = s.isAfter(ds) ? s : ds;
                LocalDateTime b = e.isBefore(de) ? e : de;
                long from = Duration.between(ds, a).toMinutes(), to = Duration.between(ds, b).toMinutes();
                if (to <= from) continue;
                dayMin += to - from;
                Map<String, Object> seg = new LinkedHashMap<String, Object>();
                seg.put("s", from);
                seg.put("e", to);
                seg.put("n", isNightStart(s));
                seg.put("o", l.getEndAt() == null);
                segs.add(seg);
            }
            if (dayMin > 0) { totalMin += dayMin; daysWithData++; }
            Map<String, Object> dm = new LinkedHashMap<String, Object>();
            dm.put("date", d.toString());
            dm.put("min", dayMin);
            dm.put("segs", segs);
            dayList.add(dm);
        }

        // 밤마다 가장 긴 밤잠의 취침/기상 시각 (그날 18시 기준 분으로 평균)
        Map<LocalDate, BabyLogDto> longest = new HashMap<LocalDate, BabyLogDto>();
        for (BabyLogDto l : sleeps) {
            if (l.getEndAt() == null) continue;
            LocalDateTime s = parse(l.getStartAt());
            if (!isNightStart(s)) continue;
            LocalDate night = s.getHour() < 6 ? s.toLocalDate().minusDays(1) : s.toLocalDate();
            if (night.isBefore(start.minusDays(1)) || night.isAfter(endDay)) continue;
            BabyLogDto cur = longest.get(night);
            if (cur == null || Duration.between(s, parse(l.getEndAt())).compareTo(Duration.between(parse(cur.getStartAt()), parse(cur.getEndAt()))) > 0) longest.put(night, l);
        }
        long bedSum = 0, wakeSum = 0, nightLenSum = 0;
        for (Map.Entry<LocalDate, BabyLogDto> en : longest.entrySet()) {
            LocalDateTime base = en.getKey().atTime(18, 0);
            LocalDateTime s = parse(en.getValue().getStartAt()), e = parse(en.getValue().getEndAt());
            bedSum += Duration.between(base, s).toMinutes();
            wakeSum += Duration.between(base, e).toMinutes();
            nightLenSum += Duration.between(s, e).toMinutes();
        }
        int nights = longest.size();
        int naps = 0;
        for (BabyLogDto l : sleeps) {
            LocalDateTime s = parse(l.getStartAt());
            if (!isNightStart(s) && !s.toLocalDate().isBefore(start) && !s.toLocalDate().isAfter(endDay)) naps++;
        }

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("days", dayList);
        out.put("nights", nights);
        if (nights > 0) {
            out.put("avgBed", clockFrom18(bedSum / nights));
            out.put("avgWake", clockFrom18(wakeSum / nights));
            out.put("avgBedMin", ((bedSum / nights) + 18 * 60) % (24 * 60));   // 그래프 기준선용 (0시 기준 분)
            out.put("avgNightMin", nightLenSum / nights);
        }
        out.put("avgNaps", daysWithData == 0 ? 0 : Math.round(naps * 10.0 / daysWithData) / 10.0);
        out.put("avgSleepMin", daysWithData == 0 ? 0 : totalMin / daysWithData);
        return out;
    }

    private static String clockFrom18(long minutesFrom18) {
        long m = ((minutesFrom18 + 18 * 60) % (24 * 60) + 24 * 60) % (24 * 60);
        return String.format("%02d:%02d", m / 60, m % 60);
    }

    // ===== 사용자 알림 규칙 =====

    /** 빨간색/검정색 변은 위험 신호라 알림에 경고를 덧붙인다 */
    private static String diaperWarn(String memo) {
        if (memo == null) return "";
        boolean red = memo.contains("빨간색"), black = memo.contains("검정색");
        if (!red && !black) return "";
        return " ⚠️ " + (red && black ? "빨간색·검정색" : red ? "빨간색" : "검정색") + " 변 - 확인이 필요해요";
    }

    private static final List<String> ALERT_TRIGGERS = Arrays.asList("FEED", "SLEEP_START", "WAKE", "DIAPER");
    /** 알림 시각이 지난 뒤 이 시간(분) 안에 확인된 경우만 발송 (서버가 잠깐 멈췄다 켜져도 오래된 알림이 쏟아지지 않게) */
    private static final long ALERT_LATE_MIN = 20;
    private static final int MAX_ALERTS = 20;

    public List<BabyAlertDto> alerts(int babyId) {
        return dao.getAlerts(babyId);
    }

    /** 알림 규칙 추가. 문제가 있으면 오류 메시지, 성공이면 null */
    public String addAlert(int babyId, String me, String trigger, int minutes, String label) {
        if (!ALERT_TRIGGERS.contains(trigger)) return "알림 종류를 확인해 주세요.";
        if (minutes < 5 || minutes > 720) return "시간은 5분 이상 12시간 이하로 선택해 주세요.";
        if (dao.countAlerts(babyId) >= MAX_ALERTS) return "알림은 최대 " + MAX_ALERTS + "개까지 만들 수 있어요.";
        String lb = stripEmoji(label).trim();
        if (lb.length() > 60) lb = lb.substring(0, 60);
        BabyAlertDto a = new BabyAlertDto();
        a.setBabyId(babyId);
        a.setTriggerType(trigger);
        a.setMinutes(minutes);
        a.setLabel(lb.isEmpty() ? null : lb);
        a.setCreatedBy(me);
        dao.insertAlert(a);
        return null;
    }

    public boolean setAlertEnabled(int alertId, int babyId, boolean on) {
        return dao.updateAlertEnabled(alertId, babyId, on ? "Y" : "N") > 0;
    }

    public boolean deleteAlert(int alertId, int babyId) {
        return dao.hideAlert(alertId, babyId) > 0;
    }

    private BabyLogDto alertEvent(BabyAlertDto a, Map<String, BabyLogDto> cache) {
        String key = a.getBabyId() + ":" + a.getTriggerType();
        if (cache.containsKey(key)) return cache.get(key);
        BabyLogDto ev;
        switch (a.getTriggerType()) {
            case "FEED": ev = dao.getLastFeed(a.getBabyId()); break;
            case "SLEEP_START": ev = dao.getOpenSleep(a.getBabyId()); break;                  // 아직 자는 중일 때만
            case "WAKE": ev = dao.getOpenSleep(a.getBabyId()) != null ? null : dao.getLastSleepEnd(a.getBabyId()); break;   // 깨어 있을 때만
            case "DIAPER": ev = dao.getLastOfType(a.getBabyId(), "DIAPER"); break;
            default: ev = null;
        }
        cache.put(key, ev);
        return ev;
    }

    /** 1분마다: 사용자가 만든 알림 규칙 중 시간이 된 것을 보호자들에게 발송. 발송한 건수 반환 */
    public int sendCustomAlerts() {
        int sent = 0;
        LocalDateTime now = now();
        Map<String, BabyLogDto> cache = new HashMap<String, BabyLogDto>();
        Map<Integer, List<BabyMemberDto>> memberCache = new HashMap<Integer, List<BabyMemberDto>>();
        Map<Integer, BabyDto> babyCache = new HashMap<Integer, BabyDto>();
        for (BabyAlertDto a : dao.getActiveAlerts()) {
            try {
                BabyLogDto ev = alertEvent(a, cache);
                if (ev == null) continue;
                boolean wake = "WAKE".equals(a.getTriggerType());
                LocalDateTime at = parse(wake ? ev.getEndAt() : ev.getStartAt());
                long elapsed = Duration.between(at, now).toMinutes();
                if (elapsed < a.getMinutes() || elapsed > a.getMinutes() + ALERT_LATE_MIN) continue;
                if (a.getLastEventId() != null && a.getLastEventId() == ev.getLogId()) continue;   // 이 기록에 대해 이미 알림
                dao.updateAlertEvent(a.getAlertId(), ev.getLogId());   // 먼저 기록해 중복 발송 방지

                String t = at.toLocalTime().toString();
                String text;
                switch (a.getTriggerType()) {
                    case "FEED": text = "마지막 수유 후 " + durationText(a.getMinutes()) + "이 지났어요 (" + t + (ev.getMl() != null ? ", " + trimNum(ev.getMl()) + "ml" : "") + ")"; break;
                    case "SLEEP_START": text = "잠든 지 " + durationText(a.getMinutes()) + "이 지났어요 (" + t + "부터)"; break;
                    case "WAKE": text = "깬 지 " + durationText(a.getMinutes()) + "이 지났어요 (" + t + "에 깼어요)"; break;
                    default: text = "마지막 기저귀 후 " + durationText(a.getMinutes()) + "이 지났어요 (" + t + ")"; break;
                }
                String body = (a.getLabel() == null || a.getLabel().isEmpty() ? "" : a.getLabel() + " · ") + text;

                BabyDto baby = babyCache.get(a.getBabyId());
                if (baby == null) { baby = dao.getBaby(a.getBabyId()); babyCache.put(a.getBabyId(), baby); }
                if (baby == null) continue;
                List<BabyMemberDto> members = memberCache.get(a.getBabyId());
                if (members == null) { members = dao.getMembers(a.getBabyId()); memberCache.put(a.getBabyId(), members); }
                for (BabyMemberDto m : members) {
                    if (!"Y".equals(m.getNotifyRemind())) continue;
                    pushService.sendToUserApp(m.getKakaoId(), APP, "BABY", "⏰ " + baby.getName(), body, "main", "icon/192.png",
                            "baby-alert-" + a.getAlertId());
                    sent++;
                }
            } catch (Exception e) {
                logger.warn("사용자 알림 처리 실패 alert={}", a.getAlertId(), e);
            }
        }
        return sent;
    }

    // ===== 유틸 =====

    static String durationText(long min) {
        if (min < 60) return min + "분";
        long h = min / 60, r = min % 60;
        return r == 0 ? h + "시간" : h + "시간 " + r + "분";
    }

    private static String growthText(BabyLogDto d) {
        List<String> p = new ArrayList<String>();
        if (d.getWeightKg() != null) p.add("체중 " + trimNum(d.getWeightKg()) + "kg");
        if (d.getHeightCm() != null) p.add("키 " + trimNum(d.getHeightCm()) + "cm");
        if (d.getHeadCm() != null) p.add("머리 " + trimNum(d.getHeadCm()) + "cm");
        return String.join(", ", p);
    }

    private static String sideText(String d) {
        return "L".equals(d) ? "왼쪽" : "R".equals(d) ? "오른쪽" : "양쪽";
    }

    private static String trimNum(Double v) {
        if (v == null) return "";
        return v == Math.floor(v) ? String.valueOf(v.longValue()) : String.valueOf(v);
    }

    /** DB 문자셋이 이모지(4바이트 문자)를 저장하지 못하므로 제거 */
    public static String stripEmoji(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (!Character.isSurrogate(ch)) b.append(ch);
        }
        return b.toString().trim();
    }

    public Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }
}
