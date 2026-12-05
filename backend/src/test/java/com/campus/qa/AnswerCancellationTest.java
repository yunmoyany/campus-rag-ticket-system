package com.campus.qa;

import com.campus.qa.entity.KbKnowledgeBase;
import com.campus.qa.service.ChatHistoryService;
import com.campus.qa.service.KnowledgeService;
import com.campus.qa.service.rag.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CancellationException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AnswerCancellationTest {
    @Test void cancelledStreamDoesNotPersistFallbackAnswer() {
        var retriever = mock(Retriever.class);
        var prompts = mock(PromptBuilder.class);
        var llm = mock(LlmClient.class);
        var knowledge = mock(KnowledgeService.class);
        var history = mock(ChatHistoryService.class);
        var kb = new KbKnowledgeBase(); kb.setTopK(3); kb.setScoreThreshold(BigDecimal.valueOf(0.1));
        when(knowledge.getDefaultKbId()).thenReturn(1L); when(knowledge.getById(1L)).thenReturn(kb);
        var ref = new Retriever.ScoredChunk(new com.campus.qa.entity.KbChunk(), 0.9, 0, 0.9, 1);
        // 第 5 个参数是数据分级可见范围：登录用户为 PUBLIC + OFFICE
        when(retriever.search(eq(1L), eq("校园服务"), eq("HYBRID"), eq(3), any())).thenReturn(List.of(ref));
        when(llm.chatStream(any(), any(), any())).thenThrow(new CancellationException("用户已关闭连接"));
        var service = new AnswerService(retriever, prompts, llm, knowledge, history);
        assertThatThrownBy(() -> service.ask(1L, "校园服务", null)).isInstanceOf(CancellationException.class);
        verifyNoInteractions(history);
    }
}
