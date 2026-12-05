package com.campus.qa.service;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.entity.AccountAudit;
import com.campus.qa.mapper.AccountAuditMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;
@Service
@RequiredArgsConstructor
public class AccountAuditService {
    public static final Set<String> ACTIONS=Set.of("REGISTER","CREATE","UPDATE","ISSUE_RECOVERY","ROTATE_RECOVERY","RESET_PASSWORD","CHANGE_PASSWORD");
    private final AccountAuditMapper mapper;
    @Transactional(propagation=Propagation.MANDATORY)
    public void record(Long operator, Long user, String action, String oldRole, String newRole, Integer oldStatus, Integer newStatus) {
        if (!ACTIONS.contains(action)) throw new IllegalArgumentException("审计操作类型无效");
        var row=new AccountAudit(); row.setOperatorId(operator); row.setUserId(user); row.setAction(action);
        row.setOldRole(oldRole); row.setNewRole(newRole); row.setOldStatus(oldStatus); row.setNewStatus(newStatus);
        row.setCreateTime(LocalDateTime.now(ZoneOffset.UTC));
        if (mapper.insert(row)!=1) throw new IllegalStateException("账号审计保存失败");
    }
    public record Page(List<AccountAudit> records,long total,int page,int size) {}
    public Page list(int page,int size,Long userId,Long operatorId,String action) {
        if(page<1 || page>100000 || size<1 || size>100 || (userId!=null && userId<1) ||
           (operatorId!=null && operatorId<1) || (action!=null && !ACTIONS.contains(action))) throw new IllegalArgumentException("审计筛选或分页参数无效");
        var query=new LambdaQueryWrapper<AccountAudit>();
        if(userId!=null)query.eq(AccountAudit::getUserId,userId);
        if(operatorId!=null)query.eq(AccountAudit::getOperatorId,operatorId);
        if(action!=null)query.eq(AccountAudit::getAction,action);
        long total=mapper.selectCount(query);
        query.orderByDesc(AccountAudit::getId).last("LIMIT "+size+" OFFSET "+((long)(page-1)*size));
        return new Page(mapper.selectList(query),total,page,size);
    }
}
