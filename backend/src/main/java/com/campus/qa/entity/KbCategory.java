package com.campus.qa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 资料分类（可管理字典）。
 *
 * <p>分类是数据而不是枚举：管理员可以改名、排序、新增、删除（删除时需先迁移文档）。
 * {@code code} 只给内置分类用（与官网栏目归一规则对应），自建分类可以为空。
 */
@Data
@TableName("kb_category")
public class KbCategory {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 内置分类代码（PROFILE/RULE/...）；自建分类为空 */
    private String code;

    private String name;

    private Integer sortNo;

    /** 内置分类不允许删除，只允许改名与排序 */
    private Boolean builtin;

    /** 对应官网原始栏目的说明，便于核对归类依据 */
    private String description;

    private LocalDateTime createTime;
}
