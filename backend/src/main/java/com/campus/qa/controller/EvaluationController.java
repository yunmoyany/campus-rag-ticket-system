package com.campus.qa.controller;

import com.campus.qa.common.Result;
import com.campus.qa.service.RetrievalEvaluationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@com.campus.qa.auth.AdminOnly
@RequestMapping("/api/kb/eval")
@RequiredArgsConstructor
public class EvaluationController {
    private final RetrievalEvaluationService evaluation;

    public record RunCase(@NotBlank(message = "评估问题不能为空") @Size(max = 2000) String question,
                          @NotNull(message = "缺少 expectedChunkId") Long expectedChunkId) {}

    public record Run(@NotBlank(message = "请选择检索策略")
                      @Pattern(regexp = "VECTOR|KEYWORD|HYBRID|BM25_RRF", message = "不支持该检索策略") String strategy,
                      @Min(1) @Max(20) Integer topK,
                      @NotEmpty(message = "请至少提供一条评估用例")
                      @Size(max = 100, message = "单次最多评估100条用例")
                      List<@NotNull(message = "评估用例不能为空") @Valid RunCase> cases) {}

    @PostMapping("/run")
    public Result<?> run(@Valid @RequestBody Run body) {
        var cases = body.cases().stream()
            .map(item -> new RetrievalEvaluationService.Case(item.question(), item.expectedChunkId()))
            .toList();
        return Result.ok(evaluation.run(body.strategy(), body.topK(), cases));
    }

    @GetMapping("/stats")
    public Result<?> stats() {
        return Result.ok(evaluation.stats());
    }

    @GetMapping("/logs")
    public Result<?> logs(@RequestParam(required = false) String strategy,
                          @RequestParam(defaultValue = "50") int limit) {
        return Result.ok(evaluation.logs(strategy, limit));
    }
}
