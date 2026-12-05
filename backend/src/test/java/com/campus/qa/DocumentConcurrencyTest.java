package com.campus.qa;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.campus.qa.service.KnowledgeService;
import com.campus.qa.service.TicketService;
import com.campus.qa.service.rag.EmbeddingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:document-concurrency;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "app.upload-dir=./target/concurrency-uploads"
})
@ActiveProfiles("demo")
class DocumentConcurrencyTest {
    @Autowired KnowledgeService knowledge;
    @Autowired KbDocumentMapper documents;
    @Autowired KbChunkMapper chunks;
    @Autowired SysUserMapper users;
    @Autowired TicketService tickets;
    @SpyBean EmbeddingService embedding;

    private MockMultipartFile file(String marker) {
        return new MockMultipartFile("file", marker + ".txt", "text/plain",
            (marker + "：本资料仅供校园咨询系统并发处理测试，请以正式公告为准。").getBytes(StandardCharsets.UTF_8));
    }
    private KbDocument awaitReady(long id) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            var doc = documents.selectById(id);
            if (doc != null && "READY".equals(doc.getStatus())) return doc;
            if (doc != null && "FAILED".equals(doc.getStatus())) throw new AssertionError(doc.getErrorMsg());
            Thread.sleep(20);
        }
        throw new AssertionError("资料处理超时");
    }

    @Test void slowDocumentDoesNotBlockOtherDocumentsAndBusyMutationsReturn409() throws Exception {
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(call -> {
            List<String> texts = call.getArgument(0);
            if (texts.stream().anyMatch(text -> text.contains("慢速资料验证"))) {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("测试等待超时");
            }
            return call.callRealMethod();
        }).when(embedding).embedBatch(anyList());
        var pool = Executors.newSingleThreadExecutor();
        KbDocument slow = null, fast = null;
        try {
            slow = knowledge.upload( file("慢速资料验证"));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            final long slowId = slow.getId();
            fast = pool.submit(() -> knowledge.upload( file("独立资料验证"))).get(3, TimeUnit.SECONDS);
            awaitReady(fast.getId());
            pool.submit(() -> {
                assertThatThrownBy(() -> knowledge.deleteDocument(slowId))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
                assertThatThrownBy(() -> knowledge.reindex(slowId))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409));
            }).get(2, TimeUnit.SECONDS);
            final long fastId = fast.getId();
            pool.submit(() -> { knowledge.deleteDocument(fastId); return null; }).get(2, TimeUnit.SECONDS);
            assertThat(documents.selectById(fastId)).isNull();
            assertThat(documents.selectById(slowId).getStatus()).isEqualTo("EMBEDDING");
        } finally {
            release.countDown();
            if (slow != null) { awaitReady(slow.getId()); knowledge.deleteDocument(slow.getId()); }
            if (fast != null && documents.selectById(fast.getId()) != null) knowledge.deleteDocument(fast.getId());
            pool.shutdownNow();
        }
    }

    @Test void deletedQueuedDocumentCannotReappearAndDuplicateJobsDoNotRebuild() throws Exception {
        Executor original = (Executor) ReflectionTestUtils.getField(knowledge, "executor");
        List<Runnable> jobs = new ArrayList<>();
        ReflectionTestUtils.setField(knowledge, "executor", (Executor) jobs::add);
        KbDocument active = null;
        try {
            var removed = knowledge.upload( file("删除队列资料"));
            Path path = Path.of(documents.selectById(removed.getId()).getFilePath());
            knowledge.deleteDocument(removed.getId());
            jobs.remove(0).run();
            assertThat(documents.selectById(removed.getId())).isNull();
            assertThat(Files.exists(path)).isFalse();
            assertThat(chunks.selectCount(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, removed.getId()))).isZero();

            active = knowledge.upload( file("重复任务资料"));
            Runnable job = jobs.remove(0); job.run();
            var first = chunks.selectList(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, active.getId()));
            job.run();
            var second = chunks.selectList(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, active.getId()));
            assertThat(first).isNotEmpty();
            assertThat(second).extracting(KbChunk::getId).containsExactlyElementsOf(first.stream().map(KbChunk::getId).toList());
        } finally {
            ReflectionTestUtils.setField(knowledge, "executor", original);
            if (active != null) knowledge.deleteDocument(active.getId());
        }
    }

    @Test void rejectedJobCanBeRetriedAndOldErrorClearsImmediately() throws Exception {
        Executor original = (Executor) ReflectionTestUtils.getField(knowledge, "executor");
        KbDocument doc = null;
        try {
            ReflectionTestUtils.setField(knowledge, "executor", (Executor) job -> { throw new RejectedExecutionException("full"); });
            doc = knowledge.upload( file("队列恢复验证"));
            assertThat(doc.getStatus()).isEqualTo("FAILED");
            assertThat(doc.getErrorMsg()).contains("队列已满");
            List<Runnable> jobs = new ArrayList<>();
            ReflectionTestUtils.setField(knowledge, "executor", (Executor) jobs::add);
            knowledge.reindex(doc.getId());
            var pending = documents.selectById(doc.getId());
            assertThat(pending.getStatus()).isEqualTo("PENDING");
            assertThat(pending.getErrorMsg()).isNull();
            jobs.get(0).run();
            assertThat(documents.selectById(doc.getId()).getStatus()).isEqualTo("READY");
        } finally {
            ReflectionTestUtils.setField(knowledge, "executor", original);
            if (doc != null) knowledge.deleteDocument(doc.getId());
        }
    }

    @Test void slowDepositDoesNotBlockNewTicketsOrOtherDepositsAndDuplicateIsRejected() throws Exception {
        var admin = users.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, "admin"));
        var student = users.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, "student"));
        var ticket = tickets.create(student.getId(), "慢速工单入库", "用于并发验证", null);
        tickets.reply(ticket.getId(), admin, "核实完成，可以入库", true);
        CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(call -> {
            List<String> texts = call.getArgument(0);
            if (texts.stream().anyMatch(text -> text.contains("慢速工单入库"))) {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("测试等待超时");
            }
            return call.callRealMethod();
        }).when(embedding).embedBatch(anyList());
        var pool = Executors.newFixedThreadPool(2);
        Future<KbDocument> first = pool.submit(() -> tickets.deposit(ticket.getId(), admin, "慢速工单入库", "经过核实的通用说明。"));
        KbDocument otherDoc = null;
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var other = pool.submit(() -> tickets.create(student.getId(), "独立咨询", "提交操作不应被拖住", null)).get(2, TimeUnit.SECONDS);
            tickets.reply(other.getId(), admin, "独立咨询的核实结果", true);
            otherDoc = pool.submit(() -> tickets.deposit(other.getId(), admin, "独立知识", "其他工单应当可以正常入库。")).get(3, TimeUnit.SECONDS);
            assertThat(otherDoc.getStatus()).isEqualTo("READY");
            pool.submit(() -> assertThatThrownBy(() -> tickets.deposit(ticket.getId(), admin, "重复入库", "不应产生另一份文档"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409))).get(2, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            KbDocument firstDoc = first.get(5, TimeUnit.SECONDS);
            assertThat(documents.selectCount(new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getSourceTicketId, ticket.getId()))).isEqualTo(1);
            knowledge.deleteDocument(firstDoc.getId());
            if (otherDoc != null) knowledge.deleteDocument(otherDoc.getId());
            pool.shutdownNow();
        }
    }

    @Test void simultaneousDepositsCreateOneDocumentAndOneAuditRecord() throws Exception {
        var admin = users.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, "admin"));
        var student = users.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, "student"));
        var pool = Executors.newFixedThreadPool(2);
        try {
            for (int attempt = 0; attempt < 3; attempt++) {
                var ticket = tickets.create(student.getId(), "同工单并发入库" + attempt, "核对重复点击", null);
                tickets.reply(ticket.getId(), admin, "核实完成", true);
                CountDownLatch start = new CountDownLatch(1);
                Callable<Integer> action = () -> {
                    start.await();
                    try { tickets.deposit(ticket.getId(), admin, "通用校园问题", "经管理员确认的公开通用解答。"); return 200; }
                    catch (ApiException e) { return e.getStatus(); }
                };
                var first = pool.submit(action); var second = pool.submit(action); start.countDown();
                assertThat(List.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
                var docs = documents.selectList(new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getSourceTicketId, ticket.getId()));
                assertThat(docs).hasSize(1);
                @SuppressWarnings("unchecked")
                var history = (List<TicketRecord>) tickets.detail(ticket.getId(), admin).get("records");
                assertThat(history.stream().filter(row -> "DEPOSIT".equals(row.getAction())).count()).isEqualTo(1);
                knowledge.deleteDocument(docs.get(0).getId());
            }
        } finally { pool.shutdownNow(); }
    }
}
