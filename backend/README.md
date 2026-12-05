# Java 后端

使用 Java 17+、Spring Boot 3、MyBatis-Plus。完整功能范围、演示账号、真实模型配置和启动方式见 [项目说明](../README.md)。

默认 demo 配置使用 H2 文件数据库、本地词汇向量和原文摘录。生产 mysql 配置使用真实 embeddings 与 chat/completions 接口。

运行：mvn spring-boot:run
测试：mvn test
打包：mvn package

本版没有客服角色、自动派单、自动创建工单或实验统计看板。数据库保留原始实体，未使用字段供未来扩展。

后端补强：工单分页与搜索、按权限统计全部工单、事务内工单状态锁、服务层管理员校验、问答记录原子保存、统一参数错误响应和入库响应字段隐藏。接口约定见 [核心接口](../docs/核心接口.md)。`BackendReliabilityTest` 覆盖超过 200 条工单的分页、用户隔离、并发流转与失败回滚，使用独立 H2 内存数据库，不调用真实模型。
