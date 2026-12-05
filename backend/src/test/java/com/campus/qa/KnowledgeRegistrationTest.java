package com.campus.qa;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.campus.qa.service.*;
import com.campus.qa.service.rag.EmbeddingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:knowledge-integrity;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/integrity-uploads"
})
@ActiveProfiles("demo")
class KnowledgeRegistrationTest {
    @Autowired KnowledgeService knowledge;
    @Autowired TicketService tickets;
    @Autowired KbDocumentMapper documents;
    @Autowired SysUserMapper users;
    @SpyBean TicketRecordMapper records;
    @SpyBean EmbeddingService embedding;
    private SysUser user(String username) { return users.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username)); }
    private Ticket solvedTicket() {
        var ticket = tickets.create(user("student").getId(), "知识回流一致性", "测试文档和审计一起提交", null);
        return tickets.reply(ticket.getId(), user("admin"), "已经核实的公开标准答复。", true);
    }
    private long audits(Long id) {
        return records.selectCount(new LambdaQueryWrapper<TicketRecord>().eq(TicketRecord::getTicketId, id).eq(TicketRecord::getAction, "DEPOSIT"));
    }
    private List<Path> files() throws IOException {
        var directory = Files.createDirectories(Path.of("target/integrity-uploads"));
        try (var stream = Files.list(directory)) { return stream.sorted().toList(); }
    }
    @Test void failedAuditRollsBackDocumentAndCleansItsFile() throws Exception {
        var ticket = solvedTicket(); var before = files();
        doThrow(new org.springframework.dao.DataIntegrityViolationException("模拟审计保存失败"))
            .when(records).insert(argThat((TicketRecord row) -> row != null && "DEPOSIT".equals(row.getAction())));
        assertThatThrownBy(() -> tickets.deposit(ticket.getId(), user("admin"), "标准问答", "经过核实的公开答案。"))
            .isInstanceOf(IllegalStateException.class);
        assertThat(documents.selectCount(new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getSourceTicketId, ticket.getId()))).isZero();
        assertThat(audits(ticket.getId())).isZero();
        assertThat(files()).containsExactlyElementsOf(before);
    }
    @Test void modelFailureLeavesAnAuditedDocumentThatCanBeRetried() throws Exception {
        var ticket = solvedTicket();
        doThrow(new IllegalStateException("模拟向量服务失败")).when(embedding).embedBatch(anyList());
        var doc = tickets.deposit(ticket.getId(), user("admin"), "失败后重试", "应保留原文件和入库处理记录。");
        try {
            assertThat(doc.getStatus()).isEqualTo("FAILED");
            assertThat(audits(ticket.getId())).isEqualTo(1);
            assertThat(Files.exists(Path.of(documents.selectById(doc.getId()).getFilePath()))).isTrue();
            assertThatThrownBy(() -> tickets.deposit(ticket.getId(), user("admin"), "重复", "不应重复入库"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
            reset(embedding); knowledge.reindex(doc.getId());
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (!"READY".equals(documents.selectById(doc.getId()).getStatus()) && System.nanoTime() < deadline) Thread.sleep(20);
            assertThat(documents.selectById(doc.getId()).getStatus()).isEqualTo("READY");
            assertThat(audits(ticket.getId())).isEqualTo(1);
        } finally { knowledge.deleteDocument(doc.getId()); }
    }
    @Test void modelCallRunsAfterDocumentAndAuditTransactionHasCommitted() throws Exception {
        var ticket = solvedTicket();
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(audits(ticket.getId())).isEqualTo(1);
            return call.callRealMethod();
        }).when(embedding).embedBatch(anyList());
        var doc = tickets.deposit(ticket.getId(), user("admin"), "短事务", "模型调用不占用数据库入库事务。");
        assertThat(doc.getStatus()).isEqualTo("READY"); knowledge.deleteDocument(doc.getId());
    }
    @Test void directStudentDepositIsRejectedWithoutLeavingAFile() throws Exception {
        var ticket = solvedTicket(); var before = files();
        assertThatThrownBy(() -> knowledge.depositFromTicket(ticket.getId(), user("student").getId(), "越权", "不允许学生直接入库"))
            .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(403));
        assertThat(audits(ticket.getId())).isZero();
        assertThat(files()).containsExactlyElementsOf(before);
    }
    @Test void partialUploadTransferIsCleanedUp() throws Exception {
        var before = files();
        var file = new MockMultipartFile("file", "partial.txt", "text/plain", "局部写入测试内容".getBytes()) {
            @Override public void transferTo(Path destination) throws IOException {
                Files.writeString(destination, "写到一半的内容"); throw new IOException("模拟传输失败");
            }
        };
        assertThatThrownBy(() -> knowledge.upload( file)).isInstanceOf(IOException.class);
        assertThat(files()).containsExactlyElementsOf(before);
    }
}
