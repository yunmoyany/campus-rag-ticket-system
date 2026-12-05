package com.campus.qa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;

/** Register the document and its ticket audit in one short transaction, before model calls. */
@Service
@RequiredArgsConstructor
public class KnowledgeDocumentRegistrar {
    private final KbDocumentMapper documents;
    private final TicketMapper tickets;
    private final TicketRecordMapper records;
    private final SysUserMapper users;

    @Transactional
    public void register(KbDocument document, Long operatorId) {
        if (document.getSourceTicketId() == null) { documents.insert(document); return; }
        SysUser operator = operatorId == null ? null : users.selectById(operatorId);
        if (operator == null || !"ADMIN".equals(operator.getRole()) || !Integer.valueOf(1).equals(operator.getStatus()))
            throw new ApiException(403, "需要管理员权限");
        Ticket ticket = tickets.selectForUpdate(document.getSourceTicketId());
        if (ticket == null) throw new ApiException(404, "工单不存在");
        if (!Ticket.STATUS_RESOLVED.equals(ticket.getStatus())) throw new IllegalStateException("请先解决工单再整理知识");
        if (documents.selectCount(new LambdaQueryWrapper<KbDocument>().eq(KbDocument::getSourceTicketId, ticket.getId())) > 0)
            throw new ApiException(409, "该工单已有知识条目，请在资料管理中查看");
        documents.insert(document);
        TicketRecord record = new TicketRecord(); record.setTicketId(ticket.getId()); record.setOperatorId(operatorId);
        record.setAction(TicketRecord.ACTION_DEPOSIT); record.setFromStatus(ticket.getStatus()); record.setToStatus(ticket.getStatus());
        record.setContent("已确认并提交知识条目处理：" + document.getFileName()); record.setCreateTime(LocalDateTime.now());
        records.insert(record);
    }
}
