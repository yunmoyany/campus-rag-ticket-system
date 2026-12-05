package com.campus.qa.controller;
import com.campus.qa.auth.*;
import com.campus.qa.common.Result;
import com.campus.qa.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/accounts")
@AdminOnly
@RequiredArgsConstructor
public class AccountController {
    private final AccountService accounts;
    private final com.campus.qa.service.AccountAuditService audit;
    @GetMapping("/audit") public Result<?> audit(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(required=false) Long userId,@RequestParam(required=false) Long operatorId,@RequestParam(required=false) String action) {
        return Result.ok(audit.list(page,size,userId,operatorId,action));
    }
    @GetMapping public Result<?> list(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(defaultValue="") String keyword,@RequestParam(required=false) String role,
            @RequestParam(required=false) Integer status,HttpServletRequest request) {
        return Result.ok(accounts.list(CurrentUser.get(request).getId(),page,size,keyword,role,status));
    }
    public record Create(@NotBlank @Size(max=50) String username,@NotBlank @Size(min=10,max=72) String password,
                         @NotBlank @Size(max=50) String realName,@Size(max=50) String dept,@NotBlank String role) {}
    @PostMapping public Result<?> create(@Valid @RequestBody Create body,HttpServletRequest request) {
        return Result.ok(accounts.create(CurrentUser.get(request).getId(),body.username(),body.password(),body.realName(),body.dept(),body.role()));
    }
    public record Edit(@NotBlank @Size(max=50) String realName,@Size(max=50) String dept,@NotBlank String role,@NotNull @Min(0) @Max(1) Integer status) {}
    @PutMapping("/{id}") public Result<?> edit(@PathVariable Long id,@Valid @RequestBody Edit body,HttpServletRequest request) {
        return Result.ok(accounts.update(CurrentUser.get(request).getId(),id,body.realName(),body.dept(),body.role(),body.status()));
    }
    public record Confirm(@NotNull Boolean confirmed) {}
    @PostMapping("/{id}/recovery-code") public Result<?> issue(@PathVariable Long id,@Valid @RequestBody Confirm body,HttpServletRequest request) {
        return Result.ok(accounts.issueRecovery(CurrentUser.get(request).getId(),id,Boolean.TRUE.equals(body.confirmed())));
    }
}
