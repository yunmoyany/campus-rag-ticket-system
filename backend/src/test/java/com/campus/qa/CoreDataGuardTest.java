package com.campus.qa;

import com.campus.qa.mapper.KbDocumentMapper;
import com.campus.qa.service.CoreDataGuard;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 核心数据守卫：只按资料名判定，通用词不误判，异常查询不影响问答。 */
class CoreDataGuardTest {

    private CoreDataGuard guard(String... names) {
        KbDocumentMapper mapper = mock(KbDocumentMapper.class);
        when(mapper.selectCoreFileNames(anyLong())).thenReturn(List.of(names));
        return new CoreDataGuard(mapper);
    }

    @Test void matchesQuestionThatQuotesTheCoreDocumentName() {
        var guard = guard("2026级学生学业成绩排名名单（内部）.txt");
        assertThat(guard.match(1L, "2026级学生学业成绩排名名单在哪里能查到"))
            .contains("2026级学生学业成绩排名名单（内部）");
    }

    @Test void matchesByDistinctiveTokenInsteadOfFullTitle() {
        var guard = guard("教职工季度考勤与薪酬核定表(2026).txt");
        assertThat(guard.match(1L, "季度考勤怎么核定的")).isPresent();
    }

    @Test void genericTitleWordsDoNotTriggerFalsePositives() {
        var guard = guard("武汉文理学院通知公示名单.txt");
        assertThat(guard.match(1L, "学校最近的通知在哪里看")).isEmpty();
    }

    @Test void unrelatedQuestionDoesNotMatch() {
        var guard = guard("2026级学生学业成绩排名名单（内部）.txt");
        assertThat(guard.match(1L, "图书馆周末开放到几点")).isEmpty();
    }

    @Test void missingQuestionOrNoCoreDocumentsIsSafe() {
        assertThat(guard().match(1L, "任何问题")).isEmpty();
        assertThat(guard("成绩名单.txt").match(1L, " ")).isEmpty();
        assertThat(guard("成绩名单.txt").match(null, "成绩名单")).isEmpty();
    }
}
