# 知校园 · 校园智能问答与工单协同系统

<p align="center">
  <strong>基于 Hybrid RAG 与工单协同闭环的校园知识库问答平台</strong><br/>
  <sub>支持多格式文档解析、LangChain4j 双引擎切换、三级数据分级隔离、流式溯源、SVG 校园地图导航与检索质量评测</sub>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Java-17+-ED8B00?style=flat-square&logo=openjdk&logoColor=white" alt="Java 17+" />
  <img src="https://img.shields.io/badge/Spring%20Boot-3.2.5-6DB33F?style=flat-square&logo=springboot&logoColor=white" alt="Spring Boot 3.2.5" />
  <img src="https://img.shields.io/badge/LangChain4j-1.23.0-1C3C3C?style=flat-square" alt="LangChain4j 1.23.0" />
  <img src="https://img.shields.io/badge/Vue-3.4-4FC08D?style=flat-square&logo=vuedotjs&logoColor=white" alt="Vue 3.4" />
  <img src="https://img.shields.io/badge/Element%20Plus-2.7-409EFF?style=flat-square&logo=element&logoColor=white" alt="Element Plus" />
  <img src="https://img.shields.io/badge/MyBatis--Plus-3.5.6-00A1D6?style=flat-square" alt="MyBatis-Plus" />
  <img src="https://img.shields.io/badge/Redis-7%20(Optional)-DC382D?style=flat-square&logo=redis&logoColor=white" alt="Redis" />
  <img src="https://img.shields.io/badge/Docker-Compose-2496ED?style=flat-square&logo=docker&logoColor=white" alt="Docker" />
</p>

---

## 项目简介

高校日常咨询场景中，教务、学工、资助、图书馆、财务等规章制度分散在大量通知公告与表格附件中，传统关键词搜索难以直接回答自然语言问题，而通用大模型缺乏校内私有知识且容易产生幻觉；当模型无法覆盖或涉及敏感数据时，又缺少人工工单兜底与标准问答沉淀机制。

**知校园（Campus RAG & Ticket System）** 针对上述痛点构建了一套完整的**「检索增强问答 → 拒答兜底转工单 → 管理员处理 → 标准知识回流」**工程闭环，并内置 **三级数据分级物理隔离**、**四路检索对照评测**、**纯 SVG 校园地图导航** 与 **PDF 原件在线预览** 等能力，支持零依赖离线演示与云端大模型 / MySQL / Redis 生产级部署。

---

## 核心亮点

### 1. Hybrid RAG 检索增强与 SSE 流式溯源
- **多格式文档解析与切分**：支持 `TXT` / `MD` / `PDF`（Apache PDFBox 文字层与页码提取）/ `DOC` / `DOCX`（Apache POI 段落与表格提取），支持按重叠窗口切分并后台异步向量化。
- **四路检索策略**：内置 `HYBRID`（向量 + 关键词加权混合，默认用于正式问答）、`BM25_RRF`（字符二元组 BM25 与向量排名倒数融合）、`VECTOR`（纯语义向量）与 `KEYWORD`（纯关键词检索）。
- **流式输出与双轨引用**：基于 SSE（Server-Sent Events）逐字流式返回答案，回答下方同步展示**模型实际引用片段（含 PDF 页码）**与**去重后的相关资料推荐**。

### 2. LangChain4j 双引擎无痛切换
- 支持手写 `legacy` 检索管线与 **LangChain4j** 引擎（`OpenAiEmbeddingModel` + 实现 `EmbeddingStore` 接口的 `KbChunkEmbeddingStore`）通过环境变量 `APP_RAG_ENGINE` 一键切换。
- 两套引擎共用同一批数据库向量与模型签名，切换引擎**无需重建向量索引**。

### 3. 三级数据分级与核心数据物理隔离
- 知识库按业务分类（`kb_category`）与三级数据分级（`PUBLIC` 公开 / `OFFICE` 校内办公 / `CORE` 核心受限）正交治理。
- **权限过滤**：游客仅可检索 `PUBLIC`，登录用户可检索 `PUBLIC + OFFICE`。
- **物理 0 切片隔离**：`CORE` 级别资料在入库与切换分级时**物理清除切片、不进行向量化**（`chunk_count = 0`），问及受限数据时由 `CoreDataGuard` 前置拦截，直接返回 `CORE_DATA` 拒答并引导提交人工工单，从存储层杜绝越权召回。

### 4. 智能拒答兜底与「问答 → 工单 → 知识回流」闭环
- 覆盖 5 类边界状态：`CORE_DATA`（触及核心数据）、`NO_MATCH`（知识库未覆盖）、`INSUFFICIENT_CONTENT`（证据不足）、`INVALID_CITATION`（引用校验未通过）、`MODEL_UNAVAILABLE`（模型不可用），回答下方直接呈现转人工引导卡片。
- **全链路协同**：学生一键携带原问题、模型回答与引用上下文转为工单 → 管理员在工单工作台受理、回复并标记解决 → 管理员一键将优质回复**整理为标准问答回流至公开知识库**并自动触发向量化 → 后续同类问题即可直接命中引用。

### 5. 纯 SVG 校园地图导航与 PDF 原件预览
- **纯 SVG 交互式校园地图**：内置校园建筑检索、起点/终点选择与路径规划；当问答涉及校内建筑或地点指引时，对话线程自动联动渲染校园路线卡片。
- **PDF 原件在线预览**：针对招生计划、收费目录、录取分数线等复杂表格资料，集成 `pdfjs-dist` 支持在管理端资料查看抽屉与学生端资料库中直接 `inline` 预览 PDF 原件，避免纯文本抽取丢失表格列关系。

### 6. 检索评测基准与可视化统计看板
- **检索评测与同题对照**：支持人工标注标准问题与目标文档块，批量运行 `VECTOR` / `KEYWORD` / `HYBRID` / `BM25_RRF` 对比实验，自动统计 `Top-1`、`Top-3`、`MRR` 指标。
- **回答质量人工批次评估**：支持按模型、阈值与实验条件记录回答评分、引用有效率与拒答准确率。
- **ECharts 多维看板**：展示问答趋势、分类占比、热点资料排行、工单处理状态与满意度分布。

### 7. 安全鉴权与弹性基础设施
- **鉴权与审计**：BCrypt 密码哈希 + `HttpOnly` Cookie 承载 JWT + 服务端会话表（`auth_session`）支持多端吊销；支持学生自助注册、一次性恢复码找回及关键账号操作事务级审计。
- **游客只读通道**：开放 `/api/public/chat/**` 供未登录访客体验流式问答（回答不落库），按来源 IP 滑动/固定窗口限流，可通过 `APP_GUEST_CHAT=false` 关闭。
- **Redis 可选三级增强与自动降级**：开启 `APP_REDIS_ENABLED=true` 后启用 L2 向量缓存（`emb:{sig}:{hash}`）、分布式限流与实时会话吊销；Redis 异常或未启动时自动 30 秒退避并降级为本地实现，保障核心业务零中断。

---

## 系统架构

```mermaid
flowchart LR
    subgraph Client["前端工作台 (Vue 3 + Element Plus + ECharts)"]
        UI_Guest["游客 / 学生工作区<br/>流式问答 · 校园地图 · 资料库 · 我的工单"]
        UI_Admin["管理控制台<br/>工单工作台 · 资料与分级 · 检索评测 · 统计审计"]
    end

    subgraph Security["网关与安全层 (Spring Boot 3)"]
        Auth["JWT Cookie 鉴权<br/>RBAC 权限校验 · 会话吊销"]
        Rate["IP 限流器<br/>@PublicEndpoint 游客隔离"]
    end

    subgraph Core["核心业务与 RAG 引擎"]
        Guard["CoreDataGuard<br/>CORE 级前置拦截"]
        Engine["双引擎检索编排<br/>Legacy / LangChain4j"]
        Strategy["四路检索策略<br/>HYBRID / BM25_RRF / VECTOR / KEYWORD"]
        Verify["引用校验与拒答判定<br/>流式 SSE 输出"]
        Ticket["工单协同与知识回流"]
    end

    subgraph Infra["存储与外部模型"]
        DB[("MySQL 8 / H2<br/>业务表 + 文档向量块")]
        Redis[("Redis 7 (可选)<br/>L2 向量缓存 · 限流 · 吊销")]
        Files[("本地文件存储<br/>原文档 · PDF 原件")]
        LLM["OpenAI 兼容接口<br/>Chat (DeepSeek / Qwen) + Embedding"]
    end

    UI_Guest --> Auth
    UI_Admin --> Auth
    Auth --> Rate --> Guard --> Engine
    Engine --> Strategy --> Verify
    Verify --> Ticket
    Engine <--> DB
    Engine <--> Redis
    Engine --> LLM
    Ticket <--> DB
    Files <--> DB
```

---

## 技术栈

| 维度 | 技术选型 | 说明 |
|---|---|---|
| **后端框架** | Java 17, Spring Boot 3.2.5, MyBatis-Plus 3.5.6 | RESTful API、SSE 流式响应、定时/异步任务 |
| **RAG 与 AI** | LangChain4j 1.23.0, OpenAI 兼容协议 | 支持 DeepSeek、通义千问（DashScope）等对话与向量模型 |
| **文档解析** | Apache PDFBox 3.0.2, Apache POI 5.2.5, Hutool 5.8 | TXT / MD / PDF / DOC / DOCX 解析与页码映射 |
| **安全鉴权** | JJWT 0.12.5, Spring Security Crypto (BCrypt) | HttpOnly Cookie JWT、服务端会话管理、账号操作审计 |
| **数据与缓存** | MySQL 8.0 / H2 (演示模式), Redis 7 (可选) | 15 张核心业务表，Redis 故障自动降级 |
| **前端框架** | Vue 3.4, Vue Router 4, Element Plus 2.7, Vite 5 | 响应式工作台、管理控制台、SSE 流式渲染 |
| **可视化与预览** | ECharts 5.6, pdfjs-dist 4.8, 原生 SVG | 多维统计图表、PDF 原件在线预览、校园地图路径规划 |
| **容器部署** | Docker, Docker Compose, Nginx | 前后端 + MySQL + Redis 一键编排与滚动更新 |

---

## 功能模块与页面

| 路由 | 角色 | 主要功能 |
|---|---|---|
| `/workspace` | 游客 / 学生 | 智能流式问答、引用溯源、对话历史（收藏/归档）、校园资料库浏览与 PDF 预览、纯 SVG 校园地图导航、一键转工单与工单评价 |
| `/admin` | 管理员 | 分类管理、资料上传/解析/分级调整/批量操作、工单受理回复与标准问答回流、四路检索对照与人工评测、ECharts 数据统计、账号与审计日志 |
| `/login` | 全部 | 登录、学生自助注册、一次性恢复码找回密码、游客直达问答入口 |

---

## 目录结构

```text
.
├── backend/                  # Spring Boot 3 后端源码与 31 个单元测试/集成测试类
│   ├── config/               # 本地密钥配置模板 (local-secrets.properties.example)
│   └── src/main/resources/   # schema.sql 建表定义、application-*.yml 多环境配置
├── frontend/                 # Vue 3 + Vite 前端源码
│   └── src/
│       ├── components/       # 工作台、管理面板、ECharts 图表、SVG 地图、PDF 预览器
│       └── views/            # WorkspaceView、AdminWorkspace、LoginView
├── deploy/                   # Docker Compose 编排、Nginx 配置、一键部署与更新脚本
├── docs/                     # 系统架构、数据库设计、数据分级、核心接口、验收报告等文档
├── scripts/                  # 本地启动/停止脚本、云端配置向导与验证脚本
├── sql/                      # MySQL 手工初始化入口（引用后端 schema.sql）
└── tools/                    # 语料清洗、逐篇入库、分类/分级回填、PDF 原件挂载等 Python 工具
```

---

## 快速开始

### 前置环境
- **方式一（离线演示）**：JDK 17 或 21、Maven 3.9+、Node.js 18+
- **方式二/三（真实模型 / 生产部署）**：额外需要 OpenAI 兼容的 Chat & Embedding API Key（如 DeepSeek + 阿里云百炼 `text-embedding-v4`），生产部署需 Docker & Docker Compose

### 方式一：零依赖离线演示模式

无需 MySQL、Redis 或任何外部 API Key，内置 H2 文件库（`backend/data/campus-demo.mv.db`）与虚构校园样例资料，启动即可体验完整的问答、转工单、管理员处理与知识回流闭环：

```powershell
# 1. 启动后端（Windows）
.\scripts\start-backend.ps1

# 2. 新开终端启动前端
cd frontend
npm install
npm run dev
```

也可在根目录使用标准命令：

```powershell
cd backend && mvn spring-boot:run
cd frontend && npm install && npm run dev
```

访问 `http://localhost:5173`，内置演示账号：

| 角色 | 账号 | 演示密码 | 说明 |
|---|---|---|---|
| 管理员 | `admin` | `Admin@123456` | 资料管理、工单处理、知识回流、检索评测 |
| 学生 | `student` | `Student@123456` | 智能问答、转工单、评价工单 |
| 学生 2 | `student02` | `Student@123456` | 用于验证不同学生间的会话与工单隔离 |

> **闭环体验建议**：以 `student` 提问“星河观测站周末预约办法是什么？”（初始资料未覆盖触发拒答）→ 点击「提交工单」→ 切换 `admin` 回复并标记解决 → 点击「整理为公开知识」入库 → 切回 `student` 再次提问即可命中新增引用。

### 方式二：本地接入真实大模型（H2 + 云端 API）

```powershell
# 1. 生成被 Git 忽略的本地密钥配置文件
.\scripts\configure-cloud.ps1

# 2. 编辑 backend/config/local-secrets.properties 填入 LLM_API_KEY 等配置
# 3. 以 local-ai Profile 启动后端
.\scripts\start-backend.ps1 -Profile local-ai
```

详细配置项见 [云端模型接入指南](docs/云端模型接入.md) 与 [DeepSeek 接入说明](docs/DeepSeek接入说明.md)。

### 方式三：Docker Compose 生产部署（MySQL 8 + Redis 7）

```bash
# 复制并填写环境变量
cp deploy/.env.example deploy/.env

# 启动 MySQL、Redis、Spring Boot 后端与 Nginx 前端
docker compose -f deploy/docker-compose.yml --env-file deploy/.env up -d --build
```

也可参考 [服务器 Docker 部署](docs/服务器Docker部署.md) 使用自动化部署脚本。

---

## 核心环境变量

| 变量名 | 默认值 / 示例 | 说明 |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `demo` / `local-ai` / `mysql` | 运行环境配置 |
| `APP_RAG_ENGINE` | `legacy` / `langchain4j` | 检索引擎切换（`deploy` 编排默认 `langchain4j`） |
| `APP_REDIS_ENABLED` | `false` / `true` | 是否开启 Redis 向量缓存、限流与会话吊销 |
| `APP_GUEST_CHAT` | `true` / `false` | 是否开放未登录游客只读问答通道 |
| `LLM_API_KEY` | - | 对话模型 API Key（未单独指定 `EMBED_API_KEY` 时默认复用） |
| `CHAT_BASE_URL` / `CHAT_MODEL` | `https://api.deepseek.com/v1` | 对话模型接口地址与模型名 |
| `EMBED_BASE_URL` / `EMBED_MODEL` | `text-embedding-v4` | 向量模型接口地址与模型名 |
| `EMBED_DIM` | `1024` | 向量维度（切换维度需重建文档索引） |
| `JWT_SECRET` | ≥ 32 字节随机字符串 | JWT 签名密钥 |

---

## 构建与测试

```powershell
# 后端单元测试与集成测试（涵盖鉴权、越权、工单幂等、知识回流、LangChain4j、Redis 降级等 31 个测试类）
cd backend
mvn test
mvn package

# 前端构建与 SSE 解析测试
cd frontend
npm run build
npm run test:api
```

---

## 技术文档导航

- **架构与设计**：[系统架构](docs/系统架构.md) · [系统功能说明](docs/系统功能说明.md) · [精简版实现说明](docs/精简版实现说明.md) · [数据库设计](docs/数据库设计.md)
- **核心特性**：[数据分级设计](docs/数据分级设计.md) · [PDF 原件查看](docs/PDF原件查看.md) · [账号注册与找回](docs/账号注册与找回.md)
- **接口与接入**：[核心接口](docs/核心接口.md) · [前后端接口对接](docs/前后端接口对接.md) · [AI 接入服务规则](docs/AI接入服务规则.md)
- **模型与部署**：[云端模型接入](docs/云端模型接入.md) · [DeepSeek 接入说明](docs/DeepSeek接入说明.md) · [服务器 Docker 部署](docs/服务器Docker部署.md) · [域名上线与 HTTPS](docs/域名上线与HTTPS.md)
- **验收**：[功能验收报告](docs/功能验收报告.md)
