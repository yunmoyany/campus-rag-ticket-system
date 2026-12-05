package com.campus.qa.controller;

import com.campus.qa.auth.AdminOnly;
import com.campus.qa.common.ApiException;
import com.campus.qa.common.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/admin/statistics")
@AdminOnly
@RequiredArgsConstructor
public class StatisticsController {
    private final JdbcTemplate db;

    /**
     * 问题文本关键词分类规则，按数组顺序生效（先匹配者优先），与前端图表口径保持一致。
     * 每个元素形如 {类别名, 关键词1, 关键词2, ...}。
     */
    private static final String[][] QUESTION_TOPICS = {
        {"校园卡", "校园卡", "一卡通"},
        {"教务", "课程", "选课", "考试", "教务"},
        {"后勤", "宿舍", "维修", "后勤"},
        {"图书馆", "图书", "借阅"},
        {"学生资助", "奖学金", "助学金", "奖助"}
    };
    private static final String OTHER_TOPIC = "其他";
    private static final List<String> HOT_TERMS = List.of("校园卡", "一卡通", "选课", "考试", "课程", "教务", "宿舍", "维修", "图书馆", "借阅", "奖学金", "助学金");

    @GetMapping
    public Result<?> overview(@RequestParam(defaultValue = "7") int days) {
        if (days != 7 && days != 30) throw new ApiException(400, "统计周期仅支持7天或30天");
        LocalDate today = LocalDate.now(), start = today.minusDays(days - 1), end = today.plusDays(1);
        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("questions", count("SELECT COUNT(*) FROM chat_message WHERE role='user'"));
        totals.put("tickets", count("SELECT COUNT(*) FROM ticket"));
        totals.put("pending", count("SELECT COUNT(*) FROM ticket WHERE status IN ('PENDING','PROCESSING')"));
        totals.put("documents", count("SELECT COUNT(*) FROM kb_document WHERE status='READY'"));
        List<Map<String, Object>> status = db.query("SELECT status, COUNT(*) FROM ticket GROUP BY status ORDER BY status", (rs, n) -> Map.of("name", rs.getString(1), "count", rs.getLong(2)));
        List<Map<String, Object>> categories = db.query("SELECT COALESCE(NULLIF(TRIM(category), ''), '未分类'), COUNT(*) AS cnt FROM ticket GROUP BY COALESCE(NULLIF(TRIM(category), ''), '未分类') ORDER BY cnt DESC", (rs, n) -> Map.of("name", rs.getString(1), "count", rs.getLong(2)));
        // Historical questions have no stored category. Assign one deterministic keyword category per message.
        String questionType = "CASE " +
            "WHEN content LIKE '%校园卡%' OR content LIKE '%一卡通%' THEN '校园卡' " +
            "WHEN content LIKE '%课程%' OR content LIKE '%选课%' OR content LIKE '%考试%' OR content LIKE '%教务%' THEN '教务' " +
            "WHEN content LIKE '%宿舍%' OR content LIKE '%维修%' OR content LIKE '%后勤%' THEN '后勤' " +
            "WHEN content LIKE '%图书%' OR content LIKE '%借阅%' THEN '图书馆' " +
            "WHEN content LIKE '%奖学金%' OR content LIKE '%助学金%' OR content LIKE '%奖助%' THEN '学生资助' " +
            "ELSE '其他' END";
        List<Map<String, Object>> questionCategories = db.query("SELECT question_type, COUNT(*) AS cnt FROM (SELECT " + questionType + " AS question_type FROM chat_message WHERE role='user') classified GROUP BY question_type ORDER BY cnt DESC, question_type", (rs, n) -> Map.of("name", rs.getString(1), "count", rs.getLong(2)));
        List<Map<String, Object>> feedback = db.query("SELECT feedback, COUNT(*) FROM chat_message WHERE role='assistant' AND feedback IN (-1,1) GROUP BY feedback ORDER BY feedback", (rs, n) -> Map.of("value", rs.getInt(1), "count", rs.getLong(2)));
        Map<LocalDate, Long> questions = daily("SELECT DATE(create_time), COUNT(*) FROM chat_message WHERE role='user' AND create_time >= ? AND create_time < ? GROUP BY DATE(create_time)", start, end);
        Map<LocalDate, Long> tickets = daily("SELECT DATE(create_time), COUNT(*) FROM ticket WHERE create_time >= ? AND create_time < ? GROUP BY DATE(create_time)", start, end);
        List<Map<String, Object>> trend = new ArrayList<>();
        for (LocalDate day = start; day.isBefore(end); day = day.plusDays(1))
            trend.add(Map.of("date", day.toString(), "questions", questions.getOrDefault(day, 0L), "tickets", tickets.getOrDefault(day, 0L)));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("totals", totals);
        body.put("status", status);
        body.put("categories", categories);
        body.put("questionCategories", questionCategories);
        body.put("feedback", feedback);
        body.put("trend", trend);
        body.put("insights", insights());
        body.put("hotTerms", hotTerms());
        body.put("resolutionTime", resolutionTime());
        body.put("scoreBuckets", scoreBuckets());
        body.put("threshold", scoreThreshold());
        body.put("rating", ratingStats());
        body.put("latency", latency());
        body.put("blindSpots", blindSpots());
        return Result.ok(body);
    }

    /** 知识盲区：聚合转人工（AI_FALLBACK）与低于检索阈值的未覆盖问题，便于定位待补资料。 */
    private List<Map<String, Object>> blindSpots() {
        double threshold = scoreThreshold();
        record Acc(String question, int count, int pendingCount, String lastTime, String source) {}
        Map<String, Acc> grouped = new LinkedHashMap<>();

        db.query("SELECT title, status, create_time FROM ticket WHERE source = 'AI_FALLBACK' ORDER BY create_time DESC LIMIT 100", rs -> {
            String title = rs.getString(1);
            if (title == null || title.isBlank()) return;
            String key = title.trim();
            String status = rs.getString(2);
            boolean isPending = "PENDING".equals(status) || "PROCESSING".equals(status);
            String time = rs.getTimestamp(3) == null ? "" : rs.getTimestamp(3).toLocalDateTime().toString().substring(0, 10);
            Acc prev = grouped.get(key);
            if (prev == null) {
                grouped.put(key, new Acc(key, 1, isPending ? 1 : 0, time, "转人工工单"));
            } else {
                grouped.put(key, new Acc(key, prev.count() + 1, prev.pendingCount() + (isPending ? 1 : 0),
                    prev.lastTime().isEmpty() ? time : prev.lastTime(), prev.source()));
            }
        });

        db.query(
            "SELECT u.content, u.create_time FROM chat_message u " +
            "JOIN chat_message a ON a.session_id = u.session_id AND a.role = 'assistant' " +
            "AND a.id = (SELECT MIN(a2.id) FROM chat_message a2 WHERE a2.session_id = u.session_id AND a2.role = 'assistant' AND a2.id > u.id) " +
            "WHERE u.role = 'user' AND a.retrieve_score IS NOT NULL AND a.retrieve_score < ? " +
            "ORDER BY u.create_time DESC LIMIT 60",
            rs -> {
                String content = rs.getString(1);
                if (content == null || content.isBlank()) return;
                String key = content.trim();
                if (key.length() > 80) key = key.substring(0, 80) + "…";
                String time = rs.getTimestamp(2) == null ? "" : rs.getTimestamp(2).toLocalDateTime().toString().substring(0, 10);
                Acc prev = grouped.get(key);
                if (prev == null) {
                    grouped.put(key, new Acc(key, 1, 0, time, "低置信度问答"));
                } else {
                    grouped.put(key, new Acc(key, prev.count() + 1, prev.pendingCount(),
                        prev.lastTime().isEmpty() ? time : prev.lastTime(), prev.source()));
                }
            },
            threshold
        );

        return grouped.values().stream()
            .sorted(Comparator.comparingInt(Acc::pendingCount).reversed()
                .thenComparing(Comparator.comparingInt(Acc::count).reversed()))
            .limit(8)
            .map(a -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("question", a.question());
                m.put("count", a.count());
                m.put("pendingCount", a.pendingCount());
                m.put("lastTime", a.lastTime());
                m.put("source", a.source());
                return m;
            })
            .toList();
    }

    /** 固定词表聚合，不返回用户输入，避免向统计页面暴露个人问题。 */
    private List<Map<String, Object>> hotTerms() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (String term : HOT_TERMS) {
            Long matches = db.queryForObject("SELECT COUNT(*) FROM chat_message WHERE role='user' AND content LIKE ?", Long.class, "%" + term + "%");
            if (matches != null && matches >= 2) result.add(Map.of("name", term, "count", matches));
        }
        result.sort(Comparator.<Map<String, Object>>comparingLong(row -> ((Number) row.get("count")).longValue()).reversed()
            .thenComparing(row -> (String) row.get("name")));
        return result.stream().limit(10).toList();
    }

    /** 已解决或关闭工单，从创建到解决的自然时长；缺失或倒序时间不计入。 */
    private Map<String, Object> resolutionTime() {
        long[] buckets = new long[5];
        long[] totalSeconds = {0}, count = {0};
        db.query("SELECT create_time, finish_time FROM ticket WHERE status IN ('RESOLVED','CLOSED') AND create_time IS NOT NULL AND finish_time IS NOT NULL", rs -> {
            LocalDateTime created = rs.getTimestamp(1).toLocalDateTime();
            LocalDateTime finished = rs.getTimestamp(2).toLocalDateTime();
            long seconds = Duration.between(created, finished).getSeconds();
            if (seconds < 0) return;
            count[0]++;
            totalSeconds[0] += seconds;
            buckets[seconds < 3600 ? 0 : seconds < 10800 ? 1 : seconds < 28800 ? 2 : seconds < 86400 ? 3 : 4]++;
        });
        List<Map<String, Object>> distribution = List.of(
            Map.of("name", "不足1小时", "count", buckets[0]), Map.of("name", "1至3小时", "count", buckets[1]),
            Map.of("name", "3至8小时", "count", buckets[2]), Map.of("name", "8至24小时", "count", buckets[3]),
            Map.of("name", "24小时及以上", "count", buckets[4]));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sampleCount", count[0]);
        result.put("averageHours", count[0] == 0 ? null : BigDecimal.valueOf((double) totalSeconds[0] / count[0] / 3600).setScale(1, RoundingMode.HALF_UP).doubleValue());
        result.put("distribution", distribution);
        return result;
    }

    /**
     * 统计页「口碑洞察」三张图的数据源：类别正评率排名、类别正/差评构成、服务效能六维雷达。
     * 全部由现存表实时计算，不落新表、不写死样例。
     */
    private Map<String, Object> insights() {
        // 每个会话的第一条用户提问决定该会话的问题类别，再按类别汇总助手回答的反馈
        Map<Long, String> firstQuestion = new HashMap<>();
        db.query("SELECT session_id, content FROM chat_message WHERE role='user' AND id IN " +
                "(SELECT MIN(id) FROM chat_message WHERE role='user' GROUP BY session_id)",
            rs -> { firstQuestion.put(rs.getLong(1), rs.getString(2)); });
        Map<Long, long[]> feedbackBySession = new HashMap<>();
        db.query("SELECT session_id, " +
                "SUM(CASE WHEN feedback=1 THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN feedback=-1 THEN 1 ELSE 0 END) " +
                "FROM chat_message WHERE role='assistant' AND feedback IN (-1,1) GROUP BY session_id",
            rs -> { feedbackBySession.put(rs.getLong(1), new long[]{rs.getLong(2), rs.getLong(3)}); });

        Map<String, long[]> topicCounts = new LinkedHashMap<>();
        for (String[] rule : QUESTION_TOPICS) topicCounts.put(rule[0], new long[2]);
        topicCounts.put(OTHER_TOPIC, new long[2]);
        long positiveTotal = 0, negativeTotal = 0;
        for (Map.Entry<Long, String> entry : firstQuestion.entrySet()) {
            long[] votes = feedbackBySession.get(entry.getKey());
            if (votes == null) continue;
            long[] bucket = topicCounts.computeIfAbsent(classify(entry.getValue()), k -> new long[2]);
            bucket[0] += votes[0];
            bucket[1] += votes[1];
            positiveTotal += votes[0];
            negativeTotal += votes[1];
        }
        List<Map<String, Object>> topics = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : topicCounts.entrySet()) {
            long pos = entry.getValue()[0], neg = entry.getValue()[1], total = pos + neg;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", entry.getKey());
            row.put("positive", pos);
            row.put("negative", neg);
            row.put("total", total);
            row.put("rate", percent(pos, total));
            topics.add(row);
        }
        // 正评率降序，同率按评价量降序，无评价的类别沉底
        topics.sort((a, b) -> {
            int byRate = Double.compare((Double) b.get("rate"), (Double) a.get("rate"));
            if (byRate != 0) return byRate;
            return Long.compare((Long) b.get("total"), (Long) a.get("total"));
        });

        long ticketsTotal = count("SELECT COUNT(*) FROM ticket");
        long ticketsResolved = count("SELECT COUNT(*) FROM ticket WHERE status IN ('RESOLVED','CLOSED')");
        long ticketsAssigned = count("SELECT COUNT(*) FROM ticket WHERE assign_time IS NOT NULL");
        long assistants = count("SELECT COUNT(*) FROM chat_message WHERE role='assistant'");
        long cited = count("SELECT COUNT(*) FROM chat_message WHERE role='assistant' AND references_json IS NOT NULL AND TRIM(references_json) NOT IN ('', '[]', 'null')");
        long docsTotal = count("SELECT COUNT(*) FROM kb_document");
        long docsReady = count("SELECT COUNT(*) FROM kb_document WHERE status='READY'");
        long evalTotal = count("SELECT COUNT(*) FROM qa_eval_log");
        long evalHit = count("SELECT COUNT(*) FROM qa_eval_log WHERE hit_rank > 0");

        List<Map<String, Object>> dimensions = new ArrayList<>();
        dimensions.add(dimension("回答有用率", percent(positiveTotal, positiveTotal + negativeTotal), "已评价助手回答中「有用」的占比"));
        dimensions.add(dimension("引用覆盖率", percent(cited, assistants), "带出处引用的助手回答占比"));
        dimensions.add(dimension("检索命中率", evalTotal == 0 ? 0d : percent(evalHit, evalTotal), evalTotal == 0 ? "尚无问答评估记录" : "评估集中命中期望分块的比例"));
        dimensions.add(dimension("工单解决率", percent(ticketsResolved, ticketsTotal), "已解决或已关闭工单占比"));
        dimensions.add(dimension("工单受理率", percent(ticketsAssigned, ticketsTotal), "已指派受理的工单占比"));
        dimensions.add(dimension("资料就绪率", percent(docsReady, docsTotal), "状态为 READY 的知识库文档占比"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("topics", topics);
        result.put("dimensions", dimensions);
        result.put("feedbackTotal", positiveTotal + negativeTotal);
        return result;
    }

    private static String classify(String text) {
        if (text == null || text.isEmpty()) return OTHER_TOPIC;
        for (String[] rule : QUESTION_TOPICS)
            for (int i = 1; i < rule.length; i++)
                if (text.contains(rule[i])) return rule[0];
        return OTHER_TOPIC;
    }

    private static Map<String, Object> dimension(String name, double value, String note) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("value", value);
        row.put("note", note);
        return row;
    }

    /** 百分比，保留一位小数；分母为 0 时返回 0。 */
    private static double percent(long part, long whole) {
        if (whole <= 0) return 0d;
        return BigDecimal.valueOf(part * 100d / whole).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private long count(String sql) { return db.queryForObject(sql, Long.class); }
    private Map<LocalDate, Long> daily(String sql, LocalDate start, LocalDate end) {
        Map<LocalDate, Long> result = new HashMap<>();
        db.query(sql, rs -> { result.put(rs.getDate(1).toLocalDate(), rs.getLong(2)); }, start.atStartOfDay(), end.atStartOfDay());
        return result;
    }

    /**
     * 检索置信度分布：按 0.2 一档统计自动回答的检索得分。
     * 用于说明「置信度阈值」不是拍脑袋定的——低于阈值的比例决定转人工率。
     */
    private List<Map<String, Object>> scoreBuckets() {
        String[] names = {"0.0-0.2", "0.2-0.4", "0.4-0.6", "0.6-0.8", "0.8-1.0"};
        long[] counts = new long[5];
        db.query("SELECT retrieve_score FROM chat_message WHERE role='assistant' AND retrieve_score IS NOT NULL", rs -> {
            double score = rs.getDouble(1);
            int idx = score < 0.2 ? 0 : score < 0.4 ? 1 : score < 0.6 ? 2 : score < 0.8 ? 3 : 4;
            counts[idx]++;
        });
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = 0; i < names.length; i++) result.add(Map.of("name", names[i], "count", counts[i]));
        return result;
    }

    /** 工单解决后的学生评价：星级分布 + 平均分 + 评价率，这是服务质量唯一的一手数据。 */
    private Map<String, Object> ratingStats() {
        long[] dist = new long[5];
        db.query("SELECT rating, COUNT(*) AS c FROM ticket WHERE rating IS NOT NULL GROUP BY rating", rs -> {
            int star = rs.getInt("rating");
            if (star >= 1 && star <= 5) dist[star - 1] = rs.getLong("c");
        });
        Double avg = db.queryForObject("SELECT AVG(rating) FROM ticket WHERE rating IS NOT NULL", Double.class);
        Long rated = db.queryForObject("SELECT COUNT(*) FROM ticket WHERE rating IS NOT NULL", Long.class);
        Long solved = db.queryForObject("SELECT COUNT(*) FROM ticket WHERE status IN ('RESOLVED','CLOSED')", Long.class);
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 1; i <= 5; i++) list.add(Map.of("star", i, "count", dist[i - 1]));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("buckets", list);
        result.put("average", avg == null ? 0 : BigDecimal.valueOf(avg).setScale(2, RoundingMode.HALF_UP).doubleValue());
        result.put("rated", rated == null ? 0 : rated);
        result.put("solved", solved == null ? 0 : solved);
        return result;
    }

    /** 当前生效的检索置信度阈值，前端据此标注阈值线，避免图上数字与配置脱节。 */
    private double scoreThreshold() {
        try {
            Double v = db.queryForObject("SELECT score_threshold FROM kb_knowledge_base ORDER BY id LIMIT 1", Double.class);
            return v == null ? 0.55 : v;
        } catch (Exception e) {
            return 0.55;
        }
    }

    /** 响应时延：分桶计数 + 分位数，用来说明检索链路是否可接受。 */
    private Map<String, Object> latency() {
        List<Integer> values = db.queryForList(
            "SELECT latency_ms FROM chat_message WHERE role='assistant' AND latency_ms IS NOT NULL", Integer.class);
        Collections.sort(values);
        int n = values.size();
        long p50 = n == 0 ? 0 : values.get((int) Math.floor((n - 1) * 0.5));
        long p90 = n == 0 ? 0 : values.get((int) Math.floor((n - 1) * 0.9));
        long avg = n == 0 ? 0 : Math.round(values.stream().mapToInt(Integer::intValue).average().orElse(0));
        String[] names = {"< 800ms", "800-1500ms", "1500-2500ms", "≥ 2500ms"};
        long[] counts = new long[4];
        for (int v : values) {
            int idx = v < 800 ? 0 : v < 1500 ? 1 : v < 2500 ? 2 : 3;
            counts[idx]++;
        }
        List<Map<String, Object>> buckets = new ArrayList<>();
        for (int i = 0; i < names.length; i++) buckets.add(Map.of("name", names[i], "count", counts[i]));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sampleCount", n);
        result.put("average", avg);
        result.put("p50", p50);
        result.put("p90", p90);
        result.put("buckets", buckets);
        return result;
    }
}
