package com.campus.qa.entity;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;
@Data @TableName("auth_session")
public class AuthSession {
    @TableId(type = IdType.INPUT) private String tokenHash;
    private Long userId;
    private LocalDateTime expiresAt;
}
