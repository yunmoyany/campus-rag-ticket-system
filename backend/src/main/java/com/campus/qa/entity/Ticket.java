package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 工单
 *
 * 当前状态机：PENDING -> PROCESSING -> RESOLVED；待处理工单也可直接回复并解决。
 */
@Data
@TableName("ticket")
public class Ticket {

    public static final String STATUS_PENDING    = "PENDING";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_RESOLVED   = "RESOLVED";
    public static final String STATUS_CLOSED     = "CLOSED";

    public static final String SOURCE_AI_FALLBACK = "AI_FALLBACK";
    public static final String SOURCE_MANUAL      = "MANUAL";

    @TableId(type = IdType.AUTO)
    private Long id;

    private String ticketNo;
    private Long sessionId;
    private Long userId;
    private String title;
    private String content;
    private String category;
    private String priority;
    private String status;
    private Long assigneeId;

    /** AI_FALLBACK：用户确认从问答转入；MANUAL：用户直接提交 */
    private String source;

    /** 转工单时保存的问题、回答与引用快照 */
    private String contextJson;

    private LocalDateTime createTime;
    private LocalDateTime assignTime;
    private LocalDateTime finishTime;
    private LocalDateTime deadline;
    /** 解决后的学生评价 1~5 星，未评为空。 */
    private Integer rating;
    private String ratingComment;
    private LocalDateTime ratedAt;
}
