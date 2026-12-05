package com.campus.qa.auth;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.SysUser;
import com.campus.qa.mapper.SysUserMapper;
import com.campus.qa.mapper.AuthSessionMapper;
import com.campus.qa.entity.AuthSession;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.UUID;
import java.security.MessageDigest;
import java.util.HexFormat;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import javax.crypto.SecretKey;
@Service
public class AuthService {
    public static final String COOKIE = "campus_session";
    public static final String REQUEST_TOKEN = "verifiedAuthToken";
    public static final int DEFAULT_SESSION_SECONDS = 8 * 3600;
    public static final int REMEMBER_SESSION_SECONDS = 30 * 24 * 3600;
    private final SysUserMapper users;
    private final AuthSessionMapper sessions;
    private final SecretKey key;
    private final com.campus.qa.service.AccountAuditService audit;

    /**
     * Redis 会话辅助（可选）：登记在线会话、写吊销标记，使登出在多实例下即时生效。
     * 数据库 auth_session 仍然是会话有效性的权威来源，Redis 只做快速通道与登记。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.campus.qa.cache.RedisCacheService cacheService;

    private static final String REVOKED_PREFIX = "sess:revoked:";
    private static final String ONLINE_PREFIX = "sess:online:";
    public AuthService(SysUserMapper users, AuthSessionMapper sessions, @Value("${jwt.secret}") String secret, com.campus.qa.service.AccountAuditService audit) {
        this.audit = audit;
        this.users = users;
        this.sessions = sessions;
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32)
            throw new IllegalArgumentException("请在本地配置至少32字节的 JWT_SECRET");
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }
    public SysUser login(String username, String password) {
        SysUser user = users.selectOne(new LambdaQueryWrapper<SysUser>().apply("LOWER(username) = {0}", username.toLowerCase(java.util.Locale.ROOT)));
        if (user == null || !Integer.valueOf(1).equals(user.getStatus()) ||
            !new BCryptPasswordEncoder().matches(password, user.getPassword())) {
            throw new ApiException(401, "账号或密码错误");
        }
        if (!"ADMIN".equals(user.getRole()) && !"STUDENT".equals(user.getRole())) throw new ApiException(403, "账号角色不可用");
        return user;
    }
    @Transactional
    public String token(SysUser user) {
        return token(user, false);
    }
    @Transactional
    public String token(SysUser user, boolean remember) {
        SysUser current = users.selectForUpdate(user.getId());
        if (current == null || !Integer.valueOf(1).equals(current.getStatus()) ||
            !current.getPassword().equals(user.getPassword()) ||
            !("ADMIN".equals(current.getRole()) || "STUDENT".equals(current.getRole())))
            throw new ApiException(401, "账号已更新，请重新登录");
        Instant expiry = Instant.now().plusSeconds(remember ? REMEMBER_SESSION_SECONDS : DEFAULT_SESSION_SECONDS);
        String token = Jwts.builder().id(UUID.randomUUID().toString()).subject(current.getId().toString()).issuedAt(new Date())
            .expiration(Date.from(expiry)).signWith(key).compact();
        AuthSession session = new AuthSession(); session.setTokenHash(hash(token)); session.setUserId(current.getId());
        session.setExpiresAt(LocalDateTime.ofInstant(expiry, ZoneOffset.UTC)); sessions.insert(session);
        registerOnline(token, current.getId(), remember ? REMEMBER_SESSION_SECONDS : DEFAULT_SESSION_SECONDS);
        return token;
    }
    public SysUser verify(String token) {
        String tokenHash;
        Long userId;
        try {
            String id = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload().getSubject();
            userId = Long.valueOf(id);
            tokenHash = hash(token);
        } catch (io.jsonwebtoken.JwtException | IllegalArgumentException e) {
            throw new ApiException(401, "登录已过期，请重新登录");
        }
        // Redis 快速通道：已吊销的会话不必再查库
        if (isRevoked(tokenHash)) throw new ApiException(401, "登录已过期，请重新登录");
        AuthSession session = sessions.selectById(tokenHash);
        SysUser user = users.selectById(userId);
        if (session != null && userId.equals(session.getUserId()) && session.getExpiresAt().isAfter(LocalDateTime.now(ZoneOffset.UTC)) &&
            user != null && Integer.valueOf(1).equals(user.getStatus()) &&
            ("ADMIN".equals(user.getRole()) || "STUDENT".equals(user.getRole()))) return user;
        throw new ApiException(401, "登录已过期，请重新登录");
    }
    public void logout(String token) {
        if (token == null) return;
        String tokenHash = hash(token);
        sessions.deleteById(tokenHash);
        markRevoked(tokenHash);
    }
    // ---------------------------------------------------------------
    // Redis 会话辅助（未启用时全部是空操作）
    // ---------------------------------------------------------------
    private void registerOnline(String token, Long userId, long seconds) {
        if (cacheService == null || !cacheService.enabled()) return;
        cacheService.put(ONLINE_PREFIX + hash(token), String.valueOf(userId), java.time.Duration.ofSeconds(seconds));
    }
    private void markRevoked(String tokenHash) {
        if (cacheService == null || !cacheService.enabled()) return;
        cacheService.put(REVOKED_PREFIX + tokenHash, "1", java.time.Duration.ofSeconds(DEFAULT_SESSION_SECONDS));
        cacheService.delete(ONLINE_PREFIX + tokenHash);
    }
    private boolean isRevoked(String tokenHash) {
        return cacheService != null && cacheService.enabled()
            && cacheService.get(REVOKED_PREFIX + tokenHash).isPresent();
    }
    // Cleanup finishes before the transaction that locks the user and issues a token.
    public void cleanExpiredSessions() {
        sessions.delete(new LambdaQueryWrapper<AuthSession>().le(AuthSession::getExpiresAt, LocalDateTime.now(ZoneOffset.UTC)));
    }
    @Transactional
    public void changePassword(Long userId, String oldPassword, String newPassword) {
        PasswordPolicy.validate(newPassword);
        if (oldPassword == null || oldPassword.isBlank()) throw new IllegalArgumentException("请输入旧密码");
        SysUser user = users.selectForUpdate(userId);
        if (user == null || !Integer.valueOf(1).equals(user.getStatus())) throw new ApiException(401, "账号不可用");
        var encoder = new BCryptPasswordEncoder();
        if (!encoder.matches(oldPassword, user.getPassword())) throw new IllegalArgumentException("旧密码不正确");
        if (encoder.matches(newPassword, user.getPassword())) throw new IllegalArgumentException("新密码不能与旧密码相同");
        user.setPassword(encoder.encode(newPassword)); users.updateById(user);
        sessions.delete(new LambdaQueryWrapper<AuthSession>().eq(AuthSession::getUserId, userId));
        users.deleteRecovery(userId);
        audit.record(userId,userId,"CHANGE_PASSWORD",user.getRole(),user.getRole(),user.getStatus(),user.getStatus());
    }
    private String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}

