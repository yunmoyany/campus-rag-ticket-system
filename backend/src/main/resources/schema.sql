-- ============================================================
-- 校园智能问答与工单协同系统 · 建表脚本
-- 数据库：MySQL 8.0+  字符集：utf8mb4
-- 用法：mysql -uroot -p < schema.sql
-- ============================================================


-- ------------------------------------------------------------
-- 1. 用户表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS sys_user (
    id          BIGINT       NOT NULL AUTO_INCREMENT ,
    username    VARCHAR(50)  NOT NULL ,
    password    VARCHAR(100) NOT NULL ,
    real_name   VARCHAR(50)           ,
    role        VARCHAR(20)  NOT NULL DEFAULT 'STUDENT' ,
    dept        VARCHAR(50)           ,
    phone       VARCHAR(20)           ,
    status      TINYINT      NOT NULL DEFAULT 1 ,
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
);

-- ------------------------------------------------------------
-- 账号会话、找回、管理协调与审计
-- Session data contains SHA-256 hashes only; existing accounts/passwords are preserved.
CREATE TABLE IF NOT EXISTS auth_session (
    token_hash VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    expires_at DATETIME NOT NULL,
    PRIMARY KEY (token_hash),
    KEY idx_auth_session_user (user_id),
    KEY idx_auth_session_expiry (expires_at)
);
CREATE TABLE IF NOT EXISTS account_recovery (
    user_id BIGINT NOT NULL,
    secret_hash VARCHAR(64) NOT NULL,
    expires_at DATETIME,
    PRIMARY KEY (user_id)
);
CREATE TABLE IF NOT EXISTS account_guard (id INT NOT NULL PRIMARY KEY);
CREATE TABLE IF NOT EXISTS account_audit (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    operator_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    action VARCHAR(30) NOT NULL,
    old_role VARCHAR(20), new_role VARCHAR(20),
    old_status TINYINT, new_status TINYINT,
    create_time DATETIME NOT NULL,
    KEY idx_account_audit_user (user_id, id),
    KEY idx_account_audit_operator (operator_id, id)
);
INSERT INTO account_guard (id) SELECT 1 WHERE NOT EXISTS (SELECT 1 FROM account_guard WHERE id=1);
-- ------------------------------------------------------------
-- 2. 知识库表（切分策略、返回条数和检索分数阈值）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS kb_knowledge_base (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    name            VARCHAR(100) NOT NULL ,
    description     VARCHAR(500)          ,
    split_strategy  VARCHAR(20)  NOT NULL DEFAULT 'OVERLAP' ,
    chunk_size      INT          NOT NULL DEFAULT 400 ,
    chunk_overlap   INT          NOT NULL DEFAULT 80  ,
    top_k           INT          NOT NULL DEFAULT 5   ,
    alpha           DECIMAL(3,2) NOT NULL DEFAULT 0.50 , -- 历史兼容列，当前检索不使用
    score_threshold DECIMAL(4,3) NOT NULL DEFAULT 0.350 ,
    created_by      BIGINT                ,
    create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

-- ------------------------------------------------------------
-- 3. 资料分类字典（可管理：改名、排序、新增、删除前需迁移文档）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS kb_category (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    code        VARCHAR(20)          ,   -- 仅内置分类使用，与官网栏目归一规则对应
    name        VARCHAR(50) NOT NULL ,
    sort_no     INT         NOT NULL DEFAULT 0 ,
    builtin     TINYINT     NOT NULL DEFAULT 0 ,
    description VARCHAR(200)         ,   -- 对应哪些官网原始栏目，便于核对归类依据
    create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_kb_category_name (name),
    UNIQUE KEY uk_kb_category_code (code)
);

-- ------------------------------------------------------------
-- 4. 文档表（状态机：PENDING -> PARSING -> EMBEDDING -> READY / FAILED）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS kb_document (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    kb_id            BIGINT       NOT NULL ,
    file_name        VARCHAR(255) NOT NULL ,
    file_type        VARCHAR(20)           ,
    file_size        BIGINT                ,
    file_path        VARCHAR(500)          ,
    status           VARCHAR(20)  NOT NULL DEFAULT 'PENDING' ,
    embedding_signature VARCHAR(80),
    chunk_count      INT          NOT NULL DEFAULT 0 ,
    char_count       INT          NOT NULL DEFAULT 0 ,
    error_msg        VARCHAR(500)          ,
    source_type      VARCHAR(20)  NOT NULL DEFAULT 'UPLOAD' ,
    source_ticket_id BIGINT                ,
    upload_time      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- 数据分级：PUBLIC 公开 / OFFICE 办公信息（仅登录可见）/ CORE 核心数据（不检索，只走工单）
    visibility       VARCHAR(20)  NOT NULL DEFAULT 'PUBLIC' ,
    -- 内容分类（固定字典）：ADMISSION/ACADEMIC/RULE/PROFILE/NOTICE/GUIDE/FEE/OTHER
    category         VARCHAR(20)  NOT NULL DEFAULT 'OTHER' ,
    -- 分类主键：资料管理以 kb_category 为准，名称可改而不影响文档
    category_id      BIGINT                ,
    -- 来源单位（站点），如 教务处、财务处；工单按部门分派的依据
    source_site      VARCHAR(50)           ,
    -- 学生端查阅次数：用于"常用资料"热度排序
    view_count       INT          NOT NULL DEFAULT 0 ,
    PRIMARY KEY (id), UNIQUE KEY uk_source_ticket (source_ticket_id),
    KEY idx_kb_document_visibility (kb_id, visibility, status),
    KEY idx_kb_document_category (kb_id, category),
    KEY idx_kb_document_category_id (category_id)
);

-- ------------------------------------------------------------
-- 4. 文档块表（★ 含向量，检索的基本单位）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS kb_chunk (
    id          BIGINT   NOT NULL AUTO_INCREMENT,
    kb_id       BIGINT   NOT NULL ,
    doc_id      BIGINT   NOT NULL ,
    chunk_index INT      NOT NULL ,
    content     TEXT     NOT NULL ,
    embedding   MEDIUMTEXT        ,
    dim         INT               ,
    char_count  INT      NOT NULL DEFAULT 0 ,
    page_no     INT               ,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

-- ------------------------------------------------------------
-- 5. 会话表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS chat_session (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL,
    kb_id       BIGINT                ,
    title       VARCHAR(200)          ,
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ,
    is_star     BOOLEAN      NOT NULL DEFAULT FALSE ,
    archived    BOOLEAN      NOT NULL DEFAULT FALSE ,
    PRIMARY KEY (id)
);

-- ------------------------------------------------------------
-- 6. 消息表（★ 含引用出处 / 检索得分 / 时延）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS chat_message (
    id              BIGINT   NOT NULL AUTO_INCREMENT,
    session_id      BIGINT   NOT NULL,
    role            VARCHAR(20) NOT NULL ,
    content         TEXT     NOT NULL,
    references_json TEXT              ,
    retrieve_score  DOUBLE            ,
    latency_ms      INT               ,
    token_usage     INT               ,
    feedback        TINYINT  NOT NULL DEFAULT 0 ,
    create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

-- ------------------------------------------------------------
-- 7. 工单表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ticket (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    ticket_no   VARCHAR(32)  NOT NULL ,
    session_id  BIGINT                ,
    user_id     BIGINT       NOT NULL ,
    title       VARCHAR(200) NOT NULL,
    content     TEXT                  ,
    category    VARCHAR(50)           ,
    priority    VARCHAR(10)  NOT NULL DEFAULT 'NORMAL' ,
    status      VARCHAR(20)  NOT NULL DEFAULT 'PENDING' ,
    assignee_id BIGINT                ,
    source      VARCHAR(20)  NOT NULL DEFAULT 'MANUAL' ,
    context_json TEXT                 ,
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    assign_time DATETIME,
    finish_time DATETIME,
    deadline    DATETIME              ,
    rating          TINYINT           ,
    rating_comment  VARCHAR(500)      ,
    rated_at        DATETIME          ,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ticket_no (ticket_no), UNIQUE KEY uk_ticket_session (session_id)
);

-- ------------------------------------------------------------
-- 8. 工单流转记录表
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ticket_record (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    ticket_id   BIGINT      NOT NULL,
    operator_id BIGINT               ,
    action      VARCHAR(30) NOT NULL ,
    from_status VARCHAR(20)          ,
    to_status   VARCHAR(20)          ,
    content     TEXT                 ,
    create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

-- ------------------------------------------------------------
-- 9. 问答评估日志表（★ 实验数据来源）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS qa_eval_log (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    kb_id             BIGINT               ,
    question          TEXT        NOT NULL ,
    expected_chunk_id BIGINT               ,
    hit_chunk_ids     TEXT                 ,
    hit_rank          INT         NOT NULL DEFAULT 0 ,
    top1_score        DOUBLE               ,
    strategy          VARCHAR(20) NOT NULL ,
    alpha             DECIMAL(3,2)         , -- 历史评估记录兼容列
    latency_ms        INT                  ,
    create_time       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);

-- 管理员对实际回答的人工评测；批次由评测人自行约定，避免混合不同实验条件。
CREATE TABLE IF NOT EXISTS answer_manual_evaluation (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    batch_name VARCHAR(100) NOT NULL,
    case_label VARCHAR(200) NOT NULL,
    answer_score INT NOT NULL,
    citation_total INT NOT NULL,
    citation_valid INT NOT NULL,
    expected_uncovered TINYINT NOT NULL,
    refused TINYINT NOT NULL,
    note VARCHAR(1000),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- ------------------------------------------------------------
-- 10. 多模型供应商配置表（API Key 经 AES-256-GCM 加密落库，不明文存储）
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS llm_provider (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    name              VARCHAR(100)  NOT NULL,
    provider_type     VARCHAR(50)   NOT NULL,
    base_url          VARCHAR(500)  NOT NULL,
    completions_path  VARCHAR(200)  NOT NULL DEFAULT '/v1/chat/completions',
    api_key_encrypted TEXT,
    api_key_mask      VARCHAR(100),
    models_json       TEXT,
    default_model     VARCHAR(150),
    is_default        TINYINT       NOT NULL DEFAULT 0,
    enabled           TINYINT       NOT NULL DEFAULT 1,
    create_time       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
);




