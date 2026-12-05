package com.campus.qa.auth;
import com.campus.qa.entity.SysUser;
import jakarta.servlet.http.HttpServletRequest;
public final class CurrentUser {
    private CurrentUser() {}
    public static SysUser get(HttpServletRequest request) { return (SysUser) request.getAttribute("currentUser"); }
}

