package net.studyinbox.schedule;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class NoticeParser {
    static final String[] KINDS = {"考试", "作业", "上课", "其他"};

    static final class Item {
        String title = "", date = "", time = "", place = "", source = "";
        boolean relative, check, explicitDate;
        int kind = 3, teachingWeek, teachingDay;
    }

    private static final String NUM = "[0-9零〇一二两三四五六七八九十]{1,4}";
    private static final String WEEKDAY = "[一二三四五六七日天1-7]";
    private static final Pattern DATE = Pattern.compile(
        "(?:(\\d{4})\\s*[年./-]\\s*)?(" + NUM + ")\\s*月\\s*(" + NUM + ")\\s*[日号]|" +
        "(?:(\\d{4})[-/.])?(\\d{1,2})[-/.](\\d{1,2})(?![\\d:])|" +
        "(上周|下周|本周|这周|今天|今晚|明天|明晚|后天|周|星期|礼拜)(" + WEEKDAY + ")?|" +
        "(?<!\\d)第?\\s*(" + NUM + ")\\s*(?:教学)?周" +
        "(?:\\s*的?\\s*\\(?\\s*(?:(?:周|星期|礼拜)\\s*)?(" + WEEKDAY + ")(?![\\d:点时])\\s*\\)?)?");
    private static final Pattern CLOCK = Pattern.compile(
        "(凌晨|早上|上午|中午|下午|晚上|晚|早)?\\s*(?<![0-9第])([0-9]{1,2}|[零〇一二两三四五六七八九十]{1,3})" +
        "\\s*(?::\\s*(\\d{2})(?!\\d)|[点时](?:\\s*(半|一刻|三刻|" + NUM + "\\s*分?))?)");
    private static final Pattern WHERE = Pattern.compile(
        "(?:地点\\s*(?:是|在|为|改到|改成|[:：])?\\s*|在|教室\\s*(?:改到|改成|调整为|换到|[:：])\\s*|" +
        "(?:改到|改成|换到)\\s*)([^，。；、！？\\n]{1,27})");
    private static final Pattern ROOM = Pattern.compile(
        "([A-Za-z0-9\\p{IsHan}]{0,12}?(?:教学楼|实验楼|教室|教[一二三四五六七八九\\d]|楼)\\s*[A-Za-z]?\\d{2,5}[A-Za-z]?|" +
        "[A-Za-z]?\\d{3,5}(?:室|教室|机房)|(?:腾讯会议|学习通|雨课堂|QQ群|微信群))");
    private static final Pattern CORRECTION = Pattern.compile("原定|改到|改成|改为|延期|提前到|调整|换到|以.+为准");
    private static final Pattern REVISION_TARGET = Pattern.compile(
        "现(?:已)?(?:改[到为成]|调整为|延期至|提前到)|改[到为成]|调整[为至到]|换到|(?:延期|延后|提前)[至到]|延至|最终(?:定[在于]|时间[是为])|以(?=.{0,20}(?:周[一二三四五六日天]|\\d{1,2}月|\\d{1,2}:\\d{2}).{0,20}为准)");
    private static final Pattern PREVIOUS_PLAN = Pattern.compile(
        "原定|原先定|原计划|原本(?:计划|定[在于]?)|之前(?:定[在于]?|安排[在于]?)|此前(?:定[在于]?|安排[在于]?)");
    private static final Pattern PREVIOUS_CONTEXT = Pattern.compile(
        "^(?:我|我们|老师|群里|课代表)?\\s*(?:昨天|前天|上周|上次|之前|刚才).{0,34}(?:说过|提过|发过|讨论过|讲过|已经发|就发过|已经讲|就说过)");
    private static final Pattern PRELIMINARY = Pattern.compile(
        "暂定|暂拟|可能(?:是|在|改|会|安排|要|定)|待(?:最终)?(?:定|确认)|时间未定|时间还没定|以(?:后续|正式|学校)通知为准|先别按|先不要按|^(?:并)?不是|还没确定|另行通知");
    private static final Pattern OPENING = Pattern.compile(
        "(?:开放|开始)(?:提交|上传|填写|答题|报名)|(?:作业|任务|系统|通道|入口).{0,16}(?:开放|发布|开启)|(?:发布|布置)(?:这次|本次|第.{1,5})?作业|(?:可以|就能)(?:开始)?(?:提交|上传|报名)");
    private static final Pattern DEADLINE = Pattern.compile(
        "截止|截至|最后期限|最晚|最迟|收齐|关闭(?:提交|上传|入口|通道)|(?:前|之前|以前)(?:完成|交|发给|上交|提交|上传)|(?:交|上交|提交|上传).{0,25}(?:前|之前|以前)(?:$|交|完成)");
    private static final Pattern CHECK_IN = Pattern.compile(
        "签到|候场|到场|到考场|进入考场|进考场|入场|进场|提前.{0,9}到");
    private static final Pattern OFFICIAL_START = Pattern.compile("开考|正式开始|正式上课|开始考试");
    private static final Pattern REPLY_REQUEST = Pattern.compile(
        "(?:在群里|群内|私聊|私信|看到|看见|看完|收到).{0,16}(?:回复|回个|回一下)|(?:回复|回个|回一下)(?:[「『“\"']?收到|[「『“\"']?1\\b)");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    static List<Item> parse(String source, LocalDate today, LocalDate firstMonday) {
        List<Item> results = new ArrayList<>();
        Item item = null;
        String normalized = Normalizer.normalize(source, Normalizer.Form.NFKC).strip();
        for (String piece : normalized.split("[\\r\\n。；;！？!?，,]+")) {
            String line = piece.strip();
            if (line.isEmpty() || contextOnly(line)) continue;
            int kind = classify(line);
            Matcher revision = REVISION_TARGET.matcher(line);
            boolean revised = revision.find();
            String timing = revised ? line.substring(revision.end()) : line;
            boolean correction = revised || CORRECTION.matcher(line).find();
            boolean previous = !revised && PREVIOUS_PLAN.matcher(line).find();
            boolean uncertain = PRELIMINARY.matcher(timing).find();
            boolean deadline = DEADLINE.matcher(timing).find();
            boolean opening = !deadline && OPENING.matcher(timing).find();
            Matcher checkIn = CHECK_IN.matcher(timing);
            boolean hasCheckIn = checkIn.find();
            boolean arrival = hasCheckIn && !OFFICIAL_START.matcher(timing).find();
            if ((opening || arrival) && kind == 3 && item == null) continue;
            String label = kind == 3 ? "" : title(line, kind);
            boolean separate = line.startsWith("另外") || line.startsWith("另")
                || line.matches("^\\s*\\d+[、.)].+");
            boolean anotherDatedItem = item != null && !opening && !arrival && !item.date.isEmpty() && kind != 3
                && label.length() > KINDS[kind].length() && !label.equals(item.title)
                && DATE.matcher(timing).find();
            if (item == null || (kind != 3 && !correction && !arrival
                && ((item.kind != 3 && item.kind != kind) || (separate && !item.title.isEmpty()) || anotherDatedItem))) {
                item = new Item();
                results.add(item);
            }
            if (kind != 3 && !arrival && (item.kind == 3 || !correction)) item.kind = kind;
            if (item.title.isEmpty() && kind != 3 && !arrival) item.title = label;
            if (line.contains("取消") || uncertain || previous || (correction && item.date.isEmpty())) item.check = true;
            if (!previous && !uncertain && !opening && !arrival) {
                extractDate(timing, item, today, firstMonday, correction);
                String clockText = timing;
                if (hasCheckIn && OFFICIAL_START.matcher(timing.substring(checkIn.end())).find()
                        && CLOCK.matcher(timing.substring(checkIn.end())).find()) {
                    clockText = timing.substring(checkIn.end());
                }
                extractTime(clockText, item, correction);
            }
            if (!previous && !uncertain) extractPlace(revised ? line.substring(revision.start()) : line, item);
            item.source += (item.source.isEmpty() ? "" : "\n") + line;
        }
        for (Item result : results) {
            if (result.title.isBlank()) {
                result.title = result.kind == 3 ? brief(result.source.split("\n", 2)[0]) : KINDS[result.kind];
            }
            if (result.title.isBlank()) result.title = "待整理事项";
        }
        return results;
    }

    private static boolean contextOnly(String line) {
        return line.matches("(?i)^(?:@?所有人|@?全体成员|各位(?:同学)?(?:好)?|同学们(?:大家)?(?:好|请注意)?"
                + "|大家(?:好|辛苦了|请注意)?|通知|请注意|温馨提示|提醒一下|另外|另"
                + "|收到(?:请回复|的请回复)?|好的|谢谢(?:大家)?(?:配合|理解|支持)?|感谢(?:大家)?(?:配合|理解|支持)?"
                + "|请互相转告|相互转告|麻烦(?:大家)?(?:互相)?转告(?:一下)?|嗯+|ok|[\\p{P}\\p{S}]+)[:：]*$")
            || (PREVIOUS_CONTEXT.matcher(line).find() && !REVISION_TARGET.matcher(line).find())
            || (REPLY_REQUEST.matcher(line).find() && classify(line) == 3);
    }

    private static int classify(String line) {
        if (line.matches(".*(补课|调课|停课|上课|补上|补.{1,12}课|补[\\p{IsHan}A-Za-z]{1,10}(?:[，,\\s]|$)).*")) return 2;
        if (line.matches(".*(考试|测验|考核|开考|考场|期末考|补考|期中考|监考).*")) return 0;
        if (line.matches(".*(作业|习题(?!册)|实验报告|上交|提交|截止|交学习通|交报告).*")) return 1;
        return 3;
    }

    private static String title(String line, int kind) {
        String clean = line.replaceFirst("^\\d+[、.)]\\s*", "")
            .replaceFirst("^(?:(?:另外|另|通知|请注意|请大家注意|再强调一下|再提醒一下|提醒一下|麻烦大家|请同学们|请大家|原定|原计划|本次)\\s*[:：、]*)+", "");
        Matcher date = DATE.matcher(clean);
        Matcher clock = CLOCK.matcher(clean);
        int stop = clean.length();
        if (date.find()) stop = Math.min(stop, date.start());
        if (clock.find()) stop = Math.min(stop, clock.start());
        String beginning = brief(clean.substring(0, stop).replaceFirst("(?:的)?(?:安排|定于|将于|改到|改为|调整到|调整为|在|时间|请在|需要在|将|的截止时间)\\s*[:：]?\\s*$", ""));
        if (beginning.length() >= 2 && classify(beginning) == kind) return beginning;
        Matcher activity = Pattern.compile("补课|补[\\p{IsHan}A-Za-z]{1,10}|上课|考试|测验|(?:第.{1,4}[章次]的?)?作业|习题").matcher(clean);
        if (activity.find()) return brief(activity.group());
        return KINDS[kind];
    }

    private static String brief(String line) {
        String part = line.split("[,，。；;]", 2)[0].strip();
        return part.length() <= 34 ? part : part.substring(0, 34);
    }

    private static void extractDate(String line, Item item, LocalDate today, LocalDate firstMonday, boolean correction) {
        Matcher match = DATE.matcher(line);
        boolean foundExplicit = false;
        while (match.find()) {
            try {
                if (match.group(9) != null) {
                    int week = num(match.group(9));
                    if (week < 1 || week > 53) {
                        item.check = true;
                        continue;
                    }
                    int day = weekday(match.group(10));
                    if (item.teachingWeek != 0 && (item.teachingWeek != week
                            || (item.teachingDay != 0 && day != 0 && item.teachingDay != day)) && !correction) {
                        item.check = true;
                    }
                    if (item.teachingWeek != week || day != 0) item.teachingDay = day;
                    item.teachingWeek = week;
                    applyTeachingDate(item, firstMonday, foundExplicit || (item.explicitDate && !correction));
                    continue;
                }
                LocalDate date;
                boolean relative = match.group(7) != null;
                if (!relative) {
                    int first = match.group(2) != null ? 1 : 4;
                    String year = match.group(first);
                    if (first == 4 && year == null && line.substring(0, match.start()).stripTrailing()
                            .matches(".*(?:习题|题目|练习|第)$")) continue;
                    date = LocalDate.of(year == null ? today.getYear() : Integer.parseInt(year),
                        num(match.group(first + 1)), num(match.group(first + 2)));
                    if (year == null && date.isBefore(today.minusMonths(6))) date = date.plusYears(1);
                } else {
                    String prefix = match.group(7);
                    String day = match.group(8);
                    if (prefix.equals("今天") || prefix.equals("今晚")) date = today;
                    else if (prefix.equals("明天") || prefix.equals("明晚")) date = today.plusDays(1);
                    else if (prefix.equals("后天")) date = today.plusDays(2);
                    else {
                        if (day == null) continue;
                        int weekday = weekday(day);
                        boolean plainWeekday = prefix.equals("周") || prefix.equals("星期") || prefix.equals("礼拜");
                        if (plainWeekday && item.teachingWeek != 0) {
                            if (item.teachingDay != 0 && item.teachingDay != weekday && !correction) item.check = true;
                            item.teachingDay = weekday;
                            applyTeachingDate(item, firstMonday, foundExplicit || (item.explicitDate && !correction));
                            continue;
                        }
                        int delta = weekday - today.getDayOfWeek().getValue();
                        if (prefix.equals("下周")) delta += 7;
                        else if (prefix.equals("上周")) delta -= 7;
                        else if (plainWeekday && delta < 0) delta += 7;
                        date = today.plusDays(delta);
                    }
                }
                if (relative && foundExplicit) {
                    LocalDate explicit = LocalDate.parse(item.date);
                    if (explicit.getDayOfWeek() != date.getDayOfWeek()) item.check = true;
                    continue;
                }
                if (!item.date.isEmpty() && !item.date.equals(date.toString())
                    && !correction) item.check = true;
                item.date = date.toString();
                item.relative = relative;
                foundExplicit = !relative;
                item.explicitDate = !relative;
                if (correction) {
                    item.teachingWeek = 0;
                    item.teachingDay = 0;
                }
            } catch (DateTimeException | NumberFormatException ignored) {
                item.check = true;
            }
        }
    }

    private static int weekday(String day) {
        if (day == null) return 0;
        return day.equals("日") || day.equals("天") ? 7 : num(day);
    }

    private static void applyTeachingDate(Item item, LocalDate firstMonday, boolean foundExplicit) {
        LocalDate calculated = firstMonday == null || item.teachingDay == 0 ? null
            : firstMonday.plusWeeks(item.teachingWeek - 1L).plusDays(item.teachingDay - 1L);
        if (foundExplicit) {
            if (calculated != null && !item.date.equals(calculated.toString())) item.check = true;
            return;
        }
        item.date = calculated == null ? "" : calculated.toString();
        item.relative = false;
        item.explicitDate = false;
    }

    private static void extractTime(String line, Item item, boolean correction) {
        Matcher match = CLOCK.matcher(line);
        String selected = "";
        int end = -1;
        boolean deadline = item.kind == 1;
        while (match.find()) {
            if (match.group().strip().equals("一点") && (line.substring(0, match.start()).endsWith("有")
                    || line.substring(match.end()).stripLeading().matches("^(?:要注意|需要注意|小事|要求|想法|建议|问题|也不).*"))) continue;
            if (end >= 0 && !correction && !deadline) {
                String between = line.substring(end, match.start()).strip();
                if (!between.matches("[-~至到—–]")) item.check = true;
                break;
            }
            int hour = num(match.group(2));
            String part = match.group(1);
            if (part == null && line.substring(0, match.start()).endsWith("晚")) part = "晚";
            if (part != null && hour < 12
                    && (part.equals("下午") || part.equals("晚上") || part.equals("晚") || (part.equals("中午") && hour < 5))) {
                hour += 12;
            }
            if ("凌晨".equals(part) && hour == 12) hour = 0;
            String minute = match.group(3) != null ? match.group(3) : match.group(4);
            int value = minute == null ? 0 : switch (minute) {
                case "半" -> 30;
                case "一刻" -> 15;
                case "三刻" -> 45;
                default -> num(minute.replace("分", "").strip());
            };
            if (hour == 24 && value == 0) {
                item.check = true;
                continue;
            }
            try {
                selected = LocalTime.of(hour, value).format(TIME_FORMAT);
                end = match.end();
            } catch (DateTimeException ignored) {
                item.check = true;
            }
        }
        if (selected.isEmpty()) return;
        if (!item.time.isEmpty() && !item.time.equals(selected) && !correction) item.check = true;
        item.time = selected;
    }

    private static void extractPlace(String line, Item item) {
        Matcher location = WHERE.matcher(line);
        while (location.find()) {
            String candidate = location.group(1).strip();
            if (candidate.matches(".*(?:号楼|教[一二三四五六七八九\\d]|机房|教学楼|报告厅|实验楼|体育馆|图书馆|室|楼|馆|平台|学习通|会议).*")
                || candidate.matches("[A-Za-z]?\\d{3,5}[A-Za-z]?")) {
                Matcher known = ROOM.matcher(candidate);
                item.place = known.lookingAt() ? known.group()
                    : candidate.replaceFirst("\\s*(?:集合|上课|考试|提交|教室内|开考).*$", "").strip();
            }
        }
        if (item.place.isEmpty()) {
            Matcher room = ROOM.matcher(line);
            if (room.find()) item.place = room.group();
        }
    }

    private static int num(String value) {
        if (value.matches("\\d+")) {
            try { return Integer.parseInt(value); } catch (NumberFormatException ignored) { return -1; }
        }
        int tens = value.indexOf('十');
        if (tens >= 0) {
            int before = tens == 0 ? 1 : digit(value.charAt(0));
            int after = tens + 1 == value.length() ? 0 : digit(value.charAt(tens + 1));
            return before * 10 + after;
        }
        int result = 0;
        for (int i = 0; i < value.length(); i++) result = result * 10 + digit(value.charAt(i));
        return result;
    }

    private static int digit(char value) {
        if (value == '〇') return 0;
        if (value == '两') return 2;
        return "零一二三四五六七八九".indexOf(value);
    }

    private NoticeParser() { }
}
