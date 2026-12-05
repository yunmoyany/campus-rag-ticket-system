package com.campus.qa.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 示例问题目录：按「已入库的文件名」查出前端欢迎页要展示的推荐问题。
 *
 * 问题来源可以有多份资源文件，按文件名合并：
 *   graduation-demo.json      早期「北京大学」演示资料
 *   knowledge-suggestions.json 当前线上「武汉文理学院」公开资料（换学校时只改这份 JSON，不动代码）
 *
 * 匹配规则：文件名必须与 kb_document.file_name 完全一致；一份资料都没匹配上时返回空列表，
 * 前端据此隐藏推荐区（而不是显示一堆问不出答案的问题）。
 */
@Component
public class DemoKnowledgeCatalog {
    public record Document(String fileName, List<String> questions, String content) {}
    public record Catalog(String notice, List<Document> documents) {}

    private static final List<String> RESOURCES = List.of(
            "graduation-demo.json",
            "knowledge-suggestions.json");

    private final Catalog catalog;

    public DemoKnowledgeCatalog(ObjectMapper json) throws IOException {
        var merged = new ArrayList<Document>();
        String notice = null;
        for (String resource : RESOURCES) {
            var stream = new ClassPathResource(resource).getInputStream();
            try (InputStream input = stream) {
                var part = json.readValue(input, Catalog.class);
                if (part == null || part.documents() == null) continue;
                if (notice == null) notice = part.notice();
                merged.addAll(part.documents());
            }
        }
        catalog = new Catalog(notice, List.copyOf(merged));
    }

    public List<String> questionsFor(Set<String> fileNames) {
        return catalog.documents().stream()
                .filter(d -> d.fileName() != null && fileNames.contains(d.fileName()))
                .flatMap(d -> d.questions() == null ? Stream.<String>empty() : d.questions().stream())
                .filter(q -> q != null && !q.isBlank())
                .toList();
    }

    /** 供排查用：当前登记了多少份资料、多少个问题 */
    public String describe() {
        int questions = catalog.documents().stream()
                .mapToInt(d -> d.questions() == null ? 0 : d.questions().size()).sum();
        return "示例问题目录：%d 份资料 / %d 个问题".formatted(catalog.documents().size(), questions);
    }
}
