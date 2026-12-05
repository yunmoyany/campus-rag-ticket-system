package com.campus.qa.service;

import com.campus.qa.entity.ChatMessage;
import com.campus.qa.entity.ChatSession;
import com.campus.qa.mapper.ChatMessageMapper;
import com.campus.qa.mapper.ChatSessionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ChatHistoryService {
    private final ChatSessionMapper sessions;
    private final ChatMessageMapper messages;

    public record SavedAnswer(Long sessionId, Long messageId) {}

    // Only persistence holds a transaction; remote model calls run before this method.
    @Transactional
    public SavedAnswer save(Long userId, Long kbId, String question, String answer,
                            String references, double score, int latency) {
        return save(userId, kbId, question, answer, references, score, latency, null);
    }

    @Transactional
    public SavedAnswer save(Long userId, Long kbId, String question, String answer,
                            String references, double score, int latency, Integer tokenUsage) {
        ChatSession session = new ChatSession();
        session.setUserId(userId); session.setKbId(kbId);
        session.setTitle(question.substring(0, Math.min(20, question.length())));
        sessions.insert(session);
        ChatMessage userMessage = message(session.getId(), ChatMessage.ROLE_USER, question);
        messages.insert(userMessage);
        ChatMessage assistant = message(session.getId(), ChatMessage.ROLE_ASSISTANT, answer);
        assistant.setReferencesJson(references); assistant.setRetrieveScore(score); assistant.setLatencyMs(latency);
        // 模型未实际调用（兜底/演示）时保持 0，便于统计时区分
        assistant.setTokenUsage(tokenUsage == null ? 0 : tokenUsage);
        messages.insert(assistant);
        return new SavedAnswer(session.getId(), assistant.getId());
    }

    private ChatMessage message(Long sessionId, String role, String content) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(sessionId); message.setRole(role); message.setContent(content); message.setFeedback(0);
        return message;
    }
}
