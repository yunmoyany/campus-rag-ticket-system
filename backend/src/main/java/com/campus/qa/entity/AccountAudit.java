package com.campus.qa.entity;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;
/** Contains account access changes only; never credentials or their hashes. */
@Data
@TableName("account_audit")
public class AccountAudit {
    @TableId(type=IdType.AUTO) private Long id;
    private Long operatorId;
    private Long userId;
    private String action;
    private String oldRole;
    private String newRole;
    private Integer oldStatus;
    private Integer newStatus;
    private LocalDateTime createTime;
}
