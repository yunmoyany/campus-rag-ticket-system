package com.campus.qa.service;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.campus.qa.service.rag.EmbeddingService;
import com.campus.qa.service.rag.Retriever;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 检索评估：按人工标注的 expectedChunkId 跑一条或多条检索用例，
 * 把命中排名写入 qa_eval_log，并按策略汇总 Top-1 / Top-3 / MRR。
 */
@Service
@RequiredArgsConstructor
public class RetrievalEvaluationService {
    private static final Set<String> STRATEGIES = Set.of("VECTOR", "KEYWORD", "HYBRID", "BM25_RRF");

    private final Retriever retriever;
    private final KbKnowledgeBaseMapper bases;
    private final KbChunkMapper chunks;
    private final KbDocumentMapper documents;
    private final EmbeddingService embedding;
    private final QaEvalLogMapper logs;
    private final PlatformTransactionManager transactions;

    public record Case(String question, Long expectedChunkId) {}

    public Map<String, Object> run(String strategy, Integer topK, List<Case> cases) {
        String selected = strategy == null ? "" : strategy.toUpperCase(Locale.ROOT);
        if (!STRATEGIES.contains(selected)) throw new IllegalArgumentException("不支持该检索策略");
        if (cases == null || cases.isEmpty()) throw new IllegalArgumentException("请至少提供一条评估用例");
        if (cases.size() > 100) throw new IllegalArgumentException("单次最多评估100条用例");

        KbKnowledgeBase kb = defaultKb();
        int limit = topK == null ? defaultTopK(kb) : topK;
        if (limit < 1 || limit > 20) throw new IllegalArgumentException("返回条数需为1至20");

        // Validate all cases before writing any log, so a bad case does not leave a partial batch.
        List<Prepared> prepared = new ArrayList<>(cases.size());
        for (int i = 0; i < cases.size(); i++) {
            Case item = cases.get(i);
            if (item == null) throw new IllegalArgumentException("第" + (i + 1) + "条评估用例不能为空");
            String question = item.question() == null ? "" : item.question().trim();
            if (question.isEmpty() || question.length() > 2000)
                throw new IllegalArgumentException("第" + (i + 1) + "条用例的问题需为1至2000字");
            if (item.expectedChunkId() == null)
                throw new IllegalArgumentException("第" + (i + 1) + "条用例缺少 expectedChunkId");
            KbChunk expected = chunks.selectById(item.expectedChunkId());
            if (expected == null || !Objects.equals(expected.getKbId(), kb.getId()))
                throw new IllegalArgumentException("第" + (i + 1) + "条用例标注的文档块不存在或不属于当前知识库");
            KbDocument source = documents.selectById(expected.getDocId());
            if (source == null || !KbDocument.READY.equals(source.getStatus())
                || !embedding.signature().equals(source.getEmbeddingSignature()))
                throw new IllegalArgumentException("第" + (i + 1) + "条用例标注的文档块所在资料未就绪或索引待重建");
            prepared.add(new Prepared(question, expected.getId()));
        }

        List<Map<String, Object>> hits = new ArrayList<>(prepared.size());
        List<QaEvalLog> pendingLogs = new ArrayList<>(prepared.size());
        for (Prepared item : prepared) {
            long start = System.currentTimeMillis();
            List<Retriever.ScoredChunk> refs;
            try {
                refs = retriever.search(kb.getId(), item.question(), selected, limit);
            } catch (Exception e) {
                throw new ApiException(503, "检索评估失败，请检查向量模型配置后重试");
            }
            int latency = (int) (System.currentTimeMillis() - start);
            List<Long> hitIds = refs.stream().map(Retriever.ScoredChunk::getChunkId).toList();
            int hitRank = 0;
            for (int i = 0; i < hitIds.size(); i++) {
                if (item.expectedChunkId().equals(hitIds.get(i))) { hitRank = i + 1; break; }
            }
            double top1Score = refs.isEmpty() ? 0 : refs.get(0).getFinalScore();

            QaEvalLog log = new QaEvalLog();
            log.setKbId(kb.getId());
            log.setQuestion(item.question());
            log.setExpectedChunkId(item.expectedChunkId());
            log.setHitChunkIds(JSONUtil.toJsonStr(hitIds));
            log.setHitRank(hitRank);
            log.setTop1Score(top1Score);
            log.setStrategy(selected);
            log.setLatencyMs(latency);
            log.setCreateTime(LocalDateTime.now());
            pendingLogs.add(log);

            Map<String, Object> hit = new LinkedHashMap<>();
            hit.put("question", item.question());
            hit.put("expectedChunkId", item.expectedChunkId());
            hit.put("hitRank", hitRank);
            hit.put("hitChunkIds", hitIds);
            hit.put("top1Score", top1Score);
            hit.put("latencyMs", latency);
            hits.add(hit);
        }

        // Model requests finish before the transaction; a failed batch leaves no partial logs.
        new TransactionTemplate(transactions).executeWithoutResult(tx -> pendingLogs.forEach(logs::insert));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("strategy", selected);
        result.put("topK", limit);
        result.put("total", hits.size());
        result.put("hits", hits);
        long top1 = pendingLogs.stream().filter(log -> log.getHitRank() == 1).count();
        long top3 = pendingLogs.stream().filter(log -> log.getHitRank() > 0 && log.getHitRank() <= 3).count();
        double mrr = pendingLogs.stream().mapToDouble(log -> log.getHitRank() == 0 ? 0 : 1.0 / log.getHitRank()).average().orElse(0);
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("top1Rate", (double) top1 / hits.size());
        metrics.put("top3Rate", limit >= 3 ? (double) top3 / hits.size() : null);
        metrics.put("mrr", mrr);
        metrics.put("avgLatency", pendingLogs.stream().mapToInt(QaEvalLog::getLatencyMs).average().orElse(0));
        result.put("metrics", metrics);
        return result;
    }

    public Map<String, Object> stats() {
        List<Map<String, Object>> strategies = logs.statByStrategy().stream().map(row -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("strategy", text(row, "strategy"));
            item.put("sampleCnt", longValue(row, "sampleCnt"));
            item.put("top1Rate", doubleValue(row, "top1Rate"));
            item.put("top3Rate", doubleValue(row, "top3Rate"));
            item.put("mrr", doubleValue(row, "mrr"));
            item.put("avgLatency", doubleValue(row, "avgLatency"));
            return item;
        }).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", logs.selectCount(null));
        result.put("strategies", strategies);
        return result;
    }

    public List<QaEvalLog> logs(String strategy, int limit) {
        if (strategy != null && !strategy.isBlank() && !STRATEGIES.contains(strategy.toUpperCase(Locale.ROOT)))
            throw new IllegalArgumentException("不支持该检索策略");
        if (limit < 1 || limit > 200) throw new IllegalArgumentException("返回条数需为1至200");
        return logs.selectList(new LambdaQueryWrapper<QaEvalLog>()
            .eq(strategy != null && !strategy.isBlank(), QaEvalLog::getStrategy,
                strategy == null ? null : strategy.toUpperCase(Locale.ROOT))
            .orderByDesc(QaEvalLog::getId)
            .last("LIMIT " + limit));
    }

    private KbKnowledgeBase defaultKb() {
        var found = bases.selectList(new LambdaQueryWrapper<KbKnowledgeBase>()
            .orderByAsc(KbKnowledgeBase::getId).last("LIMIT 1"));
        if (found.isEmpty()) throw new ApiException(503, "知识库尚未初始化");
        return found.get(0);
    }

    private int defaultTopK(KbKnowledgeBase kb) {
        return kb.getTopK() == null || kb.getTopK() < 1 ? 3 : kb.getTopK();
    }


    // H2 与 MySQL 返回的列名大小写不同，按名称忽略大小写取值。
    private Object value(Map<String, Object> row, String key) {
        if (row.containsKey(key)) return row.get(key);
        for (var entry : row.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(key)) return entry.getValue();
        }
        return null;
    }

    private String text(Map<String, Object> row, String key) {
        Object value = value(row, key);
        return value == null ? "" : value.toString();
    }

    private long longValue(Map<String, Object> row, String key) {
        Object value = value(row, key);
        if (value instanceof Number number) return number.longValue();
        try { return value == null ? 0 : Long.parseLong(value.toString()); } catch (Exception e) { return 0; }
    }

    private double doubleValue(Map<String, Object> row, String key) {
        Object value = value(row, key);
        if (value instanceof Number number) return number.doubleValue();
        try { return value == null ? 0 : Double.parseDouble(value.toString()); } catch (Exception e) { return 0; }
    }

    private record Prepared(String question, Long expectedChunkId) {}
}
