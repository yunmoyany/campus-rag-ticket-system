package com.campus.qa.controller;
import com.campus.qa.auth.*;
import com.campus.qa.common.Result;
import com.campus.qa.entity.SysUser;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService auth;
    private final com.campus.qa.service.AccountService accounts;
    private final PublicAuthLimiter limiter;
    @Value("${app.demo:false}") private boolean demo;
    @Value("${app.embedding.local:${app.demo:false}}") private boolean localEmbedding;
    @Value("${app.cookie-secure:false}") private boolean secure;
    public record LoginRequest(@NotBlank(message="请输入账号") @Size(max=50) String username,
                               @NotBlank(message="请输入密码") @Size(max=100) String password, Boolean remember) {}
    @GetMapping("/info") public Result<?> info() {
        return Result.ok(Map.of("demo", demo, "localEmbedding", localEmbedding, "name", "校园咨询服务"));
    }
    @PostMapping("/login") public Result<?> login(@Valid @RequestBody LoginRequest body, HttpServletResponse response) {
        SysUser user = auth.login(body.username().trim(), body.password());
        auth.cleanExpiredSessions();
        boolean remember = Boolean.TRUE.equals(body.remember());
        int age = remember ? AuthService.REMEMBER_SESSION_SECONDS : AuthService.DEFAULT_SESSION_SECONDS;
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(auth.token(user, remember), age));
        return Result.ok(profile(user));
    }
    @GetMapping("/me") public Result<?> me(HttpServletRequest request) { return Result.ok(profile(CurrentUser.get(request))); }
    @PostMapping("/logout") public Result<?> logout(HttpServletRequest request, HttpServletResponse response) {
        auth.logout((String) request.getAttribute(AuthService.REQUEST_TOKEN));
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", 0)); return Result.ok();
    }
    public record PasswordChange(@NotBlank @Size(max=100) String oldPassword,
                                 @NotBlank @Size(min=10,max=72) String newPassword) {}
    public record Registration(@NotBlank @Size(max=50) String username,
                               @NotBlank @Size(min=10,max=72) String password,
                               @NotBlank @Size(max=50) String realName, @Size(max=50) String dept) {}
    @PostMapping("/register") public Result<?> register(@Valid @RequestBody Registration body, HttpServletRequest request) {
        limiter.check("register",request.getRemoteAddr());
        return Result.ok(accounts.register(body.username(),body.password(),body.realName(),body.dept()));
    }
    public record RecoveryPassword(@NotBlank @Size(max=50) String username,
                                   @NotBlank @Size(max=100) String recoveryCode,
                                   @NotBlank @Size(min=10,max=72) String newPassword) {}
    @PostMapping("/recover") public Result<?> recover(@Valid @RequestBody RecoveryPassword body, HttpServletRequest request, HttpServletResponse response) {
        limiter.check("recover",request.getRemoteAddr());
        accounts.reset(body.username(),body.recoveryCode(),body.newPassword());
        // Other identities' browser sessions are not changed by a public recovery request.
        return Result.ok("密码已重置，恢复码已作废，请重新登录",null);
    }
    public record RecoveryProof(@NotBlank @Size(max=100) String password) {}
    @PostMapping("/recovery-code") public Result<?> recoveryCode(@Valid @RequestBody RecoveryProof body,HttpServletRequest request) {
        limiter.check("recovery-code",request.getRemoteAddr());
        return Result.ok(accounts.ownRecovery(CurrentUser.get(request).getId(),body.password()));
    }
    @PostMapping("/password") public Result<?> password(@Valid @RequestBody PasswordChange body,
            HttpServletRequest request, HttpServletResponse response) {
        auth.changePassword(CurrentUser.get(request).getId(), body.oldPassword(), body.newPassword());
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", 0));
        return Result.ok("密码已修改，请重新登录", null);
    }
    private Map<String,Object> profile(SysUser user) {
        return Map.of("id", user.getId(), "username", user.getUsername(), "realName", user.getRealName(), "role", user.getRole());
    }
    private String cookie(String value, int age) {
        return ResponseCookie.from(AuthService.COOKIE, value).httpOnly(true).secure(secure)
            .sameSite("Strict").path("/api").maxAge(age).build().toString();
    }
}

