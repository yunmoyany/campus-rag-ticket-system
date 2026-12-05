package com.campus.qa.entity;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;
@Data
@TableName("account_recovery")
public class AccountRecovery {
    @TableId(type=IdType.INPUT) private Long userId;
    @com.fasterxml.jackson.annotation.JsonIgnore @lombok.ToString.Exclude private String secretHash;
    private LocalDateTime expiresAt;
}
