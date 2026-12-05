package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 问答评估日志 —— ★ 实验数据来源
 *
 * 每跑一次检索测试就往这张表插一条，跑完 50 条测试问题后，
 * 一条 GROUP BY strategy 的 SQL 就能算出各策略的 Top-1 / Top-3 / MRR。
 * 这条 SQL 的结果就是论文第 6 章的核心表格。
 */
@Data
@TableName("qa_eval_log")
public class QaEvalLog {

    /** 检索方式 */
    public static final String STRATEGY_KEYWORD       = "KEYWORD";
    public static final String STRATEGY_VECTOR        = "VECTOR";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long kbId;
    private String question;

    /** 人工标注的正确答案块 ID */
    private Long expectedChunkId;

    /** 实际召回的 Top-k 块 ID，JSON 数组 */
    private String hitChunkIds;

    /** 正确答案排名，0 表示未命中 */
    private Integer hitRank;

    private Double top1Score;
    private String strategy;
    /** 历史记录兼容字段；当前 VECTOR / KEYWORD 不使用融合权重，新记录不写入。 */
    private BigDecimal alpha;
    private Integer latencyMs;
    private LocalDateTime createTime;
}
