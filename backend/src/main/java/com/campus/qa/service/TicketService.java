package com.campus.qa.service;
import cn.hutool.json.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.qa.common.ApiException;
import com.campus.qa.entity.*;
import com.campus.qa.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
public class TicketService {
    private final TicketMapper tickets;
    private final TicketRecordMapper records;
    private final ChatMessageMapper messages;
    private final ChatSessionMapper sessions;
    private final KnowledgeService knowledge;
    @Transactional
    public synchronized Ticket create(Long userId, String title, String content, Long messageId) {
        Ticket ticket = new Ticket();
        if (messageId != null) {
            ChatMessage assistant = messages.selectById(messageId);
            if (assistant == null || !ChatMessage.ROLE_ASSISTANT.equals(assistant.getRole())) throw new ApiException(404,"回答不存在");
            ChatSession session = sessions.selectOwnedForUpdate(assistant.getSessionId(), userId);
            if (session == null || !userId.equals(session.getUserId())) throw new ApiException(403,"不能提交其他用户的对话");
            Ticket existing = tickets.selectOne(new LambdaQueryWrapper<Ticket>().eq(Ticket::getSessionId,session.getId()));
            if (existing != null) return existing;
            var question = messages.selectList(new LambdaQueryWrapper<ChatMessage>().eq(ChatMessage::getSessionId,session.getId())
                .eq(ChatMessage::getRole,ChatMessage.ROLE_USER).orderByDesc(ChatMessage::getId).last("LIMIT 1"));
            if (question.isEmpty()) throw new IllegalArgumentException("对话问题不存在");
            title = question.get(0).getContent(); content = title; ticket.setSessionId(session.getId());
            ticket.setContextJson(new JSONObject().set("question",title).set("answer",assistant.getContent())
                .set("references",JSONUtil.parseArray(Objects.requireNonNullElse(assistant.getReferencesJson(),"[]")))
                .set("score",assistant.getRetrieveScore()).toString());
            ticket.setSource(Ticket.SOURCE_AI_FALLBACK);
        } else {
            ticket.setSource(Ticket.SOURCE_MANUAL);
            if (title != null && title.trim().length() > 100) throw new IllegalArgumentException("咨询标题不能超过100字");
        }
        if (title == null || title.isBlank() || content == null || content.isBlank() || content.length() > 10000)
            throw new IllegalArgumentException("请填写咨询标题及内容，内容不能超过10000字");
        title = title.trim(); content = content.trim();
        ticket.setTitle(title.substring(0,Math.min(100,title.length()))); ticket.setContent(content);
        ticket.setTicketNo("TK" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) +
            UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase());
        ticket.setUserId(userId); ticket.setCategory("校园咨询"); ticket.setPriority("NORMAL"); ticket.setStatus(Ticket.STATUS_PENDING);
        ticket.setCreateTime(LocalDateTime.now()); tickets.insert(ticket);
        record(ticket,userId,TicketRecord.ACTION_CREATE,null,"已提交咨询，等待管理员处理"); return ticket;
    }
    public List<Ticket> list(SysUser user, String status) {
        if (status != null && !Set.of("PENDING","PROCESSING","RESOLVED").contains(status)) throw new IllegalArgumentException("无效状态");
        return tickets.selectList(new LambdaQueryWrapper<Ticket>()
            .eq(!"ADMIN".equals(user.getRole()),Ticket::getUserId,user.getId()).eq(status != null,Ticket::getStatus,status)
            .orderByDesc(Ticket::getCreateTime).orderByDesc(Ticket::getId).last("LIMIT 200"));
    }
    public record TicketPage(List<Ticket> records, long total, int page, int size, Map<String,Long> counts) {}
    public TicketPage page(SysUser user, String status, String keyword, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw new IllegalArgumentException("页码需大于0，每页数量需为1至100");
        if (status != null && !status.isBlank() && !Set.of("PENDING","PROCESSING","RESOLVED").contains(status))
            throw new IllegalArgumentException("无效状态");
        String term = keyword == null ? "" : keyword.trim();
        if (term.length() > 100) throw new IllegalArgumentException("搜索词不能超过100字");
        // Treat SQL LIKE wildcards as literal user input, using an explicit escape character.
        String pattern = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var query = scoped(user).eq(status != null && !status.isBlank(), Ticket::getStatus, status);
        if (!term.isEmpty()) query.and(q -> q.apply("LOWER(title) LIKE LOWER({0}) ESCAPE '!'", pattern)
            .or().apply("LOWER(ticket_no) LIKE LOWER({0}) ESCAPE '!'", pattern));
        long total = tickets.selectCount(query);
        var rows = tickets.selectList(query.orderByDesc(Ticket::getCreateTime).orderByDesc(Ticket::getId)
            .last("LIMIT " + size + " OFFSET " + ((long) (page - 1) * size)));
        Map<String,Long> counts = new LinkedHashMap<>();
        for (String state : List.of("PENDING", "PROCESSING", "RESOLVED"))
            counts.put(state, tickets.selectCount(scoped(user).eq(Ticket::getStatus, state)));
        return new TicketPage(rows, total, page, size, counts);
    }
    private LambdaQueryWrapper<Ticket> scoped(SysUser user) {
        return new LambdaQueryWrapper<Ticket>().eq(!"ADMIN".equals(user.getRole()), Ticket::getUserId, user.getId());
    }
    private void requireAdmin(SysUser user) {
        if (!"ADMIN".equals(user.getRole())) throw new ApiException(403,"需要管理员权限");
    }
    private Ticket lockedForAdmin(Long id, SysUser user) {
        requireAdmin(user);
        Ticket ticket = tickets.selectForUpdate(id);
        if (ticket == null) throw new ApiException(404,"工单不存在");
        return ticket;
    }
    public Ticket accessible(Long id, SysUser user) {
        Ticket t = tickets.selectById(id);
        if (t == null || (!"ADMIN".equals(user.getRole()) && !user.getId().equals(t.getUserId()))) throw new ApiException(404,"工单不存在");
        return t;
    }
    public Map<String,Object> detail(Long id, SysUser user) {
        Ticket ticket = accessible(id,user);
        var history = records.selectList(new LambdaQueryWrapper<TicketRecord>().eq(TicketRecord::getTicketId,id).orderByAsc(TicketRecord::getId));
        var docs = knowledge.listDocuments().stream().filter(d -> id.equals(d.getSourceTicketId())).toList();
        Map<String,Object> result = new HashMap<>(); result.put("ticket",ticket); result.put("records",history);
        result.put("knowledge",docs.isEmpty() ? null : Map.of("id",docs.get(0).getId(),"status",knowledge.forDisplay(docs.get(0)).getStatus()));
        return result;
    }
    @Transactional
    public Ticket start(Long id, SysUser user) {
        Ticket t = lockedForAdmin(id,user);
        if (!Ticket.STATUS_PENDING.equals(t.getStatus())) throw new IllegalStateException("仅待处理工单可以开始处理");
        return transition(t,user.getId(),Ticket.STATUS_PROCESSING,TicketRecord.ACTION_ASSIGN,"管理员开始处理");
    }
    @Transactional
    public Ticket reply(Long id, SysUser user, String content, boolean resolve) {
        if (content == null || content.isBlank() || content.length() > 10000) throw new IllegalArgumentException("回复需为1至10000字");
        Ticket t = lockedForAdmin(id,user);
        if (Ticket.STATUS_RESOLVED.equals(t.getStatus())) throw new IllegalStateException("该工单已解决");
        if (resolve) return transition(t,user.getId(),Ticket.STATUS_RESOLVED,TicketRecord.ACTION_RESOLVE,content);
        if (Ticket.STATUS_PENDING.equals(t.getStatus())) t = transition(t,user.getId(),Ticket.STATUS_PROCESSING,TicketRecord.ACTION_ASSIGN,"管理员开始处理");
        record(t,user.getId(),TicketRecord.ACTION_REPLY,t.getStatus(),content); return t;
    }
    public KbDocument deposit(Long id, SysUser user, String title, String content) {
        requireAdmin(user);
        Ticket t = accessible(id,user);
        if (!Ticket.STATUS_RESOLVED.equals(t.getStatus())) throw new IllegalStateException("请先回复并解决工单，再整理为公开知识");
        return knowledge.forDisplay(knowledge.depositFromTicket(id, user.getId(), title, content));
    }
    private Ticket transition(Ticket t, Long operator, String target, String action, String content) {
        String before = t.getStatus();
        var update = new LambdaUpdateWrapper<Ticket>().eq(Ticket::getId,t.getId()).eq(Ticket::getStatus,before)
            .set(Ticket::getStatus,target).set(Ticket::getAssigneeId,operator);
        if (Ticket.STATUS_RESOLVED.equals(target)) update.set(Ticket::getFinishTime,LocalDateTime.now());
        if (t.getAssignTime() == null) update.set(Ticket::getAssignTime,LocalDateTime.now());
        if (tickets.update(null,update) != 1) throw new ApiException(409,"工单已被更新，请刷新后重试");
        t.setStatus(target); record(t,operator,action,before,content); return tickets.selectById(t.getId());
    }
    private void record(Ticket ticket, Long userId, String action, String from, String content) {
        TicketRecord r = new TicketRecord(); r.setTicketId(ticket.getId()); r.setOperatorId(userId); r.setAction(action);
        r.setFromStatus(from); r.setToStatus(ticket.getStatus()); r.setContent(content); r.setCreateTime(LocalDateTime.now()); records.insert(r);
    }

    /** 学生对已解决工单评价；一人一单只评一次，重复提交覆盖。 */
    public Ticket rate(Long id, com.campus.qa.entity.SysUser user, int rating, String comment) {
        Ticket t = tickets.selectById(id);
        if (t == null) throw new ApiException(404, "工单不存在");
        if (!Objects.equals(t.getUserId(), user.getId())) throw new ApiException(403, "只能评价自己的工单");
        if (!Ticket.STATUS_RESOLVED.equals(t.getStatus()) && !Ticket.STATUS_CLOSED.equals(t.getStatus()))
            throw new ApiException(400, "工单解决后才能评价");
        t.setRating(rating);
        t.setRatingComment(comment);
        t.setRatedAt(java.time.LocalDateTime.now());
        tickets.updateById(t);
        return t;
    }

    /** 学生关闭自己的工单，无需管理员参与。 */
    public Ticket close(Long id, com.campus.qa.entity.SysUser user) {
        Ticket t = tickets.selectById(id);
        if (t == null) throw new ApiException(404, "工单不存在");
        if (!Objects.equals(t.getUserId(), user.getId())) throw new ApiException(403, "只能关闭自己的工单");
        if (Ticket.STATUS_CLOSED.equals(t.getStatus())) return t;
        t.setStatus(Ticket.STATUS_CLOSED);
        t.setFinishTime(java.time.LocalDateTime.now());
        tickets.updateById(t);
        return t;
    }
}
