package com.campus.qa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.qa.entity.KbChunk;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface KbChunkMapper extends BaseMapper<KbChunk> {

    /**
     * 仅加载当前模型下已就绪资料；关键词检索不读取 embedding 大字段。
     */
    @Select("""
            <script>
            SELECT c.id, c.kb_id, c.doc_id, c.chunk_index, c.content,
                   <if test="includeVector">c.embedding,</if>
                   c.page_no,
                   d.file_name AS docName,
                   d.visibility AS visibility
            FROM kb_chunk c
            JOIN kb_document d ON d.id = c.doc_id
            WHERE c.kb_id = #{kbId}
              AND d.status = 'READY'
              AND d.embedding_signature = #{signature}
            </script>
            """)
    List<KbChunk> selectReadyChunks(@Param("kbId") Long kbId, @Param("signature") String signature,
                                   @Param("includeVector") boolean includeVector);
}
