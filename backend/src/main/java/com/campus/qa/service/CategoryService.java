package com.campus.qa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.KbCategory;
import com.campus.qa.entity.KbDocument;
import com.campus.qa.mapper.KbCategoryMapper;
import com.campus.qa.mapper.KbDocumentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 分类管理：分类是数据而不是枚举。
 *
 * <p>管理员可以在资料管理里改名、排序、新增；删除前必须把文档迁到别的分类，
 * 内置分类只允许改名与排序，避免把"其它/未归类"这类兜底项删掉。
 */
@Service
@RequiredArgsConstructor
public class CategoryService {

    private final KbCategoryMapper categories;
    private final KbDocumentMapper documents;

    public List<Map<String, Object>> list() {
        List<KbCategory> all = categories.selectList(new LambdaQueryWrapper<KbCategory>()
            .orderByAsc(KbCategory::getSortNo).orderByAsc(KbCategory::getId));
        List<Map<String, Object>> result = new ArrayList<>(all.size());
        for (KbCategory category : all) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", category.getId());
            item.put("code", category.getCode());
            item.put("name", category.getName());
            item.put("sortNo", category.getSortNo());
            item.put("builtin", Boolean.TRUE.equals(category.getBuiltin()));
            item.put("description", category.getDescription());
            item.put("docCount", categories.countByCategory(category.getId()));
            result.add(item);
        }
        return result;
    }

    public KbCategory require(Long id) {
        KbCategory category = categories.selectById(id);
        if (category == null) throw new ApiException(404, "分类不存在");
        return category;
    }

    public KbCategory create(String name, String description, Integer sortNo) {
        String cleaned = requireName(name);
        if (categories.selectCount(new LambdaQueryWrapper<KbCategory>().eq(KbCategory::getName, cleaned)) > 0)
            throw new ApiException(409, "已有同名分类");
        KbCategory category = new KbCategory();
        category.setName(cleaned);
        category.setDescription(clean(description));
        category.setSortNo(sortNo == null ? 90 : sortNo);
        category.setBuiltin(false);
        category.setCreateTime(LocalDateTime.now());
        categories.insert(category);
        return category;
    }

    public KbCategory update(Long id, String name, String description, Integer sortNo) {
        KbCategory category = require(id);
        if (name != null && !name.isBlank()) {
            String cleaned = requireName(name);
            Long sameName = categories.selectCount(new LambdaQueryWrapper<KbCategory>()
                .eq(KbCategory::getName, cleaned).ne(KbCategory::getId, id));
            if (sameName > 0) throw new ApiException(409, "已有同名分类");
            category.setName(cleaned);
        }
        if (description != null) category.setDescription(clean(description));
        if (sortNo != null) category.setSortNo(sortNo);
        categories.updateById(category);
        return categories.selectById(id);
    }

    /**
     * 删除分类。还有文档时要求指定迁移目标（reassignTo），否则拒绝——
     * 避免出现"文档指向已删除分类"的悬空数据。
     *
     * <p>内置分类在<b>有资料</b>时不允许删除（只能迁移后删或改名）；空的分类（例如口径调整后
     * 不再使用的"新闻动态"）允许删除，否则内置标记会把它永久钉在筛选下拉里。
     */
    @Transactional
    public Map<String, Object> delete(Long id, Long reassignTo) {
        KbCategory category = require(id);
        long inUse = categories.countByCategory(id);
        if (inUse > 0 && Boolean.TRUE.equals(category.getBuiltin()) && reassignTo == null)
            throw new ApiException(409, "内置分类下还有 " + inUse + " 份资料，请先指定迁移目标再删除");
        if (inUse > 0) {
            if (reassignTo == null) throw new ApiException(409, "该分类下还有 " + inUse + " 份资料，请先指定迁移目标");
            if (Objects.equals(reassignTo, id)) throw new ApiException(400, "迁移目标不能是自身");
            KbCategory target = require(reassignTo);
            documents.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<KbDocument>()
                .eq(KbDocument::getCategoryId, id)
                .set(KbDocument::getCategoryId, target.getId())
                .set(KbDocument::getCategory, target.getCode() == null ? "OTHER" : target.getCode()));
        }
        categories.deleteById(id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deleted", id);
        result.put("moved", inUse);
        return result;
    }

    private String requireName(String name) {
        String cleaned = clean(name);
        if (cleaned == null || cleaned.isEmpty()) throw new IllegalArgumentException("请填写分类名称");
        if (cleaned.length() > 50) throw new IllegalArgumentException("分类名称不能超过 50 字");
        return cleaned;
    }

    private String clean(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
