package com.campus.qa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.qa.entity.KbDocument;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface KbDocumentMapper extends BaseMapper<KbDocument> {

    /**
     * 核心数据资料名：仅用于判定"这个问题属于核心数据、应转工单"，
     * 不返回正文，也不进入检索上下文。
     */
    @Select("""
            SELECT file_name FROM kb_document
            WHERE kb_id = #{kbId} AND status = 'READY' AND visibility = 'CORE'
            """)
    List<String> selectCoreFileNames(@Param("kbId") Long kbId);

    /** 按分级统计已就绪资料数量（资料管理页与论文数据用）。 */
    @Select("""
            SELECT visibility, COUNT(*) AS total FROM kb_document
            WHERE kb_id = #{kbId} AND status = 'READY'
            GROUP BY visibility
            """)
    List<java.util.Map<String, Object>> countReadyByVisibility(@Param("kbId") Long kbId);
}
