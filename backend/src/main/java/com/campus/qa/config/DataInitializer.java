package com.campus.qa.config;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.stereotype.Component;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.math.BigDecimal;
import java.time.LocalDateTime;
@Component
@org.springframework.context.annotation.DependsOn("schemaMigration")
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {
    private final SysUserMapper users;
    private final KbKnowledgeBaseMapper bases;
    private final KbDocumentMapper documents;
    private final RagProperties rag;
    @Value("${app.demo:false}") private boolean demo;
    @Value("${ADMIN_PASSWORD:}") private String adminPassword;
    @Value("${STUDENT_PASSWORD:}") private String studentPassword;
    @Override public void run(ApplicationArguments args) {
        documents.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
            .in(KbDocument::getStatus, KbDocument.PENDING, KbDocument.PARSING, KbDocument.EMBEDDING)
            .set(KbDocument::getStatus, KbDocument.FAILED).set(KbDocument::getErrorMsg, "上次处理被中断，请在资料管理中重试"));
        seedUser("admin", "服务管理员", "ADMIN", demo ? "Admin@123456" : adminPassword);
        seedUser("student", "陈同学", "STUDENT", demo ? "Student@123456" : studentPassword);
        seedUser("student02", "林同学", "STUDENT", demo ? "Student@123456" : studentPassword);
        if (bases.selectCount(null) == 0) {
            KbKnowledgeBase kb = new KbKnowledgeBase(); kb.setName("校园公共知识库"); kb.setDescription("校园公开制度与经过确认的咨询解答");
            kb.setSplitStrategy("OVERLAP"); kb.setChunkSize(400); kb.setChunkOverlap(80); kb.setTopK(3);
            kb.setScoreThreshold(BigDecimal.valueOf(demo ? 0.12 : rag.getScoreThreshold()));
            kb.setCreateTime(LocalDateTime.now()); bases.insert(kb);
        }
    }
    private void seedUser(String username, String name, String role, String password) {
        if (users.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername,username)) > 0) return;
        if (password == null || password.length() < 10)
            throw new IllegalStateException("首次启动请设置 ADMIN_PASSWORD 和 STUDENT_PASSWORD，至少10个字符");
        SysUser user = new SysUser(); user.setUsername(username); user.setRealName(name); user.setRole(role);
        user.setPassword(new BCryptPasswordEncoder().encode(password)); user.setStatus(1);
        user.setCreateTime(LocalDateTime.now()); users.insert(user);
    }
}

