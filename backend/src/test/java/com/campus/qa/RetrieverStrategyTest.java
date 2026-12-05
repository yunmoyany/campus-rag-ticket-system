package com.campus.qa;

import com.campus.qa.config.RagProperties;
import com.campus.qa.entity.KbChunk;
import com.campus.qa.mapper.KbChunkMapper;
import com.campus.qa.service.rag.EmbeddingService;
import com.campus.qa.service.rag.Retriever;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class RetrieverStrategyTest {
    final KbChunkMapper chunks = mock(KbChunkMapper.class);
    final EmbeddingService embedding = mock(EmbeddingService.class);
    final RagProperties config = new RagProperties();
    final Retriever retriever = new Retriever(chunks, embedding, config);

    RetrieverStrategyTest() { when(embedding.signature()).thenReturn("current-model"); }

    private KbChunk chunk(long id, String content, String vector) {
        var chunk = new KbChunk(); chunk.setId(id); chunk.setContent(content); chunk.setEmbedding(vector);
        return chunk;
    }

    @Test void keywordSearchRanksTextWithoutCallingOrParsingEmbeddings() {
        when(chunks.selectReadyChunks(1L, "current-model", false)).thenReturn(List.of(
            chunk(1L, "parking", "invalid-json"), chunk(2L, "library hours", "also-invalid")));
        var results = retriever.search(1L, "LIBRARY hours", "KEYWORD", 2);
        assertThat(results).extracting(Retriever.ScoredChunk::getChunkId).containsExactly(2L, 1L);
        assertThat(results.get(0).getFinalScore()).isEqualTo(1);
        assertThat(results).extracting(Retriever.ScoredChunk::getRank).containsExactly(1, 2);
        verify(embedding, never()).embed(anyString());
        verify(embedding, never()).fromJson(anyString());
        verify(chunks, never()).selectReadyChunks(anyLong(), anyString(), eq(true));
    }

    @Test void vectorSearchUsesCosineAndDoesNotComputeKeywordScores() {
        when(chunks.selectReadyChunks(1L, "current-model", true)).thenReturn(List.of(
            chunk(1L, "library hours", "orthogonal"), chunk(2L, "校园服务", "aligned")));
        when(embedding.embed("library hours")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("orthogonal")).thenReturn(new float[]{0, 1});
        when(embedding.fromJson("aligned")).thenReturn(new float[]{1, 0});
        var results = retriever.search(1L, "library hours", "VECTOR", 2);
        assertThat(results).extracting(Retriever.ScoredChunk::getChunkId).containsExactly(2L, 1L);
        assertThat(results).extracting(Retriever.ScoredChunk::getFinalScore).containsExactly(1.0, 0.0);
        assertThat(results).allSatisfy(result -> assertThat(result.getKeywordScore()).isZero());
    }

    @Test void hybridUsesKeywordEvidenceWithoutChangingVectorStrategy() {
        when(chunks.selectReadyChunks(1L, "current-model", true)).thenReturn(List.of(
            chunk(1L, "北京大学本科生重修申请", "strong"),
            chunk(2L, "北京大学本科生考试前申请缓考", "weaker")));
        when(embedding.embed("北京大学本科生怎么申请缓考")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("strong")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("weaker")).thenReturn(new float[]{0.99f, 0.141067f});
        assertThat(retriever.search(1L, "北京大学本科生怎么申请缓考", "VECTOR", 2))
            .extracting(Retriever.ScoredChunk::getChunkId).containsExactly(1L, 2L);
        assertThat(retriever.search(1L, "北京大学本科生怎么申请缓考", "HYBRID", 2))
            .extracting(Retriever.ScoredChunk::getChunkId).containsExactly(2L, 1L);
    }

    @Test void badStoredVectorDoesNotBreakOtherResults() {
        when(chunks.selectReadyChunks(1L, "current-model", true)).thenReturn(List.of(
            chunk(1L, "损坏资料", "bad"), chunk(2L, "有效资料", "good")));
        when(embedding.embed("有效资料")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("bad")).thenThrow(new IllegalArgumentException("invalid vector"));
        when(embedding.fromJson("good")).thenReturn(new float[]{1, 0});
        assertThat(retriever.search(1L, "有效资料", "VECTOR", 1))
            .extracting(Retriever.ScoredChunk::getChunkId).containsExactly(2L);
    }

    @Test void bm25RrfUsesLexicalRankAndDoesNotReturnZeroEvidence() {
        when(chunks.selectReadyChunks(1L, "current-model", true)).thenReturn(List.of(
            chunk(1L, "校园图书馆", "strong"),
            chunk(2L, "校园缓考申请办理指南", "weak"),
            chunk(3L, "天气预报", "zero")));
        when(embedding.embed("缓考申请")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("strong")).thenReturn(new float[]{1, 0});
        when(embedding.fromJson("weak")).thenReturn(new float[]{0.8f, 0.6f});
        when(embedding.fromJson("zero")).thenReturn(new float[]{0, 1});
        var results = retriever.search(1L, "缓考申请", "BM25_RRF", 3);
        assertThat(results).extracting(Retriever.ScoredChunk::getChunkId).containsExactly(2L, 1L);
        assertThat(results.get(0).getKeywordScore()).isPositive();
        assertThat(results.get(0).getFinalScore()).isGreaterThan(results.get(1).getFinalScore());
    }

    @Test void noDocumentsDoesNotInvokeEmbeddingProvider() {
        when(chunks.selectReadyChunks(1L, "current-model", true)).thenReturn(List.of());
        assertThat(retriever.search(1L, "图书馆", null, null)).isEmpty();
        verify(embedding, never()).embed(anyString());
    }

    @Test void invalidStrategyOrLimitFailsBeforeReadingDocuments() {
        assertThatThrownBy(() -> retriever.search(1L, "图书馆", "UNKNOWN", 3))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> retriever.search(1L, "图书馆", "VECTOR", 0))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> retriever.search(1L, "图书馆", "KEYWORD", 21))
            .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(chunks);
    }
}
