package com.campus.qa.service.rag;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 多格式文档解析回归测试：纯文本编码、Markdown、DOCX 表格与白名单。 */
class DocumentParserTest {

    @TempDir
    Path tempDir;

    private final DocumentParser parser = new DocumentParser();

    @Test
    void parsesUtf8TextWithBom() throws Exception {
        Path file = tempDir.resolve(" Campus guide.txt");
        byte[] body = "校园卡补办指南\n需携带学生证".getBytes(StandardCharsets.UTF_8);
        Files.write(file, ByteBuffer.allocate(3 + body.length).put(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}).put(body).array());

        var pages = parser.parsePages(file.toString());
        assertThat(pages).hasSize(1);
        assertThat(pages.get(0).pageNo()).isNull();
        assertThat(pages.get(0).text()).contains("校园卡补办指南", "需携带学生证").doesNotContain("\uFEFF");
    }

    @Test
    void parsesGbkText() throws Exception {
        Path file = tempDir.resolve("library.md");
        Files.writeString(file, "", StandardCharsets.UTF_8);
        Files.write(file, "# 开放时间\n图书馆 08:00-22:00".getBytes(Charset.forName("GBK")));

        assertThat(parser.parsePages(file.toString()).get(0).text()).contains("图书馆 08:00-22:00");
    }

    @Test
    void parsesDocxParagraphsAndTables() throws Exception {
        Path file = tempDir.resolve("rules.docx");
        try (XWPFDocument doc = new XWPFDocument(); var out = Files.newOutputStream(file)) {
            doc.createParagraph().createRun().setText("借阅规则");
            var table = doc.createTable(1, 2);
            table.getRow(0).getCell(0).setText("借阅期限");
            table.getRow(0).getCell(1).setText("30天");
            doc.write(out);
        }

        var text = parser.parsePages(file.toString()).get(0).text();
        assertThat(text).contains("借阅规则", "借阅期限", "30天");
    }

    @Test
    void rejectsUnsupportedExtension() throws Exception {
        Path file = tempDir.resolve("data.xlsx");
        Files.writeString(file, "id,name", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parsePages(file.toString()))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("不支持的文档格式");
    }

    @Test
    void exposedWhitelistMatchesUploadContract() {
        assertThat(DocumentParser.isSupported("TXT")).isTrue();
        assertThat(DocumentParser.isSupported("md")).isTrue();
        assertThat(DocumentParser.isSupported("pdf")).isTrue();
        assertThat(DocumentParser.isSupported("doc")).isTrue();
        assertThat(DocumentParser.isSupported("DOCX")).isTrue();
        assertThat(DocumentParser.isSupported("xlsx")).isFalse();
        assertThat(DocumentParser.isSupported(null)).isFalse();
    }
}
