package com.campus.qa.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.qa.entity.AccountRecovery;
import org.apache.ibatis.annotations.Mapper;
@Mapper
public interface AccountRecoveryMapper extends BaseMapper<AccountRecovery> {
    @org.apache.ibatis.annotations.Select("SELECT * FROM account_recovery WHERE user_id=#{id} FOR UPDATE")
    AccountRecovery selectForUpdate(@org.apache.ibatis.annotations.Param("id") Long id);
}
