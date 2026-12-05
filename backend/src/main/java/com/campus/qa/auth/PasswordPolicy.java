package com.campus.qa.auth;
import java.nio.charset.StandardCharsets;
public final class PasswordPolicy {
    private PasswordPolicy() {}
    public static void validate(String password) {
        if (password == null || password.isBlank() || password.length() < 10 ||
            password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new IllegalArgumentException("密码至少10个字符，UTF-8编码不能超过72字节");
    }
}
