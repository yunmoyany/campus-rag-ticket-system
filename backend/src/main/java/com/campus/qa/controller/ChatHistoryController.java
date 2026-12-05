package com.campus.qa.controller;

import com.campus.qa.auth.CurrentUser;
import com.campus.qa.common.Result;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 当前登录用户自己的问答历史。
 * 严格按 user_id 过滤，避免任何账号看到他人的提问记录。
 */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatHistoryController {

    private final JdbcTemplate db;

    @GetMapping("/sessions")
    public Result<?> sessions(HttpServletRequest req) {
        Long uid = CurrentUser.get(req).getId();
        List<Map<String, Object>> rows = db.query(
            "SELECT s.id, s.title, s.create_time, s.update_time, s.is_star, s.archived, " +
            "  (SELECT COUNT(*) FROM chat_message m WHERE m.session_id = s.id) AS msg_count " +
            "FROM chat_session s WHERE s.user_id = ? ORDER BY s.update_time DESC LIMIT 50",
            (rs, n) -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getLong("id"));
                row.put("title", rs.getString("title"));
                row.put("createTime", rs.getString("create_time"));
                row.put("updateTime", rs.getString("update_time"));
                row.put("msgCount", rs.getInt("msg_count"));
                row.put("star", rs.getBoolean("is_star"));
                row.put("archived", rs.getBoolean("archived"));
                return row;
            }, uid);
        return Result.ok(rows);
    }

    /** 收藏 / 归档：只允许操作自己的会话。 */
    @PatchMapping("/sessions/{id}")
    public Result<?> patch(@PathVariable Long id, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        Long uid = CurrentUser.get(req).getId();
        if (body.containsKey("star")) {
            db.update("UPDATE chat_session SET is_star = ? WHERE id = ? AND user_id = ?",
                Boolean.TRUE.equals(body.get("star")), id, uid);
        }
        if (body.containsKey("archived")) {
            db.update("UPDATE chat_session SET archived = ? WHERE id = ? AND user_id = ?",
                Boolean.TRUE.equals(body.get("archived")), id, uid);
        }
        return Result.ok();
    }

    /** 删除自己的会话及其消息。 */
    @DeleteMapping("/sessions/{id}")
    public Result<?> remove(@PathVariable Long id, HttpServletRequest req) {
        Long uid = CurrentUser.get(req).getId();
        db.update("DELETE FROM chat_message WHERE session_id = ? AND EXISTS " +
            "(SELECT 1 FROM chat_session WHERE id = ? AND user_id = ?)", id, id, uid);
        db.update("DELETE FROM chat_session WHERE id = ? AND user_id = ?", id, uid);
        return Result.ok();
    }

    @GetMapping("/sessions/{id}/messages")
    public Result<?> messages(@PathVariable Long id, HttpServletRequest req) {
        Long uid = CurrentUser.get(req).getId();
        // 归属校验：会话不属于当前用户时直接拒绝，防止越权读取
        Integer owned = db.queryForObject(
            "SELECT COUNT(*) FROM chat_session WHERE id = ? AND user_id = ?", Integer.class, id, uid);
        if (owned == null || owned == 0) {
            return Result.ok(List.of());
        }
        List<Map<String, Object>> rows = db.query(
            "SELECT id, role, content, references_json, retrieve_score, feedback, create_time " +
            "FROM chat_message WHERE session_id = ? ORDER BY id",
            (rs, n) -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getLong("id"));
                row.put("role", rs.getString("role"));
                row.put("content", rs.getString("content"));
                row.put("references", rs.getString("references_json"));
                row.put("score", rs.getObject("retrieve_score"));
                row.put("feedback", rs.getInt("feedback"));
                row.put("createTime", rs.getString("create_time"));
                return row;
            }, id);
        return Result.ok(rows);
    }
}
