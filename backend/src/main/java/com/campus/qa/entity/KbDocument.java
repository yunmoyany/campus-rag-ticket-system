package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库文档
 *
 * 状态机：PENDING -> PARSING -> EMBEDDING -> READY / FAILED
 */
@Data
@TableName("kb_document")
public class KbDocument {

    /** 状态常量 */
    public static final String PENDING   = "PENDING";
    public static final String PARSING   = "PARSING";
    public static final String EMBEDDING = "EMBEDDING";
    public static final String READY     = "READY";
    public static final String FAILED    = "FAILED";
    public static final String ARCHIVED  = "ARCHIVED";

    /** 来源类型 */
    public static final String SRC_UPLOAD = "UPLOAD";
    public static final String SRC_TICKET = "TICKET";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long kbId;
    private String fileName;
    private String fileType;
    private Long fileSize;
    private String filePath;

    private String status;
    private String embeddingSignature;
    private Integer chunkCount;
    private Integer charCount;
    private String errorMsg;

    /** UPLOAD 上传 / TICKET 工单沉淀（知识回流） */
    private String sourceType;
    private Long sourceTicketId;

    /**
     * 数据分级，取值见 {@link DataLevel}：PUBLIC / OFFICE / CORE。
     * 只影响检索可见性，不改变是否入库；核心数据永远不参与问答检索。
     */
    private String visibility;

    /** 内容分类，取值见 {@link DataCategory}；缺省 OTHER。保留用于兼容旧数据与脚本。 */
    private String category;

    /** 分类主键，关联 {@link KbCategory}；资料管理以它为准，改分类名不影响文档。 */
    private Long categoryId;

    /** 来源单位（站点），如"教务处""财务处"；是工单按部门分派的依据。 */
    private String sourceSite;

    private LocalDateTime uploadTime;

    /**
     * 是否存在「表格原样」PDF 原件（不入库，仅用于资料管理查看）。
     * 由 KnowledgeService 按 站点 + 文件名 在 pdf-origin 目录下探测，不落库。
     */
    @com.baomidou.mybatisplus.annotation.TableField(exist = false)
    private Boolean hasPdf;
}
