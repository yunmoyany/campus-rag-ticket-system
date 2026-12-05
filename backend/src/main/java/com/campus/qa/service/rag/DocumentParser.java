package com.campus.qa.service.rag;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 文档解析器：UTF-8/GBK 文本（TXT、MD）、文字版 PDF、Word（DOC、DOCX）。
 * 解析结果按页组织；无页概念的格式使用单个 pageNo=null 的片段。
 */
@Component
public class DocumentParser {
    /** 上传白名单的唯一来源，KnowledgeService 与接口文档与之保持一致。 */
    public static final Set<String> SUPPORTED_EXTENSIONS = Set.of("txt", "md", "pdf", "doc", "docx");
    private static final int MAX_CHARS = 1_000_000;
    private static final int MAX_PDF_PAGES = 300;
    private static final Charset GBK = Charset.forName("GBK");

    public record PageText(String text, Integer pageNo) {}

    public static boolean isSupported(String ext) {
        return ext != null && SUPPORTED_EXTENSIONS.contains(ext.toLowerCase(Locale.ROOT));
    }

    public static String extension(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        return dot < 0 || dot == fileName.length() - 1 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public List<PageText> parsePages(String filePath) {
        Path file = Paths.get(filePath);
        String ext = extension(file.getFileName().toString());
        return switch (ext) {
            case "txt", "md" -> parseText(file, ext);
            case "pdf" -> parsePdf(file);
            case "docx" -> parseDocx(file);
            case "doc" -> parseDoc(file);
            default -> throw new IllegalArgumentException("不支持的文档格式：" + ext);
        };
    }

    private List<PageText> parseText(Path file, String ext) {
        try {
            String text = clean(decode(Files.readAllBytes(file)));
            checkSize(text.length());
            return List.of(new PageText(text, null));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException(ext.toUpperCase(Locale.ROOT) + "读取失败，请确认文件未损坏", e);
        }
    }

    /** 校园资料常见 UTF-8 与 Windows 中文 GBK 两种编码，优先按 UTF-8 严格解码。 */
    private String decode(byte[] bytes) {
        try {
            return strictDecode(bytes, StandardCharsets.UTF_8);
        } catch (CharacterCodingException ignored) {
            // 继续尝试 GBK
        }
        try {
            return strictDecode(bytes, GBK);
        } catch (CharacterCodingException ignored) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private String strictDecode(byte[] bytes, Charset charset) throws CharacterCodingException {
        return charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString();
    }

    private List<PageText> parsePdf(Path file) {
        try (PDDocument doc = Loader.loadPDF(file.toFile())) {
            if (doc.getNumberOfPages() > MAX_PDF_PAGES) throw new IllegalArgumentException("PDF不能超过300页");
            List<PageText> pages = new ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            int chars = 0;
            for (int page = 1; page <= doc.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = clean(stripper.getText(doc));
                chars += text.length();
                checkSize(chars);
                pages.add(new PageText(text, page));
            }
            return pages;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("PDF解析失败，请确认文件未加密且包含文字层", e);
        }
    }

    private List<PageText> parseDocx(Path file) {
        try (InputStream in = Files.newInputStream(file); XWPFDocument doc = new XWPFDocument(in)) {
            StringBuilder sb = new StringBuilder();
            doc.getParagraphs().stream()
                .map(p -> p.getText())
                .filter(t -> t != null && !t.isBlank())
                .forEach(t -> sb.append(t.strip()).append('\n'));
            for (XWPFTable table : doc.getTables()) {
                for (var row : table.getRows()) {
                    StringBuilder line = new StringBuilder();
                    for (XWPFTableCell cell : row.getTableCells()) {
                        String value = cell.getText();
                        if (value != null && !value.isBlank()) {
                            if (line.length() > 0) line.append(" | ");
                            line.append(value.strip().replace('\n', ' '));
                        }
                    }
                    if (line.length() > 0) sb.append(line).append('\n');
                }
            }
            String text = clean(sb.toString());
            checkSize(text.length());
            return List.of(new PageText(text, null));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("DOCX解析失败，请确认文件未加密且未损坏", e);
        }
    }

    private List<PageText> parseDoc(Path file) {
        try (InputStream in = Files.newInputStream(file); HWPFDocument doc = new HWPFDocument(in)) {
            WordExtractor extractor = new WordExtractor(doc);
            String text = clean(extractor.getText());
            checkSize(text.length());
            return List.of(new PageText(text, null));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("DOC解析失败，请确认文件未加密且未损坏", e);
        }
    }

    private void checkSize(int chars) {
        if (chars > MAX_CHARS) throw new IllegalArgumentException("文档文字量过大，请拆分后上传");
    }

    private String clean(String text) {
        return text.replace("\uFEFF", "").replace("\r\n", "\n").replace("\r", "\n")
            .replaceAll("\n{3,}", "\n\n").replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "").trim();
    }
}
