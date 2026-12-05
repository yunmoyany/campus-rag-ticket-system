package com.campus.qa.controller;
import com.campus.qa.common.Result;
import com.campus.qa.service.ModelDiagnosticService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
@RestController
@com.campus.qa.auth.AdminOnly
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {
    private final ModelDiagnosticService models;
    @GetMapping("/status") public Result<?> status() { return Result.ok(models.status()); }
    @PostMapping("/check-models") public Result<?> check() { return Result.ok(models.check()); }
}

