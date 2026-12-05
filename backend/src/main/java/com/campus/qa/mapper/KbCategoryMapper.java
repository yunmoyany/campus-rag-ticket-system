package com.campus.qa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.qa.entity.KbCategory;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface KbCategoryMapper extends BaseMapper<KbCategory> {

    @Select("SELECT COUNT(*) FROM kb_document WHERE category_id = #{categoryId}")
    long countByCategory(@Param("categoryId") Long categoryId);
}
