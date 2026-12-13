package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.ToString;

import java.time.LocalDateTime;

/**
 * 多模型供应商配置实体。
 * apiKeyEncrypted 仅保存 AES-256-GCM 密文，严禁明文落库或下发前端。
 */
@Data
@TableName("llm_provider")
public class LlmProvider {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;
    private String providerType;
    private String baseUrl;
    private String completionsPath;

    @ToString.Exclude
    private String apiKeyEncrypted;

    private String apiKeyMask;
    private String modelsJson;
    private String defaultModel;
    private Integer isDefault;
    private Integer enabled;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
