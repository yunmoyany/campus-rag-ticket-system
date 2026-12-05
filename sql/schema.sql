-- MySQL 客户端入口。请从项目根目录执行：
-- mysql --default-character-set=utf8mb4 -uroot -p -e "source sql/schema.sql"
-- 建表定义统一维护在 backend/src/main/resources/schema.sql，不重复复制。
CREATE DATABASE IF NOT EXISTS campus_qa DEFAULT CHARACTER SET utf8mb4;
USE campus_qa;
SOURCE backend/src/main/resources/schema.sql;
