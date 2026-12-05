package com.campus.qa;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.auth.*;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import com.campus.qa.service.AccountService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:account-lifecycle;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "app.upload-dir=./target/account-lifecycle-uploads"})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
class AccountLifecycleTest {
    @Autowired AccountService accounts;
    @Autowired AuthService auth;
    @Autowired SysUserMapper users;
    @Autowired AccountRecoveryMapper recovery;
    @SpyBean AuthSessionMapper sessions;
    @SpyBean AccountAuditMapper audits;
    @Autowired com.campus.qa.service.AccountAuditService auditService;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    static final String OLD="Original@Test2026", NEW="Recovered@Test2026";
    String name() { return "new_"+UUID.randomUUID().toString().replace("-",""); }
    AccountService.Created fixture() { return accounts.register(name(),OLD,"测试同学","测试学院"); }
    Long adminId() { return users.selectOne(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername,"admin")).getId(); }
    Cookie cookie(String username, String password) { return new Cookie(AuthService.COOKIE,auth.token(auth.login(username,password))); }
    Cookie adminCookie() { return cookie("admin","Admin@123456"); }
    @Test void publicRegistrationCannotChooseRoleIdOrStatusAndCodesAreNeverPersistedPlaintext() throws Exception {
        String username=name();
        var response=mvc.perform(post("/api/auth/register").header("X-Requested-With","CampusQA").contentType("application/json")
            .content(json.writeValueAsString(Map.of("username",username.toUpperCase(Locale.ROOT),"password",OLD,"realName","新同学","role","ADMIN","id",1,"status",0))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.user.role").value("STUDENT"))
            .andExpect(jsonPath("$.data.user.status").value(1)).andExpect(jsonPath("$.data.user.password").doesNotExist()).andReturn().getResponse();
        var data=json.readTree(response.getContentAsString()).path("data"); Long id=data.path("user").path("id").asLong(); String code=data.path("recoveryCode").asText();
        assertThat(code).hasSize(43); assertThat(recovery.selectById(id).getSecretHash()).hasSize(64).isNotEqualTo(code);
        assertThat(auth.login(username.toUpperCase(Locale.ROOT),OLD).getId()).isEqualTo(id);
        mvc.perform(post("/api/auth/register").header("X-Requested-With","CampusQA").contentType("application/json").content(json.writeValueAsString(Map.of("username",username,"password",OLD,"realName","重复")))).andExpect(status().isConflict());
    }
    @Test void invalidRegistrationRollsBackAndSourceHeaderStillRequired() throws Exception {
        long before=users.selectCount(null);
        mvc.perform(post("/api/auth/register").contentType("application/json").content("{}")).andExpect(status().isForbidden());
        assertThatThrownBy(()->accounts.register("a%_",OLD,"测试","")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->accounts.register(name(),"密".repeat(25),"测试","")).isInstanceOf(IllegalArgumentException.class);
        assertThat(users.selectCount(null)).isEqualTo(before);
    }
    @Test void recoveryRevokesOwnedSessionsAndIsOneUseOnly() throws Exception {
        var a=fixture(); var b=fixture(); var first=cookie(a.user().username(),OLD); var second=cookie(a.user().username(),OLD); var other=cookie(b.user().username(),OLD);
        mvc.perform(post("/api/auth/recover").header("X-Requested-With","CampusQA").contentType("application/json").content(json.writeValueAsString(Map.of("username",a.user().username(),"recoveryCode",a.recoveryCode(),"newPassword",NEW,"userId",b.user().id())))).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(first)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(second)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(other)).andExpect(status().isOk());
        assertThatThrownBy(()->auth.login(a.user().username(),OLD)).isInstanceOf(ApiException.class);
        assertThat(auth.login(a.user().username(),NEW).getId()).isEqualTo(a.user().id());
        assertThatThrownBy(()->accounts.reset(a.user().username(),a.recoveryCode(),OLD)).isInstanceOf(ApiException.class);
        assertThat(recovery.selectById(a.user().id())).isNull();
    }
    @Test void invalidExpiredOrDisabledRecoveryNeverChangesPasswordAndErrorsAreGeneric() {
        var a=fixture(); String before=users.selectById(a.user().id()).getPassword();
        assertThatThrownBy(()->accounts.reset(a.user().username(),"wrong",NEW)).hasMessage("账号或恢复码无效、已使用或已过期");
        assertThatThrownBy(()->accounts.reset("nonexistent_"+name(),"wrong",NEW)).hasMessage("账号或恢复码无效、已使用或已过期");
        var row=recovery.selectById(a.user().id()); row.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1)); recovery.updateById(row);
        assertThatThrownBy(()->accounts.reset(a.user().username(),a.recoveryCode(),NEW)).isInstanceOf(ApiException.class);
        var user=users.selectById(a.user().id()); user.setStatus(0); users.updateById(user);
        assertThatThrownBy(()->accounts.reset(a.user().username(),a.recoveryCode(),NEW)).isInstanceOf(ApiException.class);
        assertThat(users.selectById(a.user().id()).getPassword()).isEqualTo(before);
    }
    @Test void ownerRotationRequiresPasswordAndPasswordChangeInvalidatesRecovery() {
        var a=fixture();
        assertThatThrownBy(()->accounts.ownRecovery(a.user().id(),"wrong")).isInstanceOf(ApiException.class);
        var code=accounts.ownRecovery(a.user().id(),OLD);
        assertThatThrownBy(()->accounts.reset(a.user().username(),a.recoveryCode(),NEW)).isInstanceOf(ApiException.class);
        auth.changePassword(a.user().id(),OLD,NEW);
        assertThat(recovery.selectById(a.user().id())).isNull();
        assertThatThrownBy(()->accounts.reset(a.user().username(),code.recoveryCode(),OLD)).isInstanceOf(ApiException.class);
    }
    @Test void managementPermissionsAndSafePaginationAreEnforced() throws Exception {
        var a=fixture(); var student=cookie(a.user().username(),OLD);
        mvc.perform(get("/api/admin/accounts").cookie(student)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin;v=1/accounts").cookie(student)).andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/accounts/"+a.user().id()).cookie(student).header("X-Requested-With","CampusQA").contentType("application/json").content("{\"realName\":\"changed\",\"role\":\"ADMIN\",\"status\":1}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/accounts").cookie(adminCookie()).param("keyword",a.user().username()).param("size","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].password").doesNotExist())
            .andExpect(jsonPath("$.data.records[0].recoveryCode").doesNotExist());
        assertThat(accounts.list(adminId(),1,20,"%",null,null).total()).isZero();
        assertThatThrownBy(()->accounts.list(adminId(),1,101,"",null,null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void statusAndRoleChangesRevokeSessionsAndRecoveryButNotBusinessData() {
        var a=fixture(); var token=auth.token(auth.login(a.user().username(),OLD));
        accounts.update(adminId(),a.user().id(),"修改姓名","新学院","ADMIN",1);
        assertThatThrownBy(()->auth.verify(token)).isInstanceOf(ApiException.class);
        assertThat(recovery.selectById(a.user().id())).isNull();
        var active=auth.token(auth.login(a.user().username(),OLD));
        accounts.update(adminId(),a.user().id(),"修改姓名","新学院","STUDENT",0);
        assertThatThrownBy(()->auth.verify(active)).isInstanceOf(ApiException.class);
        accounts.update(adminId(),a.user().id(),"修改姓名","新学院","STUDENT",1);
        assertThatThrownBy(()->auth.verify(active)).isInstanceOf(ApiException.class);
        assertThat(auth.login(a.user().username(),OLD).getDept()).isEqualTo("新学院");
    }
    @Test void lastAdministratorCannotBeDisabledOrDemoted() {
        Long id=adminId();
        assertThatThrownBy(()->accounts.update(id,id,"管理员","","STUDENT",1)).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getStatus()).isEqualTo(409));
        assertThatThrownBy(()->accounts.update(id,id,"管理员","","ADMIN",0)).isInstanceOf(ApiException.class);
        assertThat(users.selectById(id).getRole()).isEqualTo("ADMIN");
    }
    @Test void administratorIssuanceRequiresConfirmationAndExpiresAndRotatesOldCode() throws Exception {
        var a=fixture();
        mvc.perform(post("/api/admin/accounts/"+a.user().id()+"/recovery-code").cookie(adminCookie()).header("X-Requested-With","CampusQA").contentType("application/json").content("{\"confirmed\":false}")).andExpect(status().isBadRequest());
        var code=accounts.issueRecovery(adminId(),a.user().id(),true);
        assertThat(code.expiresAt()).isBetween(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(9),LocalDateTime.now(ZoneOffset.UTC).plusMinutes(11));
        assertThatThrownBy(()->accounts.reset(a.user().username(),a.recoveryCode(),NEW)).isInstanceOf(ApiException.class);
        accounts.reset(a.user().username(),code.recoveryCode(),NEW);
        assertThat(auth.login(a.user().username(),NEW).getId()).isEqualTo(a.user().id());
    }
    @Test void concurrentRecoveryWithOneCodeOnlyCommitsOnce() throws Exception {
        var a=fixture(); var pool=Executors.newFixedThreadPool(2); var gate=new CountDownLatch(1);
        Callable<Integer> action=()->{gate.await();try{accounts.reset(a.user().username(),a.recoveryCode(),NEW);return 200;}catch(ApiException e){return e.getStatus();}};
        try {var first=pool.submit(action);var second=pool.submit(action);gate.countDown();assertThat(List.of(first.get(10,TimeUnit.SECONDS),second.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,400);}
        finally {pool.shutdownNow();}
    }
    @Test void recoveryFailureRollsBackPasswordAndPreservesUsableCode() {
        var a=fixture(); String before=users.selectById(a.user().id()).getPassword();
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("simulated failure")).when(sessions).delete(any());
        assertThatThrownBy(()->accounts.reset(a.user().username(),a.recoveryCode(),NEW)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(users.selectById(a.user().id()).getPassword()).isEqualTo(before);
        assertThat(recovery.selectById(a.user().id())).isNotNull();
    }
    @Test void auditTracksActorsAndAccessChangesWithoutCredentials() throws Exception {
        var a=fixture();
        accounts.update(adminId(),a.user().id(),"改名","学院","STUDENT",0);
        var page=auditService.list(1,20,a.user().id(),null,null);
        assertThat(page.records()).extracting(AccountAudit::getAction).containsExactly("UPDATE","REGISTER");
        assertThat(page.records().get(0).getOperatorId()).isEqualTo(adminId());
        assertThat(page.records().get(0).getOldStatus()).isEqualTo(1);
        assertThat(page.records().get(0).getNewStatus()).isEqualTo(0);
        String serialized=json.writeValueAsString(page);
        assertThat(serialized).doesNotContain(OLD,a.recoveryCode(),"secretHash","password","tokenHash");
        assertThat(auditService.list(1,1,a.user().id(),adminId(),"UPDATE").total()).isEqualTo(1);
    }
    @Test void auditEndpointIsAdminOnlyIncludingParameterizedPathsAndRejectsBadFilters() throws Exception {
        var a=fixture();var student=cookie(a.user().username(),OLD);
        mvc.perform(get("/api/admin/accounts/audit").cookie(student)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/accounts;v=1/audit").cookie(student)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/accounts/audit").cookie(adminCookie()).param("userId",a.user().id().toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/admin/accounts/audit").cookie(adminCookie()).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/accounts/audit").cookie(adminCookie()).param("action","INVALID")).andExpect(status().isBadRequest());
    }
    @Test void failedAuditRollsBackRegistration() {
        String username=name();
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("audit failure")).when(audits).insert(any(AccountAudit.class));
        assertThatThrownBy(()->accounts.register(username,OLD,"新同学","")).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(users.selectCount(new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername,username))).isZero();
    }
    @Test void failedAuditRollsBackDisableAndPreservesSessionsAndCode() {
        var a=fixture();String token=auth.token(auth.login(a.user().username(),OLD));
        String hash=recovery.selectById(a.user().id()).getSecretHash();
        doReturn(0).when(audits).insert(any(AccountAudit.class));
        assertThatThrownBy(()->accounts.update(adminId(),a.user().id(),"改名","","STUDENT",0)).isInstanceOf(IllegalStateException.class);
        assertThat(auth.verify(token).getStatus()).isEqualTo(1);
        assertThat(recovery.selectById(a.user().id()).getSecretHash()).isEqualTo(hash);
        assertThat(auditService.list(1,20,a.user().id(),null,null).total()).isEqualTo(1);
    }
    @Test void failedAuditRollsBackResetAndDoesNotConsumeCode() {
        var a=fixture();String token=auth.token(auth.login(a.user().username(),OLD));
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("audit failure")).when(audits).insert(any(AccountAudit.class));
        assertThatThrownBy(()->accounts.reset(a.user().username(),a.recoveryCode(),NEW)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(auth.verify(token).getId()).isEqualTo(a.user().id());
        assertThat(auth.login(a.user().username(),OLD).getId()).isEqualTo(a.user().id());
        assertThat(recovery.selectById(a.user().id())).isNotNull();
    }
    @Test void recoveryAndPasswordOperationsAllCreateAuditRecords() {
        var a=fixture();accounts.ownRecovery(a.user().id(),OLD);
        var issued=accounts.issueRecovery(adminId(),a.user().id(),true);
        accounts.reset(a.user().username(),issued.recoveryCode(),NEW);
        auth.changePassword(a.user().id(),NEW,OLD);
        assertThat(auditService.list(1,20,a.user().id(),null,null).records()).extracting(AccountAudit::getAction)
            .containsExactly("CHANGE_PASSWORD","RESET_PASSWORD","ISSUE_RECOVERY","ROTATE_RECOVERY","REGISTER");
    }
    @Test void publicAbuseLimiterRejectsExcessWithoutGrowingUnbounded() {
        var limiter=new PublicAuthLimiter(); for(int i=0;i<20;i++)limiter.check("recover","127.0.0.1");
        assertThatThrownBy(()->limiter.check("recover","127.0.0.1")).isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getStatus()).isEqualTo(429));
        assertThatCode(()->limiter.check("register","127.0.0.1")).doesNotThrowAnyException();
    }
}
