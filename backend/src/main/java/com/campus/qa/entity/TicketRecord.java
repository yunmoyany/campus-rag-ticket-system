package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 工单流转记录（全流程留痕） */
@Data
@TableName("ticket_record")
public class TicketRecord {

    public static final String ACTION_CREATE  = "CREATE";
    public static final String ACTION_ASSIGN  = "ASSIGN";
    public static final String ACTION_REPLY   = "REPLY";
    public static final String ACTION_RESOLVE = "RESOLVE";
    public static final String ACTION_CLOSE   = "CLOSE";
    public static final String ACTION_REOPEN  = "REOPEN";
    /** 沉淀为知识 */
    public static final String ACTION_DEPOSIT = "DEPOSIT";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long ticketId;
    private Long operatorId;
    private String action;
    private String fromStatus;
    private String toStatus;
    private String content;
    private LocalDateTime createTime;
}
