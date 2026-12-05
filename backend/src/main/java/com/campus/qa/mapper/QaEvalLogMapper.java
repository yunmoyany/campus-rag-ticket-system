package com.campus.qa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.qa.entity.QaEvalLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface QaEvalLogMapper extends BaseMapper<QaEvalLog> {

    /**
     * 实验统计：各检索策略的命中率对比。
     * 使用 CASE 和 1.0 乘法而不是 MySQL 的 IF()，H2 与 MySQL 均可执行。
     * 返回 [strategy, sampleCnt, top1Rate, top3Rate, mrr, avgLatency]
     */
    @Select("""
            SELECT strategy AS strategy,
                   COUNT(*) AS sampleCnt,
                   1.0 * SUM(CASE WHEN hit_rank = 1 THEN 1 ELSE 0 END) / COUNT(*) AS top1Rate,
                   1.0 * SUM(CASE WHEN hit_rank BETWEEN 1 AND 3 THEN 1 ELSE 0 END) / COUNT(*) AS top3Rate,
                   AVG(CASE WHEN hit_rank = 0 THEN 0 ELSE 1.0 / hit_rank END) AS mrr,
                   AVG(latency_ms) AS avgLatency
            FROM qa_eval_log
            GROUP BY strategy
            ORDER BY top3Rate DESC
            """)
    List<Map<String, Object>> statByStrategy();
}
