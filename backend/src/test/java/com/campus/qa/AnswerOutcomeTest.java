package com.campus.qa;

import com.campus.qa.entity.*;
import com.campus.qa.service.*;
import com.campus.qa.service.rag.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AnswerOutcomeTest {
    final Retriever retriever = mock(Retriever.class);
    final PromptBuilder prompts = mock(PromptBuilder.class);
    final LlmClient llm = mock(LlmClient.class);
    final KnowledgeService knowledge = mock(KnowledgeService.class);
    final ChatHistoryService history = mock(ChatHistoryService.class);
    final AnswerService service = new AnswerService(retriever, prompts, llm, knowledge, history);

    AnswerOutcomeTest() {
        var kb = new KbKnowledgeBase(); kb.setTopK(3); kb.setScoreThreshold(BigDecimal.valueOf(0.1));
        when(knowledge.getDefaultKbId()).thenReturn(1L); when(knowledge.getById(1L)).thenReturn(kb);
        var ref = new Retriever.ScoredChunk(new KbChunk(), 0.9, 0, 0.9, 1);
        when(retriever.search(anyLong(), anyString(), anyString(), anyInt(), any())).thenReturn(List.of(ref));
        when(llm.buildReferencesJson(anyList())).thenReturn("[]");
        when(history.save(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyDouble(), anyInt(), anyInt()))
            .thenReturn(new ChatHistoryService.SavedAnswer(1L, 2L));
    }
    @Test void noMatchingDocumentDoesNotInvokeModel() {
        when(retriever.search(anyLong(), anyString(), anyString(), anyInt(), any())).thenReturn(List.of());
        var result = service.ask(1L, "图书馆有多少本图书？", null);
        assertThat(result.isModelInvoked()).isFalse();
        assertThat(result.getFallbackReason()).isEqualTo("NO_MATCH");
        verify(llm, never()).chatStream(any(), any(), any());
    }
    @Test void insufficientContentDiffersFromProviderFailure() {
        when(llm.chatStream(any(), any(), any())).thenReturn(new LlmClient.ChatResult(PromptBuilder.NO_ANSWER_SENTINEL, 1, 1));
        when(prompts.isNoAnswer(PromptBuilder.NO_ANSWER_SENTINEL)).thenReturn(true);
        var result = service.ask(1L, "图书馆有多少本图书？", null);
        assertThat(result.isModelInvoked()).isTrue();
        assertThat(result.getFallbackReason()).isEqualTo("INSUFFICIENT_CONTENT");
        assertThat(result.getAnswer()).contains("内容不足");
    }
    @Test void providerFailureIsNotReportedAsMissingKnowledge() {
        when(llm.chatStream(any(), any(), any())).thenThrow(new ModelServiceException("模拟服务不可用"));
        var result = service.ask(1L, "图书馆开放时间？", null);
        assertThat(result.isModelInvoked()).isTrue();
        assertThat(result.getFallbackReason()).isEqualTo("MODEL_UNAVAILABLE");
        assertThat(result.getAnswer()).contains("服务暂时不可用");
    }
    @Test void fictionalDataAnswerKeepsItsDisclaimerWhenCopied() {
        var chunk = new KbChunk(); chunk.setDocName("【毕设演示】图书馆服务指南.txt");
        var ref = new Retriever.ScoredChunk(chunk, 0.9, 0, 0.9, 1);
        when(retriever.search(anyLong(), anyString(), anyString(), anyInt(), any())).thenReturn(List.of(ref));
        when(llm.chatStream(any(), any(), any())).thenReturn(new LlmClient.ChatResult("纸质图书25万册。[来源: 1]", 1, 1));
        var result = service.ask(1L, "图书馆有多少本图书？", null);
        assertThat(result.getAnswer()).startsWith("【毕设演示·含虚构资料，不代表真实学校】").contains("25万");
        assertThat(result.isFallback()).isFalse();
    }
    @Test void missingOrInventedSourcesDoNotBecomeCompletedAnswers() {
        for (String answer : List.of("无引用的答案", "答案[来源: 2]", "答案[来源: 0]", "答案[来源: 999999999999999]", "答案[来源: 一]")) {
            when(llm.chatStream(any(), any(), any())).thenReturn(new LlmClient.ChatResult(answer, 1, 1));
            var result = service.ask(1L, "校园问题", null);
            assertThat(result.isFallback()).isTrue();
            assertThat(result.getFallbackReason()).isEqualTo("INVALID_CITATION");
            assertThat(result.getAnswer()).contains("未通过引用校验");
        }
    }
    @Test void chineseCitationPunctuationIsAccepted() {
        when(llm.chatStream(any(), any(), any())).thenReturn(new LlmClient.ChatResult("正确引用【来源：1】", 1, 1));
        assertThat(service.ask(1L, "校园问题", null).isFallback()).isFalse();
    }
    @Test void onlyCitedSourcesAreSavedAndRenumbered() {
        var first = new Retriever.ScoredChunk(new KbChunk(), 0.9, 0, 0.9, 1);
        var second = new Retriever.ScoredChunk(new KbChunk(), 0.8, 0, 0.8, 2);
        var third = new Retriever.ScoredChunk(new KbChunk(), 0.7, 0, 0.7, 3);
        when(retriever.search(anyLong(), anyString(), anyString(), anyInt(), any())).thenReturn(List.of(first, second, third));
        when(llm.chatStream(any(), any(), any())).thenReturn(new LlmClient.ChatResult("【说明】内容[来源: 3]，补充【来源：1】，再次[来源: 3]", 1, 1));
        var result = service.ask(1L, "校园问题", null);
        assertThat(result.getAnswer()).isEqualTo("【说明】内容[来源: 1]，补充[来源: 2]，再次[来源: 1]");
        assertThat(result.getReferences()).containsExactly(third, first);
        verify(llm).buildReferencesJson(List.of(third, first));
    }
    @Test void fallbackDoesNotClaimRetrievedSourcesWereCited() {
        when(llm.chatStream(any(), any(), any())).thenReturn(new LlmClient.ChatResult("没有引用", 1, 1));
        var result = service.ask(1L, "校园问题", null);
        assertThat(result.getReferences()).isEmpty();
        verify(llm).buildReferencesJson(List.of());
    }
    @Test void streamedUncitedAnswerEndsWithValidatedFallbackAndNoReferences() {
        var tokens = new ArrayList<String>();
        var completed = new ArrayList<AnswerService.AnswerResult>();
        when(llm.chatStream(any(), any(), any())).thenAnswer(invocation -> {
            java.util.function.Consumer<String> callback = invocation.getArgument(2);
            callback.accept("未校验的回答");
            return new LlmClient.ChatResult("未校验的回答", 10, 1);
        });
        service.ask(1L, "校园问题", new AnswerService.StreamCallback() {
            public void onReferences(List<Retriever.ScoredChunk> refs) { }
            public void onToken(String delta) { tokens.add(delta); }
            public void onDone(AnswerService.AnswerResult result) { completed.add(result); }
        });
        assertThat(tokens).containsExactly("未校验的回答");
        assertThat(completed).hasSize(1);
        assertThat(completed.get(0).getFallbackReason()).isEqualTo("INVALID_CITATION");
        assertThat(completed.get(0).getAnswer()).doesNotContain("未校验的回答").contains("未通过引用校验");
        assertThat(completed.get(0).getReferences()).isEmpty();
        verify(history).save(anyLong(), anyLong(), anyString(), contains("未通过引用校验"), anyString(), anyDouble(), anyInt(), eq(10));
    }
    @Test void failedStreamAfterPartialTextEndsWithProviderFailure() {
        var completed = new ArrayList<AnswerService.AnswerResult>();
        when(llm.chatStream(any(), any(), any())).thenAnswer(invocation -> {
            java.util.function.Consumer<String> callback = invocation.getArgument(2);
            callback.accept("未完成的回答");
            throw new ModelServiceException("模拟连接中断");
        });
        service.ask(1L, "校园问题", new AnswerService.StreamCallback() {
            public void onReferences(List<Retriever.ScoredChunk> refs) { }
            public void onToken(String delta) { }
            public void onDone(AnswerService.AnswerResult result) { completed.add(result); }
        });
        assertThat(completed).hasSize(1);
        assertThat(completed.get(0).getFallbackReason()).isEqualTo("MODEL_UNAVAILABLE");
        assertThat(completed.get(0).getAnswer()).doesNotContain("未完成的回答").contains("服务暂时不可用");
        assertThat(completed.get(0).getReferences()).isEmpty();
    }
    @Test void modelTokenUsageIsPersistedWithTheAnswer() {
        when(llm.chatStream(any(), any(), any())).thenReturn(new LlmClient.ChatResult("正确引用【来源：1】", 1234, 42));
        service.ask(1L, "校园问题", null);
        verify(history).save(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyDouble(), anyInt(), eq(1234));
    }
    @Test void fallbackAnswersPersistZeroTokenUsage() {
        when(retriever.search(anyLong(), anyString(), anyString(), anyInt(), any())).thenReturn(List.of());
        service.ask(1L, "校园问题", null);
        verify(history).save(anyLong(), anyLong(), anyString(), anyString(), anyString(), anyDouble(), anyInt(), eq(0));
        verify(llm, never()).chatStream(any(), any(), any());
    }
}
