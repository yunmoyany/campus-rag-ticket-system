package com.campus.qa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.qa.entity.ChatSession;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ChatSessionMapper extends BaseMapper<ChatSession> {
    @org.apache.ibatis.annotations.Select("SELECT * FROM chat_session WHERE id = #{id} AND user_id = #{userId} FOR UPDATE")
    ChatSession selectOwnedForUpdate(@org.apache.ibatis.annotations.Param("id") Long id,
                                    @org.apache.ibatis.annotations.Param("userId") Long userId);
}
