package com.campus.qa;

import com.campus.qa.service.rag.PromptBuilder;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PromptBuilderTest {
    private final PromptBuilder prompts = new PromptBuilder();

    @Test void onlyCompleteSentinelIsTreatedAsNoAnswer() {
        assertThat(prompts.isNoAnswer("  " + PromptBuilder.NO_ANSWER_SENTINEL + "\n")).isTrue();
        assertThat(prompts.isNoAnswer("缓考应在考试前申请。[来源: 1]\n火星补贴：" + PromptBuilder.NO_ANSWER_SENTINEL)).isFalse();
        assertThat(prompts.isNoAnswer(null)).isFalse();
    }

    @Test void promptAsksForSupportedPartsAndLimitsUnsupportedParts() {
        assertThat(prompts.buildSystemPrompt())
            .contains("分别判断问题中的每个事项", "对资料不足的事项", "只有当所有事项都无法", "不要用已有事项的规则推断缺失事项");
    }
}
