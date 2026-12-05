package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 会话消息 */
@Data
@TableName("chat_message")
public class ChatMessage {

    public static final String ROLE_USER = "user";
    public static final String ROLE_ASSISTANT = "assistant";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;
    private String role;
    private String content;

    /** 引用出处 JSON：[{"chunkId":12,"docName":"学生手册.pdf","page":3,"score":0.82}] */
    private String referencesJson;

    /** Top-1 检索得分 —— 置信度判定与实验的核心数据 */
    private Double retrieveScore;

    private Integer latencyMs;
    private Integer tokenUsage;

    /** 1 有用 / -1 没用 / 0 未评价 */
    private Integer feedback;

    private LocalDateTime createTime;
}
