# DeepSeek 接入状态

本项目已经配置并实际验证 DeepSeek 官方对话接口。

## 当前配置

- 对话地址：https://api.deepseek.com
- 对话模型：deepseek-flash
- 思考模式：disabled，适合本项目的短问答和接口联调。
- 运行配置：deepseek-test。
- 检索：本地词汇哈希向量，不调用 DeepSeek 或其他厂商的 embeddings 接口。
- 数据库：独立 H2 文件 backend/data/campus-deepseek-test.mv.db。
- 资料目录：backend/data/deepseek-test-uploads。

根据 [DeepSeek 官方模型说明](https://api-docs.deepseek.com/quick_start/pricing/)，2026年10月22日核对时，deepseek-flash 对应 DeepSeek-V4.1-Flash-1017。此名称是服务端别名，未来可能更新版本。

密钥只保存在 backend/config/local-secrets.properties，不写入 Java、Vue、文档或测试报告。阿里云 Token Plan 密钥未写入项目，也未用于请求。

## 运行

在项目根目录执行：

```powershell
.\scripts\stop-dev.ps1
.\scripts\start-dev.ps1 -Profile deepseek-test
```

访问 http://127.0.0.1:5173 。

管理员账号为 admin，初始密码见本地配置中的 ADMIN_PASSWORD；学生账号 student / student02 使用 STUDENT_PASSWORD。首次初始化后，修改配置中的初始密码不会修改数据库内现有密码。

## 已完成验证

1. DeepSeek 官方 /models 返回200，并包含 deepseek-flash。
2. 一次最多32输出token的连接验证返回200和 OK。
3. 上传“连接验证样例.txt”，在本机切分、建立词汇索引。
4. 从 Java 后端发起流式问答，收到完整 done 事件。
5. 返回“星河阅览室开放时间为周一至周五09:00至17:00。[来源: 1]”，引用对应样例文件。本次耗时2031毫秒，不代表稳定性能指标。
6. 17项自动测试及前端构建通过。自动测试使用本机模拟接口；以上第1、2、4项使用了真实 DeepSeek 接口。

测试报告在 .test-output/DeepSeek连接验证.json 与 .test-output/DeepSeek真实问答验证.json，不包含密钥。样例资料明确为虚构软件联调内容。

## 当前限制

本地词汇向量只用于把资料检索、模型生成和工单流程联调起来，不等价于语义 Embedding，不能据此报告论文中的语义检索质量。

后续如需完整语义 RAG，可配置单独的向量模型服务或本地语义向量模型。现有 local-ai / mysql 模式仍支持独立配置 EMBED_BASE_URL、EMBED_MODEL、EMBED_API_KEY。不要把 DeepSeek 对话密钥自动用于百炼向量接口。

所有真实问答会将问题及选中的资料片段发送到配置的 DeepSeek 服务。请使用适合交给该服务处理的公开校园资料。

