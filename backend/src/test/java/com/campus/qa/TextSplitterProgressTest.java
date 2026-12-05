package com.campus.qa;
import com.campus.qa.service.rag.TextSplitter;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class TextSplitterProgressTest {
    final TextSplitter splitter = new TextSplitter();
    @Test void largeOverlapCannotLoopAtAnAlignedSentenceBoundary() {
        String text = "甲".repeat(99) + "。" + "乙".repeat(150) + "尾部标记";
        var chunks = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> splitter.splitOverlap(text, 100, 80));
        assertThat(chunks.get(chunks.size() - 1)).endsWith("尾部标记");
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.length()).isLessThanOrEqualTo(100));
    }
    @Test void largeOverlapCannotSilentlyDiscardTheTail() {
        String text = "甲".repeat(59) + "。" + "乙".repeat(80) + "。" + "丙".repeat(100) + "结尾";
        var chunks = splitter.splitOverlap(text, 100, 80);
        assertThat(chunks.get(chunks.size() - 1)).endsWith("结尾");
    }
    @Test void nonPositiveChunkSizeCannotStartAnInfiniteLoop() {
        assertThatThrownBy(() -> splitter.splitFixed("资料内容", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> splitter.splitByParagraph("资料内容", -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> splitter.splitOverlap("资料内容", 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void excessiveOverlapCannotAllocateUnlimitedChunks() {
        assertThatThrownBy(() -> splitter.splitOverlap("甲".repeat(10000), 100, 99))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("片段过多");
        assertThatThrownBy(() -> splitter.splitByParagraph("甲。".repeat(6000), 1))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("片段过多");
    }
}
