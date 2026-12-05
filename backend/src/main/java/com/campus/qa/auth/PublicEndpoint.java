package com.campus.qa.auth;
import java.lang.annotation.*;
/**
 * 标记游客可访问的只读接口（无需登录）。
 * 与 {@link AdminOnly} 对称：权限写在控制器上，不靠 URL 前缀猜测，
 * 避免新增控制器时因为路径写法被意外放行或意外拦截。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface PublicEndpoint {}
