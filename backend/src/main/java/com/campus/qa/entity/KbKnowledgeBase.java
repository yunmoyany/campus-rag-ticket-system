package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 知识库
 *
 * 单个公共知识库的切分策略、返回条数和检索分数阈值。
 */
@Data
@TableName("kb_knowledge_base")
public class KbKnowledgeBase {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;
    private String description;

    /** 切分策略：FIXED / PARAGRAPH / OVERLAP —— 实验变量一 */
    private String splitStrategy;

    private Integer chunkSize;
    private Integer chunkOverlap;

    /** 最终返回条数 */
    private Integer topK;

    /** 置信度阈值，低于则转人工 */
    private BigDecimal scoreThreshold;

    private Long createdBy;
    private LocalDateTime createTime;
}
