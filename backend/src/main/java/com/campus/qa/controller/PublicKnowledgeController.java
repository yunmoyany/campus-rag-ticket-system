package com.campus.qa.controller;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.campus.qa.auth.AuthService;
import com.campus.qa.auth.PublicEndpoint;
import com.campus.qa.common.ApiException;
import com.campus.qa.common.Result;
import com.campus.qa.entity.DataCategory;
import com.campus.qa.entity.DataLevel;
import com.campus.qa.service.KnowledgeService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 面向学生端与游客端的只读知识库接口。
 * 严格按数据分级过滤：
 * <ul>
 *   <li>游客：仅可见 PUBLIC（公开）资料；</li>
 *   <li>登录用户（学生/管理员）：可见 PUBLIC + OFFICE（办公信息）；</li>
 *   <li>CORE（核心数据）：任何情况下都不出现在公开资料接口中，不暴露原文与切片。</li>
 * </ul>
 * <p>排序规则：按「问答引用次数 * 3 + 查阅次数」热度降序；冷启动同热度时优先展示校园高频实用指南与制度。
 */
@RestController
@PublicEndpoint
@RequestMapping("/api/kb/public")
@RequiredArgsConstructor
public class PublicKnowledgeController {

    private static final List<String> HOT_TITLES = List.of(
        "学生学籍管理实施办法",
        "2026学年收费目录清单",
        "缓考办理工作流程",
        "图书借阅规则（第三版）",
        "转专业办理流程",
        "学士学位授予工作实施细则",
        "2026年招生章程",
        "学生成绩证明工作流程",
        "奖（助）学金管理办法",
        "学生违纪处分办法"
    );

    private static final List<String> PRACTICAL_KEYWORDS = List.of(
        "选课", "成绩复查", "助学金", "住宿", "收费标准", "借阅", "办事指南", "流程", "招生章程", "校历"
    );

    private final JdbcTemplate db;
    private final AuthService auth;
    private final KnowledgeService knowledge;

    @GetMapping("/documents")
    public Result<?> documents(HttpServletRequest request) {
        boolean guest = isGuest(request);
        String condition = guest
            ? "COALESCE(visibility, 'PUBLIC') = 'PUBLIC'"
            : "COALESCE(visibility, 'PUBLIC') IN ('PUBLIC', 'OFFICE')";
        Map<String, Integer> cites = citationCounts();
        List<Map<String, Object>> rows = db.query(
            "SELECT id, file_name, file_type, chunk_count, char_count, upload_time, visibility, category, source_site, " +
            "COALESCE(view_count, 0) AS view_count " +
            "FROM kb_document WHERE status = 'READY' AND " + condition + " ORDER BY upload_time DESC",
            (rs, n) -> {
                String fileName = rs.getString("file_name");
                String level = DataLevel.of(rs.getString("visibility"));
                String cat = DataCategory.of(rs.getString("category"));
                int viewCount = rs.getInt("view_count");
                int citeCount = cites.getOrDefault(fileName, 0);
                int hotScore = citeCount * 3 + viewCount;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getLong("id"));
                row.put("fileName", fileName);
                row.put("fileType", rs.getString("file_type"));
                row.put("chunkCount", rs.getInt("chunk_count"));
                row.put("charCount", rs.getInt("char_count"));
                row.put("uploadTime", rs.getString("upload_time"));
                row.put("visibility", level);
                row.put("visibilityLabel", DataLevel.labelOf(level));
                row.put("category", cat);
                row.put("categoryLabel", DataCategory.labelOf(cat));
                row.put("sourceSite", rs.getString("source_site"));
                row.put("viewCount", viewCount);
                row.put("citeCount", citeCount);
                row.put("hotScore", hotScore);
                row.put("hasPdf", knowledge.pdfPath(rs.getString("source_site"), fileName) != null);
                return row;
            });
        rows.sort(
            Comparator.<Map<String, Object>>comparingInt(r -> (int) r.get("hotScore")).reversed()
                .thenComparing(Comparator.<Map<String, Object>>comparingInt(
                    r -> commonPriority((String) r.get("fileName"), (String) r.get("category"))).reversed())
                .thenComparing(r -> String.valueOf(r.get("uploadTime")), Comparator.reverseOrder())
        );
        return Result.ok(rows);
    }

    /** 资料对应的 PDF 原件（表格原样版）；按分级校验后以 inline 下发，无原件返回 404。 */
    @GetMapping("/documents/{id}/pdf")
    public ResponseEntity<Resource> pdf(@PathVariable Long id, HttpServletRequest request) throws Exception {
        List<Map<String, Object>> docs = db.queryForList(
            "SELECT status, visibility, file_name, source_site FROM kb_document WHERE id = ?", id);
        if (docs.isEmpty() || !"READY".equals(docs.get(0).get("status"))) {
            throw new ApiException(404, "资料不存在");
        }
        Map<String, Object> row = docs.get(0);
        String level = DataLevel.of((String) row.get("visibility"));
        if (!DataLevel.retrievableFor(isGuest(request)).contains(level)) {
            throw new ApiException(403, "该资料按数据分级规则不可直接查看");
        }
        Path path = knowledge.pdfPath((String) row.get("source_site"), (String) row.get("file_name"));
        if (path == null) throw new ApiException(404, "该资料没有 PDF 原件");
        String name = URLEncoder.encode(path.getFileName().toString(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''" + name)
            .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
            .contentType(MediaType.APPLICATION_PDF)
            .contentLength(Files.size(path))
            .body(new FileSystemResource(path));
    }

    @GetMapping("/documents/{id}/chunks")
    public Result<?> chunks(@PathVariable Long id, HttpServletRequest request) {
        List<Map<String, Object>> docs = db.queryForList(
            "SELECT status, visibility FROM kb_document WHERE id = ?", id);
        if (docs.isEmpty() || !"READY".equals(docs.get(0).get("status"))) {
            throw new ApiException(404, "资料不存在");
        }
        String level = DataLevel.of((String) docs.get(0).get("visibility"));
        if (!DataLevel.retrievableFor(isGuest(request)).contains(level)) {
            throw new ApiException(403, "该资料按数据分级规则不可直接查看");
        }
        try {
            db.update("UPDATE kb_document SET view_count = COALESCE(view_count, 0) + 1 WHERE id = ?", id);
        } catch (Exception ignored) {
            // 统计查阅次数失败不影响正文读取
        }
        List<Map<String, Object>> rows = db.query(
            "SELECT chunk_index, content, char_count FROM kb_chunk WHERE doc_id = ? ORDER BY chunk_index",
            (rs, n) -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("index", rs.getInt("chunk_index"));
                row.put("content", rs.getString("content"));
                row.put("charCount", rs.getInt("char_count"));
                return row;
            }, id);
        return Result.ok(rows);
    }

    private Map<String, Integer> citationCounts() {
        Map<String, Integer> counts = new HashMap<>();
        List<String> payloads;
        try {
            payloads = db.queryForList(
                "SELECT references_json FROM chat_message WHERE references_json IS NOT NULL AND references_json <> '' AND references_json <> '[]'",
                String.class);
        } catch (Exception e) {
            return counts;
        }
        for (String raw : payloads) {
            try {
                JSONArray arr = JSONUtil.parseArray(raw);
                for (int i = 0; i < arr.size(); i++) {
                    JSONObject item = arr.getJSONObject(i);
                    if (item == null) continue;
                    String docName = item.getStr("docName");
                    if (docName != null && !docName.isBlank()) {
                        counts.merge(docName.trim(), 1, Integer::sum);
                    }
                }
            } catch (Exception ignored) {
                // 单条历史引用格式异常不影响其余统计
            }
        }
        return counts;
    }

    /** 冷启动同热度时优先把学生高频实用校园资料排在前面，避免冷门文件占首页。 */
    private int commonPriority(String fileName, String category) {
        String name = fileName == null ? "" : fileName;
        for (int i = 0; i < HOT_TITLES.size(); i++) {
            if (name.contains(HOT_TITLES.get(i))) {
                return 100 - i * 2;
            }
        }
        for (String kw : PRACTICAL_KEYWORDS) {
            if (name.contains(kw)) {
                return 40;
            }
        }
        if ("GUIDE".equals(category) || "FEE".equals(category)) return 20;
        if ("RULE".equals(category) || "ACADEMIC".equals(category)) return 10;
        return 0;
    }

    private boolean isGuest(HttpServletRequest request) {
        if (request == null || request.getCookies() == null) return true;
        String token = null;
        for (Cookie cookie : request.getCookies()) {
            if (AuthService.COOKIE.equals(cookie.getName())) {
                token = cookie.getValue();
                break;
            }
        }
        if (token == null || token.isBlank()) return true;
        try {
            auth.verify(token);
            return false;
        } catch (RuntimeException ignored) {
            return true;
        }
    }
}
