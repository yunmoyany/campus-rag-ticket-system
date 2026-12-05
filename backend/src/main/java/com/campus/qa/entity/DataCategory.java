package com.campus.qa.entity;

import java.util.List;
import java.util.Locale;

/**
 * 资料内容分类（固定字典）。
 *
 * <p>官网栏目有 50 多个且近义（通知公告 / 通知公告-人文社科 / 教务通知 / 招生公告），
 * 直接展示会让筛选不可用，因此统一归一到七类。分类与 {@link DataLevel} 正交：
 * 分类回答"这是什么内容"，分级回答"谁能看到"。
 */
public enum DataCategory {

    ADMISSION("ADMISSION", "招生与升学"),
    ACADEMIC("ACADEMIC", "教学与学籍"),
    RULE("RULE", "制度文件"),
    PROFILE("PROFILE", "机构与概况"),
    NOTICE("NOTICE", "通知公告"),
    GUIDE("GUIDE", "办事指南"),
    FEE("FEE", "收费与财务"),
    OTHER("OTHER", "其他");

    private final String code;
    private final String label;

    DataCategory(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() { return code; }
    public String label() { return label; }

    public static List<String> codes() {
        return java.util.Arrays.stream(values()).map(DataCategory::code).toList();
    }

    public static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        String upper = value.trim().toUpperCase(Locale.ROOT);
        for (DataCategory category : values()) if (category.code.equals(upper)) return upper;
        return null;
    }

    public static String labelOf(String code) {
        String normalized = normalize(code);
        for (DataCategory category : values()) if (category.code.equals(normalized)) return category.label;
        return OTHER.label;
    }

    /** 未分类的存量资料按"其他"处理。 */
    public static String of(String code) {
        String normalized = normalize(code);
        return normalized == null ? OTHER.code : normalized;
    }
}
