package com.campus.qa.service;

import com.campus.qa.entity.DataLevel;
import com.campus.qa.mapper.KbDocumentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 核心数据守卫。
 *
 * <p>核心数据（{@link DataLevel#CORE}）不参与向量检索，因此不会出现在回答与引用中。
 * 但当用户确实问到核心数据时，系统不能简单回一句"没检索到"——那样学生只会反复换问法。
 * 这里用资料名做关键词比对，识别出"问题落在核心数据范围内"，把回答引导到人工工单：
 * 这既是隐私保护，也是"核心数据的唯一合法出口是工单"这一设计的代码落点。
 */
@Service
@RequiredArgsConstructor
public class CoreDataGuard {

    /** 资料名里的通用词，单独命中不构成"问的是核心数据"。 */
    private static final Set<String> GENERIC = Set.of(
        "武汉文理学院", "文理学院", "通知", "公告", "公示", "名单", "汇总", "表格", "统计",
        "关于", "报告", "文件", "办法", "规定", "一览表", "登记表", "申请表", "名册"
    );

    private final KbDocumentMapper documents;

    /** @return 命中的核心数据资料名（不含扩展名），用于提示与工单上下文 */
    public Optional<String> match(Long kbId, String question) {
        if (kbId == null || question == null || question.isBlank()) return Optional.empty();
        List<String> names;
        try {
            names = documents.selectCoreFileNames(kbId);
        } catch (Exception e) {
            return Optional.empty();
        }
        String q = normalize(question);
        for (String fileName : names) {
            String title = stripExtension(fileName);
            String normalizedTitle = normalize(title);
            if (normalizedTitle.length() >= 4 && q.contains(normalizedTitle)) return Optional.of(title);
            for (String token : tokens(title)) {
                if (token.length() >= 3 && q.contains(token)) return Optional.of(title);
            }
            // 资料名往往是一个长串（"教职工季度考勤与薪酬核定表"），用户不会整句复述。
            // 去掉校名、文种等通用词后，只要与问题有 4 个连续字相同就认为问的是这份资料。
            String distinctive = normalize(stripGeneric(normalizedTitle));
            if (distinctive.length() >= 4 && longestCommonSubstring(distinctive, q) >= 4) return Optional.of(title);
        }
        return Optional.empty();
    }

    private String stripGeneric(String normalizedTitle) {
        String result = normalizedTitle;
        for (String word : GENERIC) result = result.replace(normalize(word), "");
        return result;
    }

    /** 最长公共子串长度，用于容忍"少说几个字"的问法。 */
    private int longestCommonSubstring(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        int[] previous = new int[b.length() + 1];
        int best = 0;
        for (int i = 1; i <= a.length(); i++) {
            int[] current = new int[b.length() + 1];
            for (int j = 1; j <= b.length(); j++) {
                if (a.charAt(i - 1) == b.charAt(j - 1)) {
                    current[j] = previous[j - 1] + 1;
                    if (current[j] > best) best = current[j];
                }
            }
            previous = current;
        }
        return best;
    }

    private Set<String> tokens(String title) {
        Set<String> result = new LinkedHashSet<>();
        for (String part : title.split("[\\s，。、；：（）()【】\\[\\]《》<>\\-_/\\\\|·]+")) {
            String token = normalize(part);
            if (token.length() < 3 || GENERIC.contains(token)) continue;
            result.add(token);
        }
        return result;
    }

    private String stripExtension(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private String normalize(String text) {
        return text == null ? "" : text.replaceAll("[\\s\\p{Punct}，。、；：（）【】《》]+", "")
            .toLowerCase(Locale.ROOT);
    }
}
