package com.campus.qa.controller;
import com.campus.qa.auth.CurrentUser;
import com.campus.qa.common.Result;
import com.campus.qa.service.TicketService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/ticket")
@RequiredArgsConstructor
public class TicketController {
    private final TicketService tickets;
    public record Create(String title, String content, Long messageId) {}
    public record Reply(@NotBlank(message="请输入回复") @Size(max=10000) String content, boolean resolve) {}
    public record Deposit(@NotBlank @Size(max=100) String title, @NotBlank @Size(max=10000) String content,
                          @AssertTrue(message="请确认已去除个人信息，并适合公开复用") boolean confirmed) {}
    @PostMapping public Result<?> create(@RequestBody Create body, HttpServletRequest req) {
        return Result.ok(tickets.create(CurrentUser.get(req).getId(),body.title(),body.content(),body.messageId()));
    }
    @GetMapping public Result<?> list(@RequestParam(required=false) String status, HttpServletRequest req) {
        return Result.ok(tickets.list(CurrentUser.get(req),status));
    }
    @GetMapping("/{id}") public Result<?> detail(@PathVariable Long id,HttpServletRequest req) { return Result.ok(tickets.detail(id,CurrentUser.get(req))); }
    @GetMapping("/page") public Result<?> page(@RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="20") int size, @RequestParam(required=false) String status,
            @RequestParam(required=false) String keyword, HttpServletRequest req) {
        return Result.ok(tickets.page(CurrentUser.get(req), status, keyword, page, size));
    }
    @com.campus.qa.auth.AdminOnly
    public record Rate(@Min(1) @Max(5) int rating, @Size(max=500) String comment) {}

    /** 学生对已解决工单评价，只有工单所属学生本人可评。 */
    @PostMapping("/{id}/rate") public Result<?> rate(@PathVariable Long id,@Valid @RequestBody Rate body,HttpServletRequest req) {
        return Result.ok(tickets.rate(id,CurrentUser.get(req),body.rating(),body.comment()));
    }

    /** 学生关闭自己的工单；已关闭的重复调用幂等返回。 */
    @PostMapping("/{id}/close") public Result<?> close(@PathVariable Long id,HttpServletRequest req) {
        return Result.ok(tickets.close(id,CurrentUser.get(req)));
    }

    @PostMapping("/admin/{id}/start") public Result<?> start(@PathVariable Long id,HttpServletRequest req) { return Result.ok(tickets.start(id,CurrentUser.get(req))); }
    @com.campus.qa.auth.AdminOnly
    @PostMapping("/admin/{id}/reply") public Result<?> reply(@PathVariable Long id,@Valid @RequestBody Reply body,HttpServletRequest req) {
        return Result.ok(tickets.reply(id,CurrentUser.get(req),body.content(),body.resolve()));
    }
    @com.campus.qa.auth.AdminOnly
    @PostMapping("/admin/{id}/deposit") public Result<?> deposit(@PathVariable Long id,@Valid @RequestBody Deposit body,HttpServletRequest req) {
        return Result.ok(tickets.deposit(id,CurrentUser.get(req),body.title(),body.content()));
    }
}

