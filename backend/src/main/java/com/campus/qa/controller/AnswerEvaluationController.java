package com.campus.qa.controller;

import com.campus.qa.auth.AdminOnly;
import com.campus.qa.common.ApiException;
import com.campus.qa.common.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 人工评测记录：只汇总人工填写的事实，不把引用覆盖率或用户反馈冒充质量指标。 */
@RestController
@RequestMapping("/api/kb/answer-eval")
@AdminOnly
@RequiredArgsConstructor
public class AnswerEvaluationController {
    private final JdbcTemplate db;

    public record Review(@NotBlank @Size(max = 100) String batchName,
                         @NotBlank @Size(max = 200) String caseLabel,
                         @NotNull @Min(1) @Max(5) Integer answerScore,
                         @NotNull @Min(0) @Max(1000) Integer citationTotal,
                         @NotNull @Min(0) @Max(1000) Integer citationValid,
                         @NotNull Boolean expectedUncovered,
                         @NotNull Boolean refused,
                         @Size(max = 1000) String note) {}

    @PostMapping
    public Result<?> add(@Valid @RequestBody Review body) {
        if (body.citationValid() > body.citationTotal()) throw new IllegalArgumentException("有效引用数不能超过引用总数");
        db.update("INSERT INTO answer_manual_evaluation (batch_name, case_label, answer_score, citation_total, citation_valid, expected_uncovered, refused, note) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            body.batchName().trim(), body.caseLabel().trim(), body.answerScore(), body.citationTotal(), body.citationValid(),
            body.expectedUncovered() ? 1 : 0, body.refused() ? 1 : 0, body.note() == null ? null : body.note().trim());
        return Result.ok();
    }

    @GetMapping
    public Result<?> list(@RequestParam @NotBlank @Size(max = 100) String batch) {
        String name = batch.trim();
        if (name.isEmpty() || name.length() > 100) throw new IllegalArgumentException("评测批次需为1至100字");
        List<Map<String, Object>> rows = db.query("SELECT id, case_label, answer_score, citation_total, citation_valid, expected_uncovered, refused, note, create_time FROM answer_manual_evaluation WHERE batch_name = ? ORDER BY id DESC LIMIT 500", (rs, n) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong(1)); row.put("caseLabel", rs.getString(2)); row.put("answerScore", rs.getInt(3));
            row.put("citationTotal", rs.getInt(4)); row.put("citationValid", rs.getInt(5));
            row.put("expectedUncovered", rs.getInt(6) == 1); row.put("refused", rs.getInt(7) == 1);
            row.put("note", rs.getString(8)); row.put("createTime", rs.getTimestamp(9).toLocalDateTime());
            return row;
        }, name);
        Map<String, Object> stats = db.queryForObject("SELECT COUNT(*), COALESCE(SUM(answer_score),0), COALESCE(SUM(citation_total),0), COALESCE(SUM(citation_valid),0), COALESCE(SUM(CASE WHEN expected_uncovered=1 THEN 1 ELSE 0 END),0), COALESCE(SUM(CASE WHEN expected_uncovered=1 AND refused=1 THEN 1 ELSE 0 END),0) FROM answer_manual_evaluation WHERE batch_name = ?", (rs, n) -> {
            long count = rs.getLong(1), score = rs.getLong(2), citations = rs.getLong(3), valid = rs.getLong(4), uncovered = rs.getLong(5), refused = rs.getLong(6);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("sampleCount", count); result.put("averageScore", count == 0 ? null : (double) score / count);
            result.put("citationTotal", citations); result.put("citationValid", valid); result.put("citationValidity", citations == 0 ? null : (double) valid / citations);
            result.put("uncoveredCount", uncovered); result.put("uncoveredRefused", refused); result.put("refusalAccuracy", uncovered == 0 ? null : (double) refused / uncovered);
            return result;
        }, name);
        return Result.ok(Map.of("rows", rows, "stats", stats));
    }

    @DeleteMapping("/{id}")
    public Result<?> delete(@PathVariable long id) {
        if (db.update("DELETE FROM answer_manual_evaluation WHERE id = ?", id) == 0) throw new ApiException(404, "评测记录不存在");
        return Result.ok();
    }
}
