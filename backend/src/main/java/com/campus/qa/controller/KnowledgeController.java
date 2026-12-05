package com.campus.qa.controller;
import com.campus.qa.common.Result;
import com.campus.qa.service.CategoryService;
import com.campus.qa.service.KnowledgeService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;
@RestController
@com.campus.qa.auth.AdminOnly
@RequestMapping("/api/kb")
@RequiredArgsConstructor
public class KnowledgeController {
    private final KnowledgeService knowledge;
    private final CategoryService categoryService;
    @GetMapping("/documents") public Result<?> documents() {
        return Result.ok(knowledge.listDocuments().stream().map(knowledge::forDisplay).toList());
    }
    /**
     * 上传资料。visibility 可选，默认 PUBLIC：
     * PUBLIC 公开 / OFFICE 办公信息（仅登录可见）/ CORE 核心数据（不参与问答，只走工单）。
     * category 为内容分类代码，site 为来源单位，均可省略。
     */
    @PostMapping("/upload") public Result<?> upload(@RequestParam("file") MultipartFile file,
                                                   @RequestParam(value = "visibility", required = false) String visibility,
                                                   @RequestParam(value = "category", required = false) String category,
                                                   @RequestParam(value = "site", required = false) String site,
                                                   @RequestParam(value = "categoryId", required = false) Long categoryId) throws Exception {
        var doc = knowledge.forDisplay(knowledge.upload(file, visibility, site, category, categoryId));
        return Result.ok("已接收文件，请查看处理状态",doc);
    }
    /** 内容分类字典（固定值），前端下拉直接使用，避免两边硬编码漂移。 */
    @GetMapping("/meta-options")
    public Result<?> metaOptions() {
        var levels = java.util.Arrays.stream(com.campus.qa.entity.DataLevel.values())
            .map(l -> java.util.Map.of("code", l.code(), "label", l.label())).toList();
        var categories = java.util.Arrays.stream(com.campus.qa.entity.DataCategory.values())
            .map(c -> java.util.Map.of("code", c.code(), "label", c.label())).toList();
        return Result.ok(java.util.Map.of("levels", levels, "categories", categories));
    }
    @GetMapping("/documents/{id}/chunks") public Result<?> chunks(@PathVariable Long id) { return Result.ok(knowledge.listChunks(id)); }
    /** 资料正文预览（读原文件，缺失时回退切片），供资料管理页"查看"使用。 */
    @GetMapping("/documents/{id}/text") public Result<?> text(@PathVariable Long id) { return Result.ok(knowledge.documentText(id)); }
    /**
     * 资料的 PDF 原件流（表格原样版），供资料管理"PDF 原样"查看直接内嵌渲染。
     * 没有 PDF 原件时返回 404，前端回退到文本查看。
     */
    @GetMapping("/documents/{id}/pdf")
    public ResponseEntity<Resource> pdf(@PathVariable Long id) throws Exception {
        Path p = knowledge.documentPdf(id);
        String name = URLEncoder.encode(p.getFileName().toString(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''" + name)
            .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
            .contentType(MediaType.APPLICATION_PDF)
            .contentLength(Files.size(p))
            .body(new FileSystemResource(p));
    }
    @DeleteMapping("/documents/{id}") public Result<?> delete(@PathVariable Long id) throws Exception { knowledge.deleteDocument(id); return Result.ok(); }
    @PostMapping("/documents/{id}/reindex") public Result<?> reindex(@PathVariable Long id) { knowledge.reindex(id); return Result.ok(); }
    public record Visibility(@NotBlank String visibility) {}
    /** 调整资料分级，立即影响检索可见性，无需重建索引。 */
    @PatchMapping("/documents/{id}/visibility")
    public Result<?> updateVisibility(@PathVariable Long id, @Valid @RequestBody Visibility body) {
        return Result.ok(knowledge.forDisplay(knowledge.updateVisibility(id, body.visibility())));
    }
    public record Meta(@NotBlank String visibility, String category, String site, Long categoryId) {}
    /** 同时设置分级、分类与来源单位（分类优先用 categoryId）。 */
    @PatchMapping("/documents/{id}/meta")
    public Result<?> updateMeta(@PathVariable Long id, @Valid @RequestBody Meta body) {
        return Result.ok(knowledge.forDisplay(knowledge.updateMeta(id, body.visibility(), body.category(), body.site(), body.categoryId())));
    }
    public record ArchiveRequest(boolean archived) {}
    /** 归档或恢复资料：归档后从前台公开资料与问答检索中隐藏，保留历史留档。 */
    @PatchMapping("/documents/{id}/archive")
    public Result<?> updateArchive(@PathVariable Long id, @RequestBody ArchiveRequest body) {
        return Result.ok(knowledge.forDisplay(knowledge.updateArchiveStatus(id, body != null && body.archived())));
    }
    public record BatchRequest(@NotEmpty @Size(max = 200) List<Long> ids,
                               @NotBlank String action,
                               String visibility,
                               Long categoryId,
                               String site) {}
    /** 批量操作资料：改分级、改分类/部门、重建索引或删除。 */
    @PostMapping("/documents/batch")
    public Result<?> batch(@Valid @RequestBody BatchRequest body) {
        return Result.ok(knowledge.batchOperate(body.ids(), body.action(), body.visibility(), body.categoryId(), body.site()));
    }

    // ---------------- 分类管理（分类是数据，可改名、排序、增删） ----------------

    @GetMapping("/categories") public Result<?> categories() { return Result.ok(categoryService.list()); }
    public record CategoryBody(String name, String description, Integer sortNo) {}
    @PostMapping("/categories") public Result<?> createCategory(@Valid @RequestBody CategoryBody body) {
        return Result.ok(categoryService.create(body.name(), body.description(), body.sortNo()));
    }
    @PutMapping("/categories/{id}") public Result<?> updateCategory(@PathVariable Long id, @Valid @RequestBody CategoryBody body) {
        return Result.ok(categoryService.update(id, body.name(), body.description(), body.sortNo()));
    }
    /** 删除分类；分类下还有资料时必须带 reassignTo 指定迁移目标。 */
    @DeleteMapping("/categories/{id}")
    public Result<?> deleteCategory(@PathVariable Long id,
                                    @RequestParam(value = "reassignTo", required = false) Long reassignTo) {
        return Result.ok(categoryService.delete(id, reassignTo));
    }
    public record Search(@NotBlank @Size(max=2000) String question, @Pattern(regexp="VECTOR|KEYWORD|HYBRID|BM25_RRF") String strategy,
                         @Min(1) @Max(20) Integer topK,
                         @Pattern(regexp="ALL|PUBLIC|OFFICE|CORE", message="分级筛选只能是 ALL、PUBLIC、OFFICE 或 CORE") String level) {}
    @PostMapping("/search-test") public Result<?> search(@Valid @RequestBody Search body) {
        return Result.ok(knowledge.searchTest(body.question(),body.strategy()==null ? "VECTOR" : body.strategy(),
            body.topK(), body.level()));
    }
    /** 同题四路对比：一次返回 HYBRID / VECTOR / KEYWORD / BM25_RRF 检索结果与耗时。 */
    @PostMapping("/search-compare") public Result<?> searchCompare(@Valid @RequestBody Search body) {
        return Result.ok(knowledge.searchCompare(body.question(), body.topK(), body.level()));
    }
}
