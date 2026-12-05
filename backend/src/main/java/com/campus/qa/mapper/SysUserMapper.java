package com.campus.qa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.qa.entity.SysUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {
    @org.apache.ibatis.annotations.Select("SELECT id FROM account_guard WHERE id=1 FOR UPDATE")
    Integer lockAdministration();
    @org.apache.ibatis.annotations.Delete("DELETE FROM account_recovery WHERE user_id=#{id}")
    int deleteRecovery(@org.apache.ibatis.annotations.Param("id") Long id);
    @org.apache.ibatis.annotations.Select("SELECT * FROM sys_user WHERE id = #{id} FOR UPDATE")
    SysUser selectForUpdate(@org.apache.ibatis.annotations.Param("id") Long id);
}
