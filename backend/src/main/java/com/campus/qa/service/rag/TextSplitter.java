package com.campus.qa.service.rag;

import com.campus.qa.entity.KbChunk;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ★ 文本切分器 —— 本课题的实验变量之一
 *
 * 提供三种切分策略，用于对比实验（论文实验一）：
 *
 *  1. FIXED     —— 固定长度切分，无重叠。实现简单，但容易把句子/表格切断。
 *  2. PARAGRAPH —— 按段落（空行）切分，超长段落再按句号二级切分。语义完整，但块长差异大。
 *  3. OVERLAP   —— 固定长度 + 重叠滑窗（默认）。缓解边界信息丢失，代价是冗余存储。
 *
 * 不同切分策略的效果需用人工标注用例测量。
 */
@Slf4j
@Component
public class TextSplitter {
    public static final int MAX_CHUNKS = 5000;
    private void addChunk(List<String> chunks, String text) {
        if (chunks.size() >= MAX_CHUNKS) throw new IllegalArgumentException("切分片段过多，请减小重叠或拆分资料后上传");
        chunks.add(text);
    }

    public static final String FIXED     = "FIXED";
    public static final String PARAGRAPH = "PARAGRAPH";
    public static final String OVERLAP   = "OVERLAP";

    /** 句子边界：中文句号、问号、叹号、分号、换行 */
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[。！？；\\n])");

    /**
     * 统一入口
     *
     * @param text          待切分的纯文本
     * @param strategy      FIXED / PARAGRAPH / OVERLAP
     * @param chunkSize     块大小（字符数）
     * @param chunkOverlap  重叠大小（字符数），仅 OVERLAP 使用
     * @return 切分后的文本块列表（顺序即 chunk_index）
     */
    public List<String> split(String text, String strategy, int chunkSize, int chunkOverlap) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        // 统一换行符，压缩连续空白，去掉首尾空白
        String normalized = text.replace("\r\n", "\n")
                                .replace("\r", "\n")
                                .replaceAll("[ \\t]+", " ")
                                .trim();

        return switch (strategy == null ? OVERLAP : strategy.toUpperCase()) {
            case FIXED     -> splitFixed(normalized, chunkSize);
            case PARAGRAPH -> splitByParagraph(normalized, chunkSize);
            default        -> splitOverlap(normalized, chunkSize, chunkOverlap);
        };
    }

    // ---------------------------------------------------------------
    // 策略一：固定长度切分
    // ---------------------------------------------------------------

    /**
     * 每 chunkSize 个字符切一刀，不做任何边界对齐。
     * 缺点：可能把"补考申请流程为"切成"补考申请流" + "程为..."，
     *       导致检索到半个句子，生成质量下降。
     */
    public List<String> splitFixed(String text, int chunkSize) {
        if (chunkSize < 1) throw new IllegalArgumentException("切分长度必须大于0");
        List<String> chunks = new ArrayList<>();
        int len = text.length();
        for (int start = 0; start < len; start += chunkSize) {
            int end = Math.min(start + chunkSize, len);
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) {
                addChunk(chunks, piece);
            }
        }
        return chunks;
    }

    // ---------------------------------------------------------------
    // 策略二：按段落切分（带二级切分）
    // ---------------------------------------------------------------

    /**
     * 先按空行切段落；段落超过 chunkSize 时，按句子边界累积切分。
     * 优点：语义完整。缺点：块长度不均，过长的块会引入噪声，过短的块信息量不足。
     */
    public List<String> splitByParagraph(String text, int chunkSize) {
        if (chunkSize < 1) throw new IllegalArgumentException("切分长度必须大于0");
        List<String> chunks = new ArrayList<>();
        // 按一个或多个空行切段
        String[] paragraphs = text.split("\n\\s*\n");

        for (String para : paragraphs) {
            String p = para.trim();
            if (p.isEmpty()) {
                continue;
            }
            if (p.length() <= chunkSize) {
                addChunk(chunks, p);
            } else {
                // 超长段落：按句子边界累积，尽量填满 chunkSize
                for (String piece : splitBySentence(p, chunkSize)) addChunk(chunks, piece);
            }
        }
        return chunks;
    }

    /**
     * 按句子边界累积切分（PARAGRAPH 策略的二级切分）
     */
    private List<String> splitBySentence(String text, int chunkSize) {
        List<String> chunks = new ArrayList<>();
        String[] sentences = SENTENCE_END.split(text);
        StringBuilder buffer = new StringBuilder();

        for (String s : sentences) {
            if (s.isBlank()) {
                continue;
            }
            // 加上这句会超长，且 buffer 已有内容 → 先落盘
            if (buffer.length() + s.length() > chunkSize && buffer.length() > 0) {
                addChunk(chunks, buffer.toString().trim());
                buffer.setLength(0);
            }
            // 单句本身超过 chunkSize，硬切
            if (s.length() > chunkSize) {
                if (buffer.length() > 0) {
                    addChunk(chunks, buffer.toString().trim());
                    buffer.setLength(0);
                }
                for (String piece : splitFixed(s, chunkSize)) addChunk(chunks, piece);
            } else {
                buffer.append(s);
            }
        }
        if (buffer.length() > 0) {
            addChunk(chunks, buffer.toString().trim());
        }
        return chunks;
    }

    // ---------------------------------------------------------------
    // 策略三：重叠滑窗切分（默认）
    // ---------------------------------------------------------------

    /**
     * 固定长度切分，但相邻块之间有 chunkOverlap 个字符的重叠。
     *
     * 重叠的作用：当答案跨越两个块的边界时（例如"申请条件"在块 3 末尾、
     * "申请材料"在块 4 开头），无重叠会导致两个块都答不完整；
     * 有重叠则至少有一个块同时包含两部分信息。
     *
     * 另外做了句子边界对齐优化：如果切点附近有句号，就把切点挪到句号后，
     * 避免切出半个句子。
     */
    public List<String> splitOverlap(String text, int chunkSize, int chunkOverlap) {
        if (chunkSize < 1) throw new IllegalArgumentException("切分长度必须大于0");
        if (chunkOverlap < 0) {
            chunkOverlap = 0;
        }
        if (chunkOverlap >= chunkSize) {
            // 防止死循环
            chunkOverlap = chunkSize / 4;
        }

        List<String> chunks = new ArrayList<>();
        int len = text.length();
        int start = 0;

        while (start < len) {
            int end = Math.min(start + chunkSize, len);
            end = alignToSentence(text, start, end, chunkSize);
            // Sentence alignment must not consume the whole forward step.
            if (end < len && end - start <= chunkOverlap) end = Math.min(start + chunkSize, len);
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) {
                addChunk(chunks, piece);
            }
            if (end >= len) {
                break;
            }
            start = end - chunkOverlap;
        }
        return chunks;
    }

    /**
     * 句子边界对齐：在 [start, end] 区间末尾往回找最近的句末标点，
     * 找到了就把切点移到它后面（且不能小于 chunkSize 的一半，防止块过短）。
     */
    private int alignToSentence(String text, int start, int end, int chunkSize) {
        if (end >= text.length()) {
            return end;
        }
        int minAcceptable = start + chunkSize / 2;
        for (int i = end; i > minAcceptable; i--) {
            char c = text.charAt(i - 1);
            if (c == '。' || c == '！' || c == '？' || c == '；' || c == '\n') {
                return i;
            }
        }
        return end;
    }

    // ---------------------------------------------------------------
    // 工具方法
    // ---------------------------------------------------------------

    /**
     * 切分并组装成 KbChunk 列表（不含向量，向量由 EmbeddingService 填充）
     */
    public List<KbChunk> splitToChunks(String text, Long kbId, Long docId,
                                       String strategy, int chunkSize, int chunkOverlap) {
        List<String> pieces = split(text, strategy, chunkSize, chunkOverlap);
        List<KbChunk> result = new ArrayList<>(pieces.size());
        for (int i = 0; i < pieces.size(); i++) {
            String content = pieces.get(i);
            KbChunk chunk = new KbChunk();
            chunk.setKbId(kbId);
            chunk.setDocId(docId);
            chunk.setChunkIndex(i);
            chunk.setContent(content);
            chunk.setCharCount(content.length());
            result.add(chunk);
        }
        log.debug("切分完成: strategy={}, size={}, overlap={}, 输入 {} 字 -> 输出 {} 块",
                strategy, chunkSize, chunkOverlap, text.length(), result.size());
        return result;
    }
}
