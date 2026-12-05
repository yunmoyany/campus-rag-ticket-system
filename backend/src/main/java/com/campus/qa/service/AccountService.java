package com.campus.qa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.auth.PasswordPolicy;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class AccountService {
    private final SysUserMapper users;
    private final AuthSessionMapper sessions;
    private final AccountRecoveryMapper recoveries;
    private final AccountAuditService audit;
    public record Profile(Long id, String username, String realName, String dept, String role, Integer status, LocalDateTime createTime) {}
    public record Created(Profile user, String recoveryCode) {}
    public record RecoveryCode(String recoveryCode, LocalDateTime expiresAt) {}
    public record Page(List<Profile> records, long total, int page, int size) {}
    public Profile profile(SysUser u) { return new Profile(u.getId(),u.getUsername(),u.getRealName(),u.getDept(),u.getRole(),u.getStatus(),u.getCreateTime()); }
    private String username(String value) {
        String name = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9][a-z0-9_]{3,49}")) throw new IllegalArgumentException("账号为4至50位字母、数字或下划线，以字母或数字开头");
        return name;
    }
    private void fields(String name, String dept, String role, int status) {
        if (name == null || name.isBlank() || name.trim().length() > 50) throw new IllegalArgumentException("姓名/昵称为1至50字符");
        if (dept != null && dept.length() > 50) throw new IllegalArgumentException("院系不能超过50字符");
        if (role == null || !Set.of("STUDENT","ADMIN").contains(role) || (status != 0 && status != 1)) throw new IllegalArgumentException("角色或状态无效");
    }
    @Transactional
    public Created register(String username, String password, String realName, String dept) {
        // Public signup never accepts privileged role/status or client-supplied IDs.
        SysUser user = insert(username,password,realName,dept,"STUDENT");
        audit.record(user.getId(),user.getId(),"REGISTER",null,user.getRole(),null,user.getStatus());
        return new Created(profile(user), rotate(user.getId(),null).recoveryCode());
    }
    private SysUser insert(String username, String password, String realName, String dept, String role) {
        PasswordPolicy.validate(password); fields(realName,dept,role,1);
        String name = username(username);
        // Explicit case-insensitive check makes H2/MySQL account identity consistent.
        if (users.selectCount(new LambdaQueryWrapper<SysUser>().apply("LOWER(username) = {0}",name)) > 0)
            throw new ApiException(409,"账号已存在，请更换账号");
        SysUser u = new SysUser(); u.setUsername(name); u.setRealName(realName.trim());
        u.setDept(dept == null ? "" : dept.trim()); u.setRole(role); u.setStatus(1);
        u.setPassword(new BCryptPasswordEncoder().encode(password)); u.setCreateTime(LocalDateTime.now());
        try { users.insert(u); } catch (DuplicateKeyException e) { throw new ApiException(409,"账号已存在，请更换账号"); }
        return u;
    }
    private void admin(Long operator) {
        SysUser u = users.selectById(operator);
        if (u == null || !Integer.valueOf(1).equals(u.getStatus()) || !"ADMIN".equals(u.getRole())) throw new ApiException(403,"需要有效管理员权限");
    }
    private void administration(Long operator) {
        if (users.lockAdministration() == null) throw new IllegalStateException("账号管理尚未初始化");
        admin(operator);
    }
    public Page list(Long operator, int page, int size, String keyword, String role, Integer status) {
        admin(operator);
        if (page < 1 || page > 100000 || size < 1 || size > 100 || keyword == null || keyword.length() > 100 ||
            (role != null && !Set.of("STUDENT","ADMIN").contains(role)) || (status != null && status != 0 && status != 1))
            throw new IllegalArgumentException("分页或筛选参数无效");
        var q = new LambdaQueryWrapper<SysUser>();
        if (!keyword.isBlank()) {
            String escaped = "%"+keyword.trim().toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
            q.and(w -> w.apply("LOWER(username) LIKE {0} ESCAPE '!'",escaped).or().apply("LOWER(real_name) LIKE {0} ESCAPE '!'",escaped));
        }
        if (role != null) q.eq(SysUser::getRole,role);
        if (status != null) q.eq(SysUser::getStatus,status);
        long total = users.selectCount(q);
        q.orderByDesc(SysUser::getId).last("LIMIT "+size+" OFFSET "+((long)(page-1)*size));
        return new Page(users.selectList(q).stream().map(this::profile).toList(),total,page,size);
    }
    @Transactional
    public Profile create(Long operator, String username, String password, String realName, String dept, String role) {
        administration(operator);
        var user=insert(username,password,realName,dept,role);
        audit.record(operator,user.getId(),"CREATE",null,user.getRole(),null,user.getStatus());
        return profile(user);
    }
    @Transactional
    public Profile update(Long operator, Long id, String name, String dept, String role, int status) {
        fields(name,dept,role,status); administration(operator);
        SysUser user = users.selectForUpdate(id);
        if (user == null) throw new ApiException(404,"账号不存在");
        if ("ADMIN".equals(user.getRole()) && Integer.valueOf(1).equals(user.getStatus()) &&
            (!"ADMIN".equals(role) || status != 1) && users.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getRole,"ADMIN").eq(SysUser::getStatus,1)) <= 1)
            throw new ApiException(409,"至少保留一个可用管理员");
        boolean accessChanged = !role.equals(user.getRole()) || !Integer.valueOf(status).equals(user.getStatus());
        String oldRole=user.getRole(); Integer oldStatus=user.getStatus();
        user.setRealName(name.trim()); user.setDept(dept == null ? "" : dept.trim()); user.setRole(role); user.setStatus(status);
        users.updateById(user);
        if (accessChanged) {
            sessions.delete(new LambdaQueryWrapper<AuthSession>().eq(AuthSession::getUserId,id));
            recoveries.deleteById(id);
        }
        audit.record(operator,id,"UPDATE",oldRole,role,oldStatus,status);
        return profile(user);
    }
    @Transactional
    public RecoveryCode ownRecovery(Long id, String password) {
        SysUser user = users.selectForUpdate(id);
        if (user == null || !Integer.valueOf(1).equals(user.getStatus()) || password == null ||
            !new BCryptPasswordEncoder().matches(password,user.getPassword())) throw new ApiException(400,"当前密码不正确");
        var code=rotate(id,null);
        audit.record(id,id,"ROTATE_RECOVERY",user.getRole(),user.getRole(),user.getStatus(),user.getStatus());
        return code;
    }
    @Transactional
    public RecoveryCode issueRecovery(Long operator, Long id, boolean confirmed) {
        if (!confirmed) throw new IllegalArgumentException("请先确认已核实账号持有者身份");
        administration(operator);
        SysUser user = users.selectForUpdate(id);
        if (user == null) throw new ApiException(404,"账号不存在");
        if (!Integer.valueOf(1).equals(user.getStatus())) throw new ApiException(409,"请先启用账号再协助找回");
        var code=rotate(id,LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10));
        audit.record(operator,id,"ISSUE_RECOVERY",user.getRole(),user.getRole(),user.getStatus(),user.getStatus());
        return code;
    }
    private RecoveryCode rotate(Long id, LocalDateTime expiry) {
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        recoveries.deleteById(id);
        AccountRecovery row = new AccountRecovery(); row.setUserId(id); row.setSecretHash(hash(code)); row.setExpiresAt(expiry);
        recoveries.insert(row);
        return new RecoveryCode(code,expiry);
    }
    @Transactional
    public void reset(String name, String code, String password) {
        PasswordPolicy.validate(password);
        String normalized = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        SysUser found = users.selectOne(new LambdaQueryWrapper<SysUser>().apply("LOWER(username) = {0}",normalized));
        if (found == null) throw invalidCode();
        SysUser user = users.selectForUpdate(found.getId());
        // A locking read observes the latest code even after a repeatable-read snapshot was established.
        AccountRecovery row = recoveries.selectForUpdate(user.getId());
        if (!Integer.valueOf(1).equals(user.getStatus()) || row == null || code == null ||
            !MessageDigest.isEqual(hash(code).getBytes(StandardCharsets.US_ASCII),row.getSecretHash().getBytes(StandardCharsets.US_ASCII)) ||
            (row.getExpiresAt() != null && !row.getExpiresAt().isAfter(LocalDateTime.now(ZoneOffset.UTC)))) throw invalidCode();
        var encoder = new BCryptPasswordEncoder();
        if (encoder.matches(password,user.getPassword())) throw new IllegalArgumentException("新密码不能与旧密码相同");
        user.setPassword(encoder.encode(password)); users.updateById(user);
        sessions.delete(new LambdaQueryWrapper<AuthSession>().eq(AuthSession::getUserId,user.getId()));
        recoveries.deleteById(user.getId());
        audit.record(user.getId(),user.getId(),"RESET_PASSWORD",user.getRole(),user.getRole(),user.getStatus(),user.getStatus());
    }
    private ApiException invalidCode() { return new ApiException(400,"账号或恢复码无效、已使用或已过期"); }
    private String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
