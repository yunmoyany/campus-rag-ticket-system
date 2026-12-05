package com.campus.qa;

import com.campus.qa.config.LlmProperties;
import com.campus.qa.config.RagProperties;
import com.campus.qa.entity.KbChunk;
import com.campus.qa.mapper.KbChunkMapper;
import com.campus.qa.service.rag.EmbeddingService;
import com.campus.qa.service.rag.Retriever;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CampusRetrievalRegressionTest {
    @Test void campusQuestionsFindExpectedDocumentAmongTopThree() throws Exception {
        var properties = new LlmProperties();
        var embedding = new EmbeddingService(properties);
        ReflectionTestUtils.setField(embedding, "demo", true);
        var chunks = mock(KbChunkMapper.class);
        var fixtures = new ArrayList<KbChunk>();
        try (var paths = Files.list(Path.of("../docs/samples/pku-campus"))) {
            for (var path : paths.filter(p -> p.toString().endsWith(".txt")).sorted().toList()) {
                var chunk = new KbChunk();
                String content = Files.readString(path);
                chunk.setId((long) fixtures.size() + 1);
                chunk.setDocName(path.getFileName().toString());
                chunk.setContent(content);
                chunk.setEmbedding(embedding.toJson(embedding.embed(content)));
                fixtures.add(chunk);
            }
        }
        when(chunks.selectReadyChunks(anyLong(), anyString(), eq(true))).thenReturn(fixtures);
        var retriever = new Retriever(chunks, embedding, new RagProperties());
        var cases = Map.ofEntries(
            Map.entry("北京大学本科生怎么申请缓考？", "本科生缓考"),
            Map.entry("北京大学本科生如何请假？", "本科生请假"),
            Map.entry("北京大学本科生怎样申请休学和复学？", "本科生休学与复学"),
            Map.entry("北京大学本科生成绩单如何办理？", "本科生成绩单办理"),
            Map.entry("北京大学学生证丢失怎么办理补办？", "本科生学生证补办"),
            Map.entry("北京大学校园卡丢失如何挂失补办？", "校园卡挂失与补办"),
            Map.entry("北京大学校园网密码忘了如何重置？", "校园网密码重置"),
            Map.entry("北京大学学生在校外如何使用VPN？", "校外访问与VPN"),
            Map.entry("北京大学本科生怎么办理中期退课？", "本科生中期退课"),
            Map.entry("北京大学如何打印在学证明？", "自助打印在学证明")
        );
        cases.forEach((question, expected) -> assertThat(retriever.search(1L, question, "HYBRID", 3))
            .as(question).extracting(Retriever.ScoredChunk::getDocName)
            .anySatisfy(name -> assertThat(name).contains(expected)));
    }
}
