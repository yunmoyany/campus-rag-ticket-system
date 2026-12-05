package com.campus.qa;
import com.campus.qa.config.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;
class ConfigurationTest {
    @Test void credentialAndEndpointMistakesAreRejectedWithoutEchoingSecrets() {
        assertThatThrownBy(()->ModelConfigurationValidator.validateBaseUrl("https://user:private-key@example.com/v1","CHAT_BASE_URL"))
            .hasMessageContaining("CHAT_BASE_URL").hasMessageNotContaining("private-key");
        assertThatThrownBy(()->ModelConfigurationValidator.validateBaseUrl("https://example.com/v1/chat/completions","CHAT_BASE_URL"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatCode(()->ModelConfigurationValidator.validateBaseUrl("http://127.0.0.1:9999/v1/","EMBED_BASE_URL")).doesNotThrowAnyException();
        var props=new LlmProperties();props.setChatApiKey("private-chat-key");props.setEmbedApiKey("private-embed-key");
        assertThat(props.toString()).doesNotContain("private-chat-key","private-embed-key");
    }
    @Test void legacySchemaIsUpgradedWithoutDeletingDataAndUpgradeIsIdempotent() throws Exception {
        var source=new DriverManagerDataSource("jdbc:h2:mem:migration-tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
        try(var c=source.getConnection();var s=c.createStatement()) {
            s.executeUpdate("CREATE TABLE kb_document(id BIGINT PRIMARY KEY, file_name VARCHAR(100))");
            s.executeUpdate("INSERT INTO kb_document VALUES(1,'keep-this.txt')");
        }
        var migration=new SchemaMigration(source);migration.afterPropertiesSet();migration.afterPropertiesSet();
        try(var c=source.getConnection();var s=c.createStatement();var result=s.executeQuery("SELECT file_name,embedding_signature FROM kb_document WHERE id=1")) {
            assertThat(result.next()).isTrue(); assertThat(result.getString(1)).isEqualTo("keep-this.txt");assertThat(result.getString(2)).isNull();
        }
    }
}

