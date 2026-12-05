package com.campus.qa;

import com.campus.qa.entity.DataLevel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 数据分级的取值与可见范围：核心数据不进任何角色的检索集合。 */
class DataLevelTest {

    @Test void guestSeesOnlyPublic() {
        assertThat(DataLevel.retrievableFor(true)).containsExactly(DataLevel.PUBLIC.code());
        assertThat(DataLevel.retrievableFor(true)).doesNotContain(DataLevel.OFFICE.code(), DataLevel.CORE.code());
    }

    @Test void loggedInUserSeesPublicAndOffice() {
        assertThat(DataLevel.retrievableFor(false)).containsExactly(DataLevel.PUBLIC.code(), DataLevel.OFFICE.code());
        assertThat(DataLevel.retrievableFor(false)).doesNotContain(DataLevel.CORE.code());
    }

    @Test void coreIsNeverRetrievableButCanBeInspectedByAdmin() {
        assertThat(DataLevel.retrievableFor(true)).doesNotContain(DataLevel.CORE.code());
        assertThat(DataLevel.retrievableFor(false)).doesNotContain(DataLevel.CORE.code());
        // 检索评估是管理视角，可显式对照核心数据
        assertThat(DataLevel.all()).containsExactly(DataLevel.PUBLIC.code(), DataLevel.OFFICE.code(), DataLevel.CORE.code());
    }

    @Test void unknownOrMissingLevelFallsBackToPublic() {
        assertThat(DataLevel.of(null)).isEqualTo(DataLevel.PUBLIC.code());
        assertThat(DataLevel.of("")).isEqualTo(DataLevel.PUBLIC.code());
        assertThat(DataLevel.of("SECRET")).isEqualTo(DataLevel.PUBLIC.code());
        assertThat(DataLevel.normalize(" office ")).isEqualTo(DataLevel.OFFICE.code());
        assertThat(DataLevel.normalize("secret")).isNull();
    }

    @Test void labelsAreChineseForDisplay() {
        assertThat(List.of(DataLevel.labelOf("PUBLIC"), DataLevel.labelOf("OFFICE"), DataLevel.labelOf("CORE")))
            .containsExactly("公开", "办公信息", "核心数据");
    }
}
