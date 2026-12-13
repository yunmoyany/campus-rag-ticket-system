package com.campus.qa.config;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.*;
/**
 * 轻量结构迁移：只做"补列 / 补索引"，不删表、不改写业务数据，便于旧库原地升级。
 */
@Component
@DependsOnDatabaseInitialization
public class SchemaMigration implements InitializingBean {
    private final DataSource source;
    public SchemaMigration(DataSource source) { this.source = source; }

    @Override public void afterPropertiesSet() throws SQLException {
        // Compatible with the previous deliverable; no drop or data rewrite.
        try (Connection c = source.getConnection()) {
            ensureColumn(c, "kb_document", "embedding_signature", "ALTER TABLE kb_document ADD COLUMN embedding_signature VARCHAR(80)");
            // 数据分级列：存量资料统一按公开处理，避免升级后整库检索不到。
            if (ensureColumn(c, "kb_document", "visibility", "ALTER TABLE kb_document ADD COLUMN visibility VARCHAR(20) DEFAULT 'PUBLIC'")) {
                try (Statement statement = c.createStatement()) {
                    statement.executeUpdate("UPDATE kb_document SET visibility = 'PUBLIC' WHERE visibility IS NULL");
                }
            }
            createIndex(c, "idx_kb_document_visibility", "CREATE INDEX idx_kb_document_visibility ON kb_document (kb_id, visibility, status)");
            // 内容分类与来源单位：存量资料先置为"其他/未标注"，再由资料管理页或回填脚本补齐。
            if (ensureColumn(c, "kb_document", "category", "ALTER TABLE kb_document ADD COLUMN category VARCHAR(20) DEFAULT 'OTHER'")) {
                try (Statement statement = c.createStatement()) {
                    statement.executeUpdate("UPDATE kb_document SET category = 'OTHER' WHERE category IS NULL");
                }
            }
            ensureColumn(c, "kb_document", "source_site", "ALTER TABLE kb_document ADD COLUMN source_site VARCHAR(50)");
            createIndex(c, "idx_kb_document_category", "CREATE INDEX idx_kb_document_category ON kb_document (kb_id, category)");

            // 分类字典：建表 → 播种内置分类 → 文档挂 category_id → 用旧的 category 代码回填
            createCategoryTable(c);
            seedCategories(c);
            if (ensureColumn(c, "kb_document", "category_id", "ALTER TABLE kb_document ADD COLUMN category_id BIGINT")) {
                backfillCategoryId(c);
            }
            createIndex(c, "idx_kb_document_category_id", "CREATE INDEX idx_kb_document_category_id ON kb_document (category_id)");

            // 工单满意度评价列：兼容旧库原地升级
            ensureColumn(c, "ticket", "rating", "ALTER TABLE ticket ADD COLUMN rating TINYINT");
            ensureColumn(c, "ticket", "rating_comment", "ALTER TABLE ticket ADD COLUMN rating_comment VARCHAR(500)");
            ensureColumn(c, "ticket", "rated_at", "ALTER TABLE ticket ADD COLUMN rated_at DATETIME");

            // 聊天会话收藏与归档列：兼容旧库原地升级
            ensureColumn(c, "chat_session", "is_star", "ALTER TABLE chat_session ADD COLUMN is_star BOOLEAN NOT NULL DEFAULT FALSE");
            ensureColumn(c, "chat_session", "archived", "ALTER TABLE chat_session ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE");

            // 资料查阅次数列：支撑常用资料热度排序，兼容旧库原地升级
            ensureColumn(c, "kb_document", "view_count", "ALTER TABLE kb_document ADD COLUMN view_count INT NOT NULL DEFAULT 0");

            // 多模型供应商配置表：兼容旧库原地升级（严禁自动插入空白占位厂商记录）
            createLlmProviderTable(c);
        }
    }

    /** @return 是否新建了该列（true 表示需要在调用方补数据） */
    private boolean ensureColumn(Connection c, String table, String column, String ddl) throws SQLException {
        // 极简库/半成品库可能根本没有这张表：跳过而不是让启动失败
        if (!tableExists(c, table)) return false;
        try (ResultSet columns = c.getMetaData().getColumns(c.getCatalog(), null, table, column)) {
            if (columns.next()) return false;
        }
        try (Statement statement = c.createStatement()) {
            statement.executeUpdate(ddl);
        } catch (SQLException e) {
            // 并发启动或方言差异：列已存在则忽略，其余异常照常抛出
            try (ResultSet columns = c.getMetaData().getColumns(c.getCatalog(), null, table, column)) {
                if (columns.next()) return false;
            }
            throw e;
        }
        return true;
    }

    private boolean tableExists(Connection c, String table) throws SQLException {
        try (ResultSet tables = c.getMetaData().getTables(c.getCatalog(), null, table, new String[]{"TABLE"})) {
            return tables.next();
        }
    }

    /** 分类字典表：空库由 schema.sql 建，旧库在这里补。 */
    private void createCategoryTable(Connection c) throws SQLException {
        try (Statement statement = c.createStatement()) {
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS kb_category (
                    id BIGINT NOT NULL AUTO_INCREMENT,
                    code VARCHAR(20),
                    name VARCHAR(50) NOT NULL,
                    sort_no INT NOT NULL DEFAULT 0,
                    builtin TINYINT NOT NULL DEFAULT 0,
                    description VARCHAR(200),
                    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (id),
                    UNIQUE KEY uk_kb_category_name (name),
                    UNIQUE KEY uk_kb_category_code (code)
                )""");
        }
    }

    /** 内置分类来自官网栏目归一（见 docs/数据分级设计.md），只在表为空时播种。 */
    private void seedCategories(Connection c) throws SQLException {
        try (Statement statement = c.createStatement(); ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM kb_category")) {
            if (rs.next() && rs.getLong(1) > 0) return;
        }
        String[][] seeds = {
            {"PROFILE", "机构概况", "10", "学校概况、院系介绍、领导机构、发展规划"},
            {"RULE", "规章制度", "20", "规章制度、管理制度、办法条例、政策法规"},
            {"GUIDE", "办事指南", "30", "办事流程、服务指南、常见问题"},
            {"ACADEMIC", "考试学籍", "40", "教务通知、学籍学历、考试安排、课程与培养"},
            {"ADMISSION", "招生就业", "50", "招生公告、专业介绍、专升本、就业"},
            {"NOTICE", "通知公告", "60", "通知、公告、公示、通报"},
            {"FEE", "收费标准", "70", "收费目录、票据、财务价格"},
            {"OTHER", "其他", "99", "未归类"}
        };
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO kb_category (code, name, sort_no, builtin, description, create_time) VALUES (?,?,?,1,?,CURRENT_TIMESTAMP)")) {
            for (String[] seed : seeds) {
                ps.setString(1, seed[0]);
                ps.setString(2, seed[1]);
                ps.setInt(3, Integer.parseInt(seed[2]));
                ps.setString(4, seed[3]);
                ps.executeUpdate();
            }
        }
    }

    /** 旧数据只有 category 代码，按代码挂到分类主键；挂不上的归"其他"。 */
    private void backfillCategoryId(Connection c) throws SQLException {
        try (Statement statement = c.createStatement()) {
            statement.executeUpdate("""
                UPDATE kb_document SET category_id = (SELECT c.id FROM kb_category c WHERE c.code = kb_document.category)
                WHERE category_id IS NULL""");
            statement.executeUpdate("""
                UPDATE kb_document SET category_id = (SELECT c.id FROM kb_category c WHERE c.code = 'OTHER')
                WHERE category_id IS NULL""");
        }
    }

    /** 多模型供应商配置表：空库由 schema.sql 建，旧库在这里原地补建。 */
    private void createLlmProviderTable(Connection c) throws SQLException {
        try (Statement statement = c.createStatement()) {
            statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS llm_provider (
                    id BIGINT NOT NULL AUTO_INCREMENT,
                    name VARCHAR(100) NOT NULL,
                    provider_type VARCHAR(50) NOT NULL,
                    base_url VARCHAR(500) NOT NULL,
                    completions_path VARCHAR(200) NOT NULL DEFAULT '/v1/chat/completions',
                    api_key_encrypted TEXT,
                    api_key_mask VARCHAR(100),
                    models_json TEXT,
                    default_model VARCHAR(150),
                    is_default TINYINT NOT NULL DEFAULT 0,
                    enabled TINYINT NOT NULL DEFAULT 1,
                    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (id)
                )""");
        }
    }

    /** 索引只影响性能，建不上不应阻断启动。 */
    private void createIndex(Connection c, String name, String ddl) {        try (ResultSet indexes = c.getMetaData().getIndexInfo(c.getCatalog(), null, "kb_document", false, false)) {
            while (indexes.next()) if (name.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) return;
        } catch (SQLException ignored) {
            return;
        }
        try (Statement statement = c.createStatement()) { statement.executeUpdate(ddl); }
        catch (SQLException ignored) { /* 方言不支持或已存在 */ }
    }
}
