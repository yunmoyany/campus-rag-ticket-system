package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文档块 —— 检索的基本单位
 *
 * embedding 以 JSON 数组文本存储在 MEDIUMTEXT 字段中，
 * 检索时按 kbId 批量加载到内存计算余弦相似度。
 */
@Data
@TableName("kb_chunk")
public class KbChunk {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long kbId;
    private Long docId;
    private Integer chunkIndex;

    /** 块文本内容 */
    private String content;

    /** 向量，JSON 数组文本，如 [0.0123,-0.0456,...] */
    private String embedding;

    private Integer dim;
    private Integer charCount;
    private Integer pageNo;
    private LocalDateTime createTime;

    /** 运行时字段：解析后的向量，不落库 */
    @TableField(exist = false)
    private float[] vector;

    /** 运行时字段：文件名（联表查询用） */
    @TableField(exist = false)
    private String docName;

    /**
     * 运行时字段：所属资料的数据分级（联表取 d.visibility）。
     * 检索时据此过滤，核心数据不进入问答上下文；为空按公开处理。
     */
    @TableField(exist = false)
    private String visibility;
}
