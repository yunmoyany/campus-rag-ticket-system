package com.campus.qa.entity;

import java.util.List;
import java.util.Locale;

/**
 * 知识资料的数据分级。
 *
 * <p>与导师提出的"数据分级"要求对齐，分成三级：
 * <ul>
 *   <li>{@link #PUBLIC} 公开：制度、指南、招生、公开收费等，游客与登录用户都可检索；</li>
 *   <li>{@link #OFFICE} 办公信息：校内通知、部门办事细则等，仅登录用户可检索；</li>
 *   <li>{@link #CORE} 核心数据：师生个人信息、成绩名单、工资编制等不可公开数据，
 *       <b>不进入问答检索</b>，唯一出口是人工工单。</li>
 * </ul>
 *
 * <p>不同分级的处理策略：
 * <ul>
 *   <li>{@link #PUBLIC} / {@link #OFFICE}：正常解析、切片、向量化，分别供游客与登录用户检索问答；</li>
 *   <li>{@link #CORE}：<b>不切片、不向量化</b>，仅保存原文档供管理员在资料管理中自行查阅，
 *       彻底从向量检索库隔离；前台提问命中核心数据时由 {@code CoreDataGuard} 拦截并引导提交工单。</li>
 * </ul>
 */
public enum DataLevel {

    PUBLIC("PUBLIC", "公开"),
    OFFICE("OFFICE", "办公信息"),
    CORE("CORE", "核心数据");

    private final String code;
    private final String label;

    DataLevel(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() { return code; }
    public String label() { return label; }

    /** 问答侧可用于检索的分级：核心数据任何角色都不自动检索。 */
    public static List<String> retrievableFor(boolean guest) {
        return guest ? List.of(PUBLIC.code) : List.of(PUBLIC.code, OFFICE.code);
    }

    /** 检索评估等管理视角：可显式包含核心数据，用于对照实验。 */
    public static List<String> all() {
        return List.of(PUBLIC.code, OFFICE.code, CORE.code);
    }

    /** 归一化外部输入；非法值返回 null，由调用方决定是拒绝还是回退默认值。 */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        String upper = value.trim().toUpperCase(Locale.ROOT);
        for (DataLevel level : values()) if (level.code.equals(upper)) return upper;
        return null;
    }

    public static String labelOf(String code) {
        String normalized = normalize(code);
        if (normalized == null) return PUBLIC.label;
        for (DataLevel level : values()) if (level.code.equals(normalized)) return level.label;
        return PUBLIC.label;
    }

    /** 未标注分级的存量资料按公开处理，避免升级后整库检索不到。 */
    public static String of(String code) {
        String normalized = normalize(code);
        return normalized == null ? PUBLIC.code : normalized;
    }
}
