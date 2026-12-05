-- =====================================================================
--  校园地图基础数据（只保留与地图相关的部分）
-- ---------------------------------------------------------------------
--  来源：V1__init_schema.sql / V2__init_seed_data.sql
--        原项目为「基于大语言模型的 AI 数字人校园导览系统（武汉文理学院）」
--  抽取范围：仅 poi / poi_alias / road_node / road_edge 四表及其数据
--  抽取日期：2026-11-20
--
--  【与原脚本的差异】
--  1. 修正原脚本建库语句不一致的问题（CREATE campus_guide 与 USE whwl_campus_guide），
--     本文件统一使用库名 campus_map。
--  2. 删除与地图无关的字段：cam_x/cam_y/cam_z/cam_look_x/cam_look_y/cam_look_z/
--     cam_fov（3D 场景机位）、fallback_speech（数字人兜底话术）。
--     如需还原 3D 导览能力，请回到原始 V1/V2 脚本。
--  3. 未收录与地图无关的表：kb_doc、kb_chunk_meta、kb_qa_pair、chat_session、
--     chat_message、poi_click_log、sys_*、avatar_config、quick_question、
--     audit_log、stat_daily 及三个视图。
--  4. 新增 data_level 字段（默认 PUBLIC），用于后续数据分级：
--     PUBLIC 公开 / OFFICE 办公内部 / CORE 核心受限。
--     注意：建筑位置本身属于公开信息；宿舍内部的房间床位分配才属于核心数据。
--
--  【数据真实性声明 —— 必读】
--  以下所有建筑名称、坐标、经纬度、讲解词均来自原脚本，原始脚本头注释已明确声明
--  为【演示数据】，不代表武汉文理学院真实情况。
--  因此本文件只能作为「数据结构样例」使用：
--    · 可以写进论文的，是表结构与字段设计；
--    · 不能写进论文的，是这些坐标与经纬度的数值本身。
--  正式使用前须由校方（后勤/宣传/信息中心）提供总平面图或导览图数据替换。
--
--  【坐标系说明】
--  pos_x / pos_z 为场景坐标，原点=中心广场，X 向东为正，Z 向南为正，单位米。
--  lng / lat 为可选真实经纬度，仅用于校核，当前为演示值。
--
--  【执行方式】
--  MySQL 8.0.30+ / InnoDB / utf8mb4
--  poi 上的中文全文索引依赖 ngram 分词器（MySQL 8 内置，默认 ngram_token_size=2）。
--  本脚本可重复执行（先 DROP 再 CREATE）。
-- =====================================================================

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS `campus_map`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_general_ci;

USE `campus_map`;

-- =====================================================================
--  一、表结构
-- =====================================================================

DROP TABLE IF EXISTS `road_edge`;
DROP TABLE IF EXISTS `road_node`;
DROP TABLE IF EXISTS `poi_alias`;
DROP TABLE IF EXISTS `poi`;

CREATE TABLE `poi` (
  `id`         VARCHAR(32)   NOT NULL                COMMENT '语义ID，如 poi_library',
  `name`       VARCHAR(64)   NOT NULL                COMMENT '正式名称',
  `category`   VARCHAR(32)   NOT NULL                COMMENT 'gate|building|sport|dorm|canteen|facility|junction',
  `pos_x`      DECIMAL(10,2) NOT NULL                COMMENT '场景坐标X(米)，东为正',
  `pos_y`      DECIMAL(10,2) NOT NULL DEFAULT 0.00   COMMENT '高度(米)',
  `pos_z`      DECIMAL(10,2) NOT NULL                COMMENT '场景坐标Z(米)，南为正',
  `intro`      VARCHAR(1000) DEFAULT NULL            COMMENT '标准讲解词(60~150字)',
  `icon`       VARCHAR(128)  DEFAULT NULL            COMMENT '前端图标标识',
  `lng`        DECIMAL(10,7) DEFAULT NULL            COMMENT '真实经度(可选，当前为演示值)',
  `lat`        DECIMAL(10,7) DEFAULT NULL            COMMENT '真实纬度(可选，当前为演示值)',
  `data_level` VARCHAR(8)    NOT NULL DEFAULT 'PUBLIC' COMMENT 'PUBLIC|OFFICE|CORE 数据分级',
  `sort_no`    INT           NOT NULL DEFAULT 0      COMMENT '展示排序，越小越前',
  `visible`    TINYINT(1)    NOT NULL DEFAULT 1      COMMENT '1=对外可见 0=隐藏',
  `status`     TINYINT(1)    NOT NULL DEFAULT 1      COMMENT '1=正常 0=停用',
  `created_at` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_category` (`category`),
  KEY `idx_visible_sort` (`visible`, `sort_no`),
  KEY `idx_level` (`data_level`),
  FULLTEXT KEY `ft_name_intro` (`name`, `intro`) WITH PARSER ngram
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='校园兴趣点（演示数据）';

CREATE TABLE `poi_alias` (
  `id`         BIGINT      NOT NULL AUTO_INCREMENT,
  `poi_id`     VARCHAR(32) NOT NULL              COMMENT '逻辑外键 -> poi.id',
  `alias`      VARCHAR(64) NOT NULL              COMMENT '别名/俗称/简称/错字写法',
  `weight`     TINYINT     NOT NULL DEFAULT 100  COMMENT '匹配优先级，越大越优先',
  `created_at` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_poi_alias` (`poi_id`, `alias`),
  KEY `idx_alias` (`alias`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='POI别名(用于实体归一)';

CREATE TABLE `road_node` (
  `id`     VARCHAR(32)   NOT NULL                COMMENT '节点ID，如 nd_012',
  `x`      DECIMAL(10,2) NOT NULL                COMMENT '场景坐标X',
  `z`      DECIMAL(10,2) NOT NULL                COMMENT '场景坐标Z',
  `type`   VARCHAR(16)   NOT NULL DEFAULT 'junction' COMMENT 'junction|gate|entrance|facility',
  `poi_id` VARCHAR(32)   DEFAULT NULL            COMMENT '若该节点即POI则关联 poi.id',
  PRIMARY KEY (`id`),
  KEY `idx_poi` (`poi_id`),
  KEY `idx_type` (`type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路网节点';

CREATE TABLE `road_edge` (
  `id`            BIGINT       NOT NULL AUTO_INCREMENT,
  `from_node`     VARCHAR(32)  NOT NULL              COMMENT '逻辑外键 -> road_node.id',
  `to_node`       VARCHAR(32)  NOT NULL              COMMENT '逻辑外键 -> road_node.id',
  `length`        DECIMAL(8,2) NOT NULL              COMMENT '边长(米)',
  `bidirectional` TINYINT(1)   NOT NULL DEFAULT 1    COMMENT '1=双向 0=单向(from->to)',
  `walkable`      TINYINT(1)   NOT NULL DEFAULT 1    COMMENT '0=封闭/施工中',
  `road_name`     VARCHAR(64)  DEFAULT NULL          COMMENT '道路名，用于导览话术',
  `updated_at`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_edge` (`from_node`, `to_node`),
  KEY `idx_from` (`from_node`),
  KEY `idx_to` (`to_node`),
  KEY `idx_walkable` (`walkable`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='路网边(无向图，双向边只存一条)';

-- =====================================================================
--  二、数据：poi（18 条）—— 原样保留，数值均为演示数据
-- =====================================================================

INSERT INTO `poi`
(`id`, `name`, `category`, `pos_x`, `pos_y`, `pos_z`,
 `intro`, `icon`, `lng`, `lat`, `data_level`, `sort_no`, `visible`, `status`) VALUES
('poi_center_plaza', '中心广场', 'facility', 0.00, 0.00, 0.00,
 '中心广场是校园的几何中心，四条主干道在这里交汇。广场上有升旗台和景观水池，迎新晚会、社团招新等大型活动都在这里举办。',
 'plaza', 114.3201000, 30.3802000, 'PUBLIC', 10, 1, 1),

('poi_gate_main', '主校门', 'gate', 0.00, 0.00, 245.00,
 '这里是学校的主校门，也是校园参观的起点。校门采用开放式设计，门内是一片林荫广场，正对校园中轴线。报到季和大型活动期间，这里会设置迎新接待点和引导标识。',
 'gate', 114.3201000, 30.3780000, 'PUBLIC', 20, 1, 1),

('poi_gate_east', '东门', 'gate', 245.00, 0.00, 0.00,
 '东门靠近生活区，是日常步行进出比较方便的一个门。门外有公交站点，步行大约十分钟可以到达地铁站。',
 'gate', 114.3230000, 30.3801000, 'PUBLIC', 30, 1, 1),

('poi_library', '图书馆', 'building', 0.00, 0.00, -150.00,
 '图书馆位于校园中轴线北端，是学校的地标建筑之一。馆内设有借阅区、自习区、电子阅览区和研讨间，平时开放到晚上十点，考试周会延长开放时间。',
 'library', 114.3201000, 30.3825000, 'PUBLIC', 40, 1, 1),

('poi_teach_a', '笃学楼', 'building', -70.00, 0.00, -70.00,
 '笃学楼是学校的主要教学楼之一，大家习惯叫它一号教学楼。楼内以公共课教室和多媒体教室为主，一层大厅设有教室分布指示牌。',
 'teach', 114.3192000, 30.3812000, 'PUBLIC', 50, 1, 1),

('poi_teach_b', '明理楼', 'building', -70.00, 0.00, 70.00,
 '明理楼又叫二号教学楼，主要承担专业课教学。楼内有多间智慧教室和小班研讨室，走廊两侧展示着学生的课程作品。',
 'teach', 114.3192000, 30.3792000, 'PUBLIC', 60, 1, 1),

('poi_admin', '行政楼', 'building', 70.00, 0.00, -80.00,
 '行政楼集中了学校的党政办公、教务、学工、招生就业等职能部门。办理成绩证明、学籍手续一般都在这里，一楼设有服务大厅。',
 'admin', 114.3210000, 30.3813000, 'PUBLIC', 70, 1, 1),

('poi_lab', '实验楼', 'building', 150.00, 0.00, 80.00,
 '实验楼包含计算机机房、电子电工实验室和专业实训室。上机课和实验课大多安排在这里，进出需要刷校园卡。',
 'lab', 114.3222000, 30.3791000, 'PUBLIC', 80, 1, 1),

('poi_sports', '体育馆', 'sport', 205.00, 0.00, 130.00,
 '体育馆内有篮球场、羽毛球场和乒乓球区，雨天体育课会转到馆内进行。场馆需要提前在校园体育平台上预约。',
 'sport', 114.3228000, 30.3786000, 'PUBLIC', 90, 1, 1),

('poi_playground', '田径运动场', 'sport', 205.00, 0.00, 40.00,
 '这是标准的四百米塑胶田径场，中间是足球场。早晨和傍晚对师生开放，晚上有灯光，是跑步和社团活动的主要场地。',
 'sport', 114.3228000, 30.3794000, 'PUBLIC', 100, 1, 1),

('poi_dorm1', '学生公寓1栋', 'dorm', -95.00, 0.00, 215.00,
 '学生公寓一号楼位于生活区南侧，以四人间为主，配有独立卫浴、空调和书桌衣柜。楼下有洗衣房和快递柜。',
 'dorm', 114.3188000, 30.3784000, 'PUBLIC', 110, 1, 1),

('poi_dorm3', '学生公寓3栋', 'dorm', -165.00, 0.00, 215.00,
 '学生公寓三号楼同样是四人间配置，靠近第二食堂和超市，生活比较方便。一层设有宿管值班室，晚归需要登记。',
 'dorm', 114.3180000, 30.3784000, 'PUBLIC', 120, 1, 1),

('poi_canteen1', '第一食堂', 'canteen', -95.00, 0.00, 90.00,
 '第一食堂共两层，一层是大众窗口，价格实惠；二层有面食、麻辣烫和自选小炒。早餐六点半开始供应。',
 'canteen', 114.3188000, 30.3797000, 'PUBLIC', 130, 1, 1),

('poi_canteen2', '第二食堂', 'canteen', 85.00, 0.00, 150.00,
 '第二食堂靠近宿舍区，以地方风味档口为主，也设有清真窗口。中午高峰建议错峰用餐。',
 'canteen', 114.3211000, 30.3789000, 'PUBLIC', 140, 1, 1),

('poi_hist', '校史馆', 'building', -60.00, 0.00, -155.00,
 '校史馆记录了学校从创办到今天的办学历程，设有创业、发展、成果三个展区。团体参观需要提前预约，个人可在开放日自由参观。',
 'museum', 114.3197000, 30.3824000, 'PUBLIC', 150, 1, 1),

('poi_clinic', '校医院', 'facility', 105.00, 0.00, -135.00,
 '校医院提供常见病诊疗、外伤处理和基础体检服务，门诊时间与上课时间基本同步，夜间设有值班医生。',
 'clinic', 114.3214000, 30.3825000, 'PUBLIC', 160, 1, 1),

('poi_lecture', '学术报告厅', 'facility', 60.00, 0.00, -30.00,
 '学术报告厅可容纳数百人，学校的名师讲座、学术论坛和部分开学典礼在这里举行。活动信息一般通过校园公众号发布。',
 'hall', 114.3209000, 30.3808000, 'PUBLIC', 170, 1, 1),

('poi_junction_lib', '图书馆路口', 'junction', 0.00, 0.00, -90.00,
 '这里是图书馆路口，主干道与东西向道路在此交汇，是校园里人流比较集中的路口之一。',
 'junction', NULL, NULL, 'PUBLIC', 900, 0, 1);

-- =====================================================================
--  三、数据：poi_alias（30 条，用于俗称/错字归一）
-- =====================================================================

INSERT INTO `poi_alias` (`poi_id`, `alias`, `weight`) VALUES
('poi_library',      '图书馆大楼',   120),
('poi_library',      '书库',         90),
('poi_library',      '图文信息中心', 100),
('poi_library',      '图书管',       80),
('poi_teach_a',      '一号教学楼',   120),
('poi_teach_a',      '1号楼',        90),
('poi_teach_a',      '一教',         100),
('poi_teach_a',      '督学楼',       70),
('poi_teach_b',      '二号教学楼',   120),
('poi_teach_b',      '2号楼',        90),
('poi_teach_b',      '二教',         100),
('poi_admin',        '办公楼',       110),
('poi_admin',        '行政办公楼',   100),
('poi_sports',       '风雨操场',     100),
('poi_sports',       '体育馆',       120),
('poi_playground',   '操场',         120),
('poi_playground',   '田径场',       110),
('poi_playground',   '运动场',       100),
('poi_dorm1',        '一号公寓',     120),
('poi_dorm1',        '1栋宿舍',      90),
('poi_dorm3',        '三号公寓',     120),
('poi_dorm3',        '3栋',          90),
('poi_canteen1',     '一食堂',       120),
('poi_canteen1',     '大食堂',       90),
('poi_canteen2',     '二食堂',       120),
('poi_gate_main',    '正门',         120),
('poi_gate_main',    '南门',         90),
('poi_gate_east',    '东侧门',       90),
('poi_hist',         '展览馆',       90),
('poi_lab',          '实训楼',       100);

-- =====================================================================
--  四、数据：road_node（26 条）
-- =====================================================================

INSERT INTO `road_node` (`id`, `x`, `z`, `type`, `poi_id`) VALUES
('nd_gate_main',   0.00,  240.00, 'gate',     'poi_gate_main'),
('nd_j_south',     0.00,  150.00, 'junction', NULL),
('nd_plaza',       0.00,    0.00, 'facility', 'poi_center_plaza'),
('nd_j_lib',       0.00,  -90.00, 'junction', 'poi_junction_lib'),
('nd_lib',         0.00, -140.00, 'facility', 'poi_library'),
('nd_j_north',     0.00, -200.00, 'junction', NULL),
('nd_j_e2',       70.00,    0.00, 'junction', NULL),
('nd_j_e1',      150.00,    0.00, 'junction', NULL),
('nd_gate_east', 240.00,    0.00, 'gate',     'poi_gate_east'),
('nd_j_w1',      -70.00,    0.00, 'junction', NULL),
('nd_j_w2',     -150.00,    0.00, 'junction', NULL),
('nd_teach_a',   -70.00,  -60.00, 'facility', 'poi_teach_a'),
('nd_teach_b',   -70.00,   60.00, 'facility', 'poi_teach_b'),
('nd_admin',      70.00,  -70.00, 'facility', 'poi_admin'),
('nd_lab',       150.00,   70.00, 'facility', 'poi_lab'),
('nd_sports',    200.00,  120.00, 'facility', 'poi_sports'),
('nd_playground',200.00,   40.00, 'facility', 'poi_playground'),
('nd_j_dorm',    -90.00,  150.00, 'junction', NULL),
('nd_dorm1',     -90.00,  210.00, 'facility', 'poi_dorm1'),
('nd_dorm3',    -160.00,  210.00, 'facility', 'poi_dorm3'),
('nd_canteen1',  -90.00,   90.00, 'facility', 'poi_canteen1'),
('nd_canteen2',   80.00,  150.00, 'facility', 'poi_canteen2'),
('nd_hist',      -60.00, -150.00, 'facility', 'poi_hist'),
('nd_clinic',    100.00, -130.00, 'facility', 'poi_clinic'),
('nd_lecture',    60.00,  -30.00, 'facility', 'poi_lecture'),
('nd_j_north2',    0.00, -240.00, 'junction', NULL);

-- =====================================================================
--  五、数据：road_edge（30 条，无向图，双向边只存一条）
--     length 与坐标一致（欧氏距离，保留两位小数）
--     nd_j_w2 -> nd_canteen1 标记 walkable=0，可用于验证寻路避让
-- =====================================================================

INSERT INTO `road_edge` (`from_node`, `to_node`, `length`, `bidirectional`, `walkable`, `road_name`) VALUES
('nd_gate_main', 'nd_j_south',   90.00, 1, 1, '中轴大道'),
('nd_j_south',   'nd_plaza',    150.00, 1, 1, '中轴大道'),
('nd_plaza',     'nd_j_lib',     90.00, 1, 1, '中轴大道'),
('nd_j_lib',     'nd_lib',       50.00, 1, 1, '图书馆前路'),
('nd_lib',       'nd_j_north',   60.00, 1, 1, '图书馆前路'),
('nd_j_north',   'nd_j_north2',  40.00, 1, 1, '北环路'),
('nd_plaza',     'nd_j_e2',      70.00, 1, 1, '东干道'),
('nd_j_e2',      'nd_j_e1',      80.00, 1, 1, '东干道'),
('nd_j_e1',      'nd_gate_east', 90.00, 1, 1, '东干道'),
('nd_plaza',     'nd_j_w1',      70.00, 1, 1, '西干道'),
('nd_j_w1',      'nd_j_w2',      80.00, 1, 1, '西干道'),
('nd_j_lib',     'nd_teach_a',   76.16, 1, 1, '教学楼支路'),
('nd_j_w1',      'nd_teach_b',   60.00, 1, 1, '教学楼支路'),
('nd_j_e2',      'nd_admin',     70.00, 1, 1, '行政楼支路'),
('nd_j_e1',      'nd_lab',       70.00, 1, 1, '实验楼支路'),
('nd_lab',       'nd_sports',    70.71, 1, 1, '东南环路'),
('nd_lab',       'nd_playground',58.31, 1, 1, '东南环路'),
('nd_j_e1',      'nd_playground',64.03, 1, 1, '东南环路'),
('nd_j_south',   'nd_j_dorm',    90.00, 1, 1, '生活区主干道'),
('nd_j_dorm',    'nd_dorm1',     60.00, 1, 1, '生活区主干道'),
('nd_dorm1',     'nd_dorm3',     70.00, 1, 1, '生活区主干道'),
('nd_j_dorm',    'nd_canteen1',  60.00, 1, 1, '食堂支路'),
('nd_j_south',   'nd_canteen2',  80.00, 1, 1, '食堂支路'),
('nd_j_north',   'nd_hist',      78.10, 1, 1, '校史馆小径'),
('nd_j_lib',     'nd_clinic',   107.70, 1, 1, '医院支路'),
('nd_admin',     'nd_clinic',    67.08, 1, 1, '医院支路'),
('nd_j_e2',      'nd_lecture',   31.62, 1, 1, '报告厅前路'),
('nd_j_w2',      'nd_canteen1', 108.17, 1, 0, '西侧施工便道'),
('nd_j_dorm',    'nd_canteen2', 170.00, 1, 1, '生活区环路'),
('nd_playground','nd_sports',    80.00, 1, 1, '东南环路');

-- =====================================================================
--  六、已知缺口（原数据本身的问题，本文件原样保留）
-- ---------------------------------------------------------------------
--  1. 宿舍仅 1 栋与 3 栋，缺 2 栋；食堂 2 个、门 2 个，POI 集合不完整。
--  2. poi 只有名称与讲解词，缺导师要求的建筑类属性：
--     建筑面积、楼层数、所属部门、容纳人数、开放时间。
--     拿到校方数据后可扩充：
--       ALTER TABLE poi
--         ADD COLUMN area_m2      DECIMAL(10,2) COMMENT '建筑面积(㎡)',
--         ADD COLUMN floors       TINYINT       COMMENT '楼层数',
--         ADD COLUMN dept         VARCHAR(64)   COMMENT '所属部门',
--         ADD COLUMN open_hours   VARCHAR(120)  COMMENT '开放时间',
--         ADD COLUMN data_source  VARCHAR(200)  COMMENT '数据来源凭证',
--         ADD COLUMN campus_zone  VARCHAR(32)   COMMENT '教学区|生活区|运动区';
--  3. 建筑位置属于公开信息（PUBLIC）；宿舍房间床位分配、实验室设备清单等
--     才属于核心受限数据（CORE），不要混在同一张表里直接对外开放。
-- =====================================================================
