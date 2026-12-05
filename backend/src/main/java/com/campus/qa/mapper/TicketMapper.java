package com.campus.qa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.qa.entity.Ticket;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface TicketMapper extends BaseMapper<Ticket> {
    @org.apache.ibatis.annotations.Select("SELECT * FROM ticket WHERE id = #{id} FOR UPDATE")
    Ticket selectForUpdate(@org.apache.ibatis.annotations.Param("id") Long id);
}
