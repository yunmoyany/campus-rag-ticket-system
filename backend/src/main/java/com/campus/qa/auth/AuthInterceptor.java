package com.campus.qa.auth;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.SysUser;
import jakarta.servlet.http.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.method.HandlerMethod;
import org.springframework.core.annotation.AnnotatedElementUtils;
import com.campus.qa.controller.AuthController;
import java.util.Set;
@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {
    private final AuthService auth;
    @Override public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod()) &&
            !"CampusQA".equals(request.getHeader("X-Requested-With"))) throw new ApiException(403, "无效请求来源");
        HandlerMethod method = handler instanceof HandlerMethod hm ? hm : null;
        if (method != null && AuthController.class.isAssignableFrom(method.getBeanType()) &&
            Set.of("login", "info", "register", "recover").contains(method.getMethod().getName())) return true;
        // 游客只读通道：控制器标了 @PublicEndpoint 才放行（X-Requested-With 校验已在上面执行，不因游客放开）。
        if (method != null && AnnotatedElementUtils.hasAnnotation(method.getBeanType(), PublicEndpoint.class)) return true;
        String token = null;
        if (request.getCookies() != null) for (Cookie cookie : request.getCookies())
            if (AuthService.COOKIE.equals(cookie.getName())) token = cookie.getValue();
        if (token == null) throw new ApiException(401, "请先登录");
        SysUser user = auth.verify(token);
        request.setAttribute(AuthService.REQUEST_TOKEN, token);
        request.setAttribute("currentUser", user);
        if (method != null && (method.hasMethodAnnotation(AdminOnly.class) ||
            AnnotatedElementUtils.hasAnnotation(method.getBeanType(), AdminOnly.class)) &&
            !"ADMIN".equals(user.getRole())) throw new ApiException(403, "需要管理员权限");
        return true;
    }
}

