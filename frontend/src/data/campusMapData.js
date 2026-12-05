/**
 * 武汉文理学院（武湖校区）纯矢量校园导览图数据
 * 严格对照 1–25 号楼卫星路网图重绘：
 * - 统一采用 SVG viewBox 坐标系：1000 x 620（正北朝上，约 0.88 米/单位）
 * - 正交主干道 + 图书馆北侧弧形大道 + 南环贯通路，路网与视觉道路完全同源
 * - 每个 POI 均配置独立防重叠标注坐标 (lx, ly) 与楼栋编号 num
 */

export const VIEWBOX = {
  width: 1000,
  height: 620,
  metersPerUnit: 0.88
}

export const PLACE_CATEGORIES = {
  gate: { label: '校门', color: '#2F6F5E', fill: '#E2EFEA', stroke: '#9BC4B7' },
  library: { label: '图书馆/行政', color: '#B85023', fill: '#F9E7DC', stroke: '#DDA182' },
  teaching: { label: '教学/办公楼', color: '#476A8A', fill: '#E5EEF5', stroke: '#B0C6DA' },
  dorm: { label: '学生宿舍', color: '#6E6396', fill: '#ECE9F5', stroke: '#C3BBE0' },
  canteen: { label: '食堂/商业', color: '#C2741F', fill: '#FBF0E1', stroke: '#E5C396' },
  sport: { label: '运动/体育馆', color: '#4E825B', fill: '#E3F1E6', stroke: '#A8CCA9' },
  service: { label: '校园服务', color: '#6A655D', fill: '#EFECE6', stroke: '#CCC5B8' }
}

// 校区边界多边形（对照图 4 整体轮廓）
export const CAMPUS_BOUNDARY = [
  [292, 24],
  [580, 26],
  [926, 46],
  [904, 372],
  [892, 578],
  [626, 540],
  [300, 502],
  [54, 468],
  [172, 276]
]

// 左上角武湖水系
export const WATER_POLYGONS = [
  [
    [0, 0],
    [168, 0],
    [118, 138],
    [62, 268],
    [0, 356]
  ]
]

// 右侧胜海大道
export const EAST_AVENUE = {
  x1: 938,
  y1: 0,
  x2: 906,
  y2: 620,
  width: 24,
  label: '胜海大道'
}

// 校内绿地/园林景观
export const LAWNS = [
  // 西区待建运动场（8栋/7栋西侧，24栋东侧）
  [
    [184, 300],
    [280, 300],
    [280, 462],
    [184, 452]
  ],
  // 中心园林景观（8栋东侧、11栋南侧、6栋北侧）
  [
    [396, 296],
    [466, 296],
    [466, 384],
    [396, 384]
  ],
  // 15栋和清苑北侧绿地
  [
    [584, 156],
    [615, 156],
    [615, 192],
    [584, 192]
  ],
  // 15栋东侧、田径场西侧绿地
  [
    [744, 158],
    [774, 158],
    [774, 292],
    [744, 292]
  ]
]

// 西区待建区域虚线标识
export const UNBUILT_AREA = {
  x: 186,
  y: 304,
  w: 92,
  h: 146,
  label: '西区待建区'
}

// 1栋和润楼南侧中心广场（和润广场）
export const CENTRAL_PLAZA = {
  x: 574,
  y: 344,
  w: 42,
  h: 152
}

// 东南角施工/商业区提示带
export const SOUTHEAST_ZONE = {
  x: 642,
  y: 534,
  w: 244,
  h: 34
}

// 操场与球场
export const SPORTS_FEATURES = {
  track: {
    cx: 842,
    cy: 254,
    rx: 42,
    ry: 84
  },
  courts: [
    // 北区网球场/排球场/篮球场（16栋北侧及东侧）
    { x: 588, y: 74, w: 60, h: 36 },
    { x: 668, y: 74, w: 50, h: 36 },
    { x: 726, y: 74, w: 46, h: 36 },
    { x: 668, y: 118, w: 50, h: 24 },
    // 西区9栋西北侧篮球场
    { x: 224, y: 128, w: 36, h: 42 }
  ]
}

// 建筑轮廓块（严格对照图 4 1–25 号楼位置与形态）
export const BUILDINGS = [
  // 1栋：和润楼 / 图书馆（中轴正中宽体主楼）
  {
    id: 'b_library',
    placeId: 'library',
    category: 'library',
    shapes: [
      { type: 'rect', x: 544, y: 282, w: 94, h: 48, rx: 5 },
      { type: 'rect', x: 566, y: 328, w: 50, h: 12, rx: 3 }
    ]
  },
  // 2栋：和浚楼（计算机教学楼，L型）
  {
    id: 'b_hejun',
    placeId: 'hejun_building',
    category: 'teaching',
    shapes: [
      { type: 'rect', x: 486, y: 306, w: 34, h: 78, rx: 4 },
      { type: 'rect', x: 486, y: 358, w: 56, h: 26, rx: 4 }
    ]
  },
  // 3栋：和溯楼（商教政外人智学院，L型）
  {
    id: 'b_hesu',
    placeId: 'hesu_building',
    category: 'teaching',
    shapes: [
      { type: 'rect', x: 642, y: 356, w: 62, h: 28, rx: 4 },
      { type: 'rect', x: 694, y: 328, w: 34, h: 56, rx: 4 }
    ]
  },
  // 4栋：和泽楼（开口朝西 コ 型教学楼）
  {
    id: 'b_heze',
    placeId: 'heze_building',
    category: 'teaching',
    shapes: [
      { type: 'rect', x: 486, y: 406, w: 72, h: 22, rx: 4 },
      { type: 'rect', x: 534, y: 406, w: 24, h: 86, rx: 4 },
      { type: 'rect', x: 486, y: 468, w: 72, h: 24, rx: 4 }
    ]
  },
  // 5栋：和泓楼（开口朝东 匚 型教学楼）
  {
    id: 'b_econ',
    placeId: 'economics_building',
    category: 'teaching',
    shapes: [
      { type: 'rect', x: 636, y: 406, w: 110, h: 24, rx: 4 },
      { type: 'rect', x: 636, y: 406, w: 28, h: 98, rx: 4 },
      { type: 'rect', x: 636, y: 478, w: 110, h: 26, rx: 4 }
    ]
  },
  // 6栋：和沁楼·医学院（C型教学楼）
  {
    id: 'b_med',
    placeId: 'medical_college',
    category: 'teaching',
    shapes: [
      { type: 'rect', x: 374, y: 406, w: 94, h: 24, rx: 4 },
      { type: 'rect', x: 436, y: 406, w: 32, h: 84, rx: 4 },
      { type: 'rect', x: 374, y: 466, w: 94, h: 24, rx: 4 }
    ]
  },
  // 7栋：人文艺术学院（L型）
  {
    id: 'b_b7',
    placeId: 'office_7',
    category: 'teaching',
    shapes: [
      { type: 'rect', x: 304, y: 406, w: 26, h: 72, rx: 4 },
      { type: 'rect', x: 304, y: 452, w: 56, h: 26, rx: 4 }
    ]
  },
  // 25栋宿舍
  {
    id: 'b_dorm25',
    placeId: 'dorm_25',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 314, y: 30, w: 84, h: 20, rx: 3 }]
  },
  // 12栋：和滂苑
  {
    id: 'b_dorm12',
    placeId: 'dorm_12',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 304, y: 74, w: 74, h: 114, rx: 4 }]
  },
  // 13栋：和湾苑
  {
    id: 'b_dorm13',
    placeId: 'dorm_13',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 396, y: 74, w: 74, h: 114, rx: 4 }]
  },
  // 14栋：和澄苑
  {
    id: 'b_hecheng',
    placeId: 'hecheng_dorm',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 486, y: 74, w: 74, h: 114, rx: 4 }]
  },
  // 11栋：和港苑
  {
    id: 'b_dorm11',
    placeId: 'dorm_11',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 396, y: 208, w: 74, h: 68, rx: 4 }]
  },
  // 16栋：和源苑
  {
    id: 'b_dorm16',
    placeId: 'dorm_16',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 588, y: 118, w: 68, h: 24, rx: 4 }]
  },
  // 15栋：和清苑
  {
    id: 'b_heqing',
    placeId: 'heqing_dorm',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 630, y: 158, w: 102, h: 76, rx: 4 }]
  },
  // 9栋：和湃苑
  {
    id: 'b_hepai',
    placeId: 'hepai_dorm',
    category: 'dorm',
    shapes: [
      { type: 'rect', x: 212, y: 204, w: 72, h: 32, rx: 4 },
      { type: 'rect', x: 212, y: 242, w: 72, h: 32, rx: 4 }
    ]
  },
  // 10栋：和湃苑
  {
    id: 'b_dorm10',
    placeId: 'dorm_10',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 304, y: 208, w: 74, h: 68, rx: 4 }]
  },
  // 24栋宿舍楼（最西南角）
  {
    id: 'b_dorm24',
    placeId: 'dorm_24',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 78, y: 400, w: 74, h: 48, rx: 5 }]
  },
  // 21栋宿舍楼（东北角）
  {
    id: 'b_dorm21',
    placeId: 'dorm_21',
    category: 'dorm',
    shapes: [{ type: 'rect', x: 792, y: 76, w: 94, h: 34, rx: 5 }]
  },
  // 17栋：和沣堂食堂
  {
    id: 'b_hefeng',
    placeId: 'hefeng_canteen',
    category: 'canteen',
    shapes: [{ type: 'rect', x: 486, y: 208, w: 82, h: 46, rx: 5 }]
  },
  // 8栋：和津堂食堂
  {
    id: 'b_hejin',
    placeId: 'hejin_canteen',
    category: 'canteen',
    shapes: [{ type: 'rect', x: 306, y: 300, w: 62, h: 76, rx: 5 }]
  },
  // 北区商业街（25栋东侧）
  {
    id: 'b_street',
    placeId: 'commercial_street',
    category: 'canteen',
    shapes: [{ type: 'rect', x: 424, y: 30, w: 128, h: 20, rx: 4 }]
  },
  // 北区菜鸟驿站（商业街最右侧）
  {
    id: 'b_cainiao_north',
    placeId: 'cainiao_north',
    category: 'service',
    shapes: [{ type: 'rect', x: 560, y: 30, w: 34, h: 20, rx: 4 }]
  },
  // 西区菜鸟驿站（待建区右上偏下、x=296 西侧路旁）
  {
    id: 'b_cainiao_west',
    placeId: 'cainiao_west',
    category: 'service',
    shapes: [{ type: 'rect', x: 256, y: 304, w: 22, h: 22, rx: 4 }]
  },
  // 20栋：学术交流中心 / 一站式服务社区（东北角 21栋南侧）
  {
    id: 'b_community',
    placeId: 'student_community',
    category: 'service',
    shapes: [{ type: 'rect', x: 792, y: 114, w: 50, h: 24, rx: 4 }]
  },
  // 22栋：后勤楼（15栋东南角）
  {
    id: 'b_logistics22',
    placeId: 'logistics_22',
    category: 'service',
    shapes: [{ type: 'rect', x: 726, y: 242, w: 28, h: 24, rx: 4 }]
  },
  // 18栋：和泺楼·体育馆
  {
    id: 'b_gym',
    placeId: 'gymnasium',
    category: 'sport',
    shapes: [{ type: 'rect', x: 792, y: 396, w: 88, h: 58, rx: 5 }]
  },
  // 19栋：和洛楼·大学生活动中心
  {
    id: 'b_activity',
    placeId: 'activity_center',
    category: 'service',
    shapes: [{ type: 'rect', x: 792, y: 472, w: 88, h: 38, rx: 5 }]
  },
  // 20栋：产学研综合楼（东南角，L型建筑）
  {
    id: 'b_heyang',
    placeId: 'heyang_plaza',
    category: 'teaching',
    shapes: [
      { type: 'rect', x: 778, y: 536, w: 98, h: 28, rx: 4 },
      { type: 'rect', x: 850, y: 516, w: 26, h: 48, rx: 4 }
    ]
  },
  // 东门（主校门门岗）
  {
    id: 'b_east_gate',
    placeId: 'east_gate',
    category: 'gate',
    shapes: [{ type: 'rect', x: 892, y: 356, w: 18, h: 30, rx: 4 }]
  },
  // 东北门（门岗）
  {
    id: 'b_ne_gate',
    placeId: 'northeast_gate',
    category: 'gate',
    shapes: [{ type: 'rect', x: 894, y: 138, w: 16, h: 20, rx: 4 }]
  }
]

// 正交主路网交叉点 + 图书馆北侧弯道
export const ROAD_NODES = {
  // 东侧南北大道（胜海大道内侧）
  n_ne_gate: { x: 902, y: 148, label: '东北门' },
  n_east_gate: { x: 902, y: 372, label: '东门' },
  n_dorm21: { x: 782, y: 102, label: '21栋宿舍' },
  n_dorm20: { x: 782, y: 126, label: '20栋一站式社区' },
  n_e_ne: { x: 782, y: 148 },
  n_e_track_n: { x: 782, y: 230 },
  n_e_track_s: { x: 782, y: 326 },
  n_e_gate_in: { x: 782, y: 372 },
  n_e_south1: { x: 782, y: 424, label: '18栋体育馆' },
  n_e_south_act: { x: 782, y: 490, label: '19栋活动中心' },
  n_e_south2: { x: 782, y: 528 },
  n_heyang: { x: 834, y: 528, label: '20栋产学研综合楼' },

  // 东北片区（15/16/20/22栋）
  n_ne_top: { x: 782, y: 66, label: '一站式社区' },
  n_heqing_n: { x: 576, y: 66 },
  n_dorm16: { x: 576, y: 132, label: '16栋和源苑' },
  n_heqing_nw: { x: 622, y: 148 },
  n_heqing_w: { x: 622, y: 200 },
  n_heqing_e: { x: 742, y: 214, label: '15栋和清苑' },
  n_logistics22: { x: 746, y: 268, label: '22栋后勤' },

  // 北横主干道（25栋 - 商业街 - 商业街菜鸟驿站）
  n_nw_corner: { x: 296, y: 66 },
  n_n_mid_w: { x: 388, y: 66 },
  n_north_mid: { x: 478, y: 66, label: '商业街' },
  n_cainiao_north: { x: 576, y: 66, label: '商业街菜鸟驿站' },

  // 中北部宿舍横路 (y = 200)
  n_dorm12: { x: 296, y: 132, label: '12栋和滂苑' },
  n_dorm13: { x: 388, y: 132, label: '13栋和湾苑' },
  n_w_200: { x: 296, y: 200 },
  n_m_200: { x: 388, y: 200 },
  n_dorm10: { x: 296, y: 242, label: '10栋和湃苑' },
  n_dorm11: { x: 388, y: 242, label: '11栋和港苑' },
  n_hecheng_mid: { x: 478, y: 200, label: '14栋和澄苑' },
  n_e_200: { x: 576, y: 200 },

  // 中轴主干道（和沣堂 -> 1栋图书馆弯道 -> 3栋 -> 东门）
  n_hefeng: { x: 478, y: 244, label: '17栋和沣堂' },
  n_lib_nw: { x: 478, y: 286 },
  n_lib_w_top: { x: 532, y: 274 },
  n_lib_w_mid: { x: 532, y: 298 },
  n_lib_w_spur: { x: 478, y: 298 },
  n_lib_w_bot: { x: 532, y: 342 },
  n_lib_w_plaza: { x: 564, y: 342 },
  n_lib_north: { x: 576, y: 264 },
  n_plaza_e: { x: 644, y: 266 },
  n_lib_e_top: { x: 676, y: 278 },
  n_lib_e_mid: { x: 676, y: 342 },
  n_lib_e_bot: { x: 632, y: 342 },
  n_curve_e: { x: 718, y: 294 },
  n_hesu_n: { x: 754, y: 332, label: '3栋和溯楼' },

  // 中南教学横路 (y = 396) 与 1栋图书馆正门、4/5/6/7 栋
  n_hejun_w: { x: 478, y: 344 },
  n_hejun_s: { x: 478, y: 396 },
  n_plaza_w_n: { x: 564, y: 396, label: '4栋东路' },
  n_plaza_s: { x: 591, y: 396, label: '和润广场' },
  n_lib_front: { x: 591, y: 342, label: '1栋图书馆正门' },
  n_hejun_e: { x: 626, y: 396 },
  n_med_nw: { x: 388, y: 396 },
  n_heze_s: { x: 478, y: 514 },
  n_plaza_w_s: { x: 564, y: 522 },
  n_mid_cross: { x: 626, y: 528 },

  // 西区道路（9栋、8栋和津堂、西区菜鸟驿站、南环直通24栋）
  n_hepai_s: { x: 296, y: 286, label: '9栋和湃苑' },
  n_west_ave_cainiao: { x: 296, y: 315 },
  n_cainiao_west: { x: 268, y: 315, label: '西区菜鸟驿站' },
  n_hejin: { x: 296, y: 396, label: '8栋和津堂' },
  n_dorm24_path_e: { x: 296, y: 424 },
  n_south_7: { x: 296, y: 492, label: '7栋南路' },
  n_south_6: { x: 388, y: 504 },

  // 西南外环与 24 栋（含待建区下半部东西小路）
  n_field_nw: { x: 174, y: 286 },
  n_dorm24_n: { x: 174, y: 374 },
  n_dorm24_path_w: { x: 174, y: 424 },
  n_field_sw: { x: 174, y: 476 },
  n_dorm24: { x: 116, y: 464, label: '24栋宿舍' }
}

// 道路连边（严格正交 + 图书馆弯道，无穿墙斜线）
export const ROAD_EDGES = [
  // 北横干道 (y = 66)
  { from: 'n_nw_corner', to: 'n_n_mid_w', name: '北区北路', major: true },
  { from: 'n_n_mid_w', to: 'n_north_mid', name: '北区北路', major: true },
  { from: 'n_north_mid', to: 'n_cainiao_north', name: '北区北路', major: true },
  { from: 'n_cainiao_north', to: 'n_ne_top', name: '北区北路', major: true },

  // 东区纵向大道 (x = 782) 与东北门、东门
  { from: 'n_ne_top', to: 'n_dorm21', name: '21栋西路', major: false },
  { from: 'n_dorm21', to: 'n_dorm20', name: '东区北路', major: true },
  { from: 'n_dorm20', to: 'n_e_ne', name: '东区北路', major: true },
  { from: 'n_e_ne', to: 'n_ne_gate', name: '东北门通道', major: true },
  { from: 'n_e_ne', to: 'n_e_track_n', name: '操场西路', major: true },
  { from: 'n_e_track_n', to: 'n_e_track_s', name: '操场西路', major: true },
  { from: 'n_e_track_s', to: 'n_e_gate_in', name: '东门大道', major: true },
  { from: 'n_east_gate', to: 'n_e_gate_in', name: '东门入口大道', major: true },
  { from: 'n_e_gate_in', to: 'n_e_south1', name: '东区南路', major: true },
  { from: 'n_e_south1', to: 'n_e_south_act', name: '东区南路', major: false },
  { from: 'n_e_south_act', to: 'n_e_south2', name: '东区南路', major: false },
  { from: 'n_e_south2', to: 'n_heyang', name: '东南商业路', major: false },

  // 中北部纵横路网
  { from: 'n_nw_corner', to: 'n_dorm12', name: '西区北路', major: true },
  { from: 'n_dorm12', to: 'n_w_200', name: '西区北路', major: true },
  { from: 'n_n_mid_w', to: 'n_dorm13', name: '12栋东路', major: false },
  { from: 'n_dorm13', to: 'n_m_200', name: '12栋东路', major: false },
  { from: 'n_north_mid', to: 'n_hecheng_mid', name: '校园中轴北路', major: true },
  { from: 'n_cainiao_north', to: 'n_dorm16', name: '14栋东路', major: false },
  { from: 'n_dorm16', to: 'n_e_200', name: '14栋东路', major: false },
  { from: 'n_w_200', to: 'n_m_200', name: '宿舍区横路', major: false },
  { from: 'n_m_200', to: 'n_hecheng_mid', name: '宿舍区横路', major: false },
  { from: 'n_hecheng_mid', to: 'n_e_200', name: '和沣堂北路', major: false },
  { from: 'n_e_200', to: 'n_lib_north', name: '17栋东路', major: false },
  { from: 'n_e_200', to: 'n_heqing_w', name: '15栋西侧横路', major: false },
  { from: 'n_heqing_w', to: 'n_heqing_nw', name: '15栋西侧小路', major: false },
  { from: 'n_heqing_nw', to: 'n_e_ne', name: '15栋北侧小路', major: false },
  { from: 'n_e_ne', to: 'n_heqing_e', name: '15栋南路', major: false },
  { from: 'n_heqing_e', to: 'n_logistics22', name: '22栋西路', major: false },
  { from: 'n_logistics22', to: 'n_curve_e', name: '和清苑南路', major: false },

  // 图书馆北侧弧形主干道（中轴 -> 北侧弯道 -> 3栋北 -> 东门）
  { from: 'n_hecheng_mid', to: 'n_hefeng', name: '校园中轴路', major: true },
  { from: 'n_hefeng', to: 'n_lib_nw', name: '校园中轴路', major: true },
  { from: 'n_lib_nw', to: 'n_lib_w_top', name: '图书馆北路', major: true },
  { from: 'n_lib_w_top', to: 'n_lib_north', name: '图书馆北路', major: true },
  { from: 'n_lib_north', to: 'n_plaza_e', name: '图书馆北路', major: true },
  { from: 'n_plaza_e', to: 'n_lib_e_top', name: '东门弧形主干道', major: true },
  { from: 'n_lib_e_top', to: 'n_curve_e', name: '东门弧形主干道', major: true },
  { from: 'n_curve_e', to: 'n_hesu_n', name: '东门弧形主干道', major: true },
  { from: 'n_hesu_n', to: 'n_e_gate_in', name: '东门主干道', major: true },
  { from: 'n_curve_e', to: 'n_e_track_n', name: '操场联络路', major: false },

  // 1栋图书馆东西两侧连通小路（1栋与2栋之间、1栋与3栋之间）
  { from: 'n_lib_w_top', to: 'n_lib_w_mid', name: '图书馆西侧小路', major: false },
  { from: 'n_lib_w_spur', to: 'n_lib_w_mid', name: '2栋北侧小路', major: false },
  { from: 'n_lib_w_mid', to: 'n_lib_w_bot', name: '图书馆西侧小路', major: false },
  { from: 'n_lib_w_bot', to: 'n_lib_w_plaza', name: '图书馆西侧小路', major: false },
  { from: 'n_lib_w_plaza', to: 'n_lib_front', name: '图书馆西侧小路', major: false },
  { from: 'n_plaza_w_n', to: 'n_lib_w_plaza', name: '和润广场西路', major: false },
  { from: 'n_lib_e_top', to: 'n_lib_e_mid', name: '图书馆东侧小路', major: false },
  { from: 'n_lib_e_mid', to: 'n_lib_e_bot', name: '图书馆东侧小路', major: false },
  { from: 'n_lib_e_bot', to: 'n_hejun_e', name: '图书馆东侧小路', major: false },
  { from: 'n_lib_e_bot', to: 'n_lib_front', name: '图书馆东侧小路', major: false },

  // 教学区横路 (y = 396) 与 2/3/4/5/6/7 栋
  { from: 'n_lib_nw', to: 'n_lib_w_spur', name: '校园中轴路', major: true },
  { from: 'n_lib_w_spur', to: 'n_hejun_w', name: '校园中轴路', major: true },
  { from: 'n_hejun_w', to: 'n_hejun_s', name: '校园中轴南路', major: true },
  { from: 'n_hejun_s', to: 'n_heze_s', name: '4栋西路', major: false },
  { from: 'n_hejin', to: 'n_med_nw', name: '7栋北路', major: true },
  { from: 'n_med_nw', to: 'n_hejun_s', name: '6栋北路', major: true },
  { from: 'n_hejun_s', to: 'n_plaza_w_n', name: '4栋北路', major: true },
  { from: 'n_plaza_w_n', to: 'n_plaza_s', name: '4栋北路', major: true },
  { from: 'n_plaza_w_n', to: 'n_plaza_w_s', name: '和润广场西路', major: false },
  { from: 'n_plaza_s', to: 'n_lib_front', name: '和润广场正门大道', major: true },
  { from: 'n_plaza_s', to: 'n_hejun_e', name: '3栋南路', major: true },
  { from: 'n_hejun_e', to: 'n_e_gate_in', name: '3栋南路', major: true },
  { from: 'n_hejun_e', to: 'n_mid_cross', name: '5栋西路', major: false },

  // 西区纵路 (x = 296) 与菜鸟驿站（仅接东侧大道）
  { from: 'n_w_200', to: 'n_dorm10', name: '9栋东路', major: true },
  { from: 'n_dorm10', to: 'n_hepai_s', name: '9栋东路', major: true },
  { from: 'n_hepai_s', to: 'n_lib_nw', name: '中心西路', major: true },
  { from: 'n_m_200', to: 'n_dorm11', name: '中心景观西路', major: false },
  { from: 'n_dorm11', to: 'n_med_nw', name: '中心景观西路', major: false },
  { from: 'n_hepai_s', to: 'n_west_ave_cainiao', name: '和津堂西路', major: true },
  { from: 'n_west_ave_cainiao', to: 'n_cainiao_west', name: '西区菜鸟驿站入口', major: false },
  { from: 'n_west_ave_cainiao', to: 'n_hejin', name: '和津堂西路', major: true },
  { from: 'n_hejin', to: 'n_dorm24_path_e', name: '7栋西路', major: true },
  { from: 'n_dorm24_path_e', to: 'n_south_7', name: '7栋西路', major: true },
  { from: 'n_dorm24_path_e', to: 'n_dorm24_path_w', name: '24栋东西小路', major: false },

  // 校园南环路（贯通 24栋 -> 7栋 -> 6栋 -> 4栋 -> 5栋 -> 19栋）
  { from: 'n_dorm24', to: 'n_field_sw', name: '24栋南路', major: true },
  { from: 'n_field_sw', to: 'n_south_7', name: '校园南环路', major: true },
  { from: 'n_south_7', to: 'n_south_6', name: '校园南环路', major: true },
  { from: 'n_south_6', to: 'n_heze_s', name: '校园南环路', major: true },
  { from: 'n_heze_s', to: 'n_plaza_w_s', name: '校园南环路', major: true },
  { from: 'n_plaza_w_s', to: 'n_mid_cross', name: '校园南环路', major: true },
  { from: 'n_mid_cross', to: 'n_e_south2', name: '校园南环路', major: true },

  // 西南外环绕行待建区
  { from: 'n_field_sw', to: 'n_dorm24_path_w', name: '西区外环路', major: false },
  { from: 'n_dorm24_path_w', to: 'n_dorm24_n', name: '西区外环路', major: false },
  { from: 'n_dorm24_n', to: 'n_field_nw', name: '西区外环路', major: false },
  { from: 'n_field_nw', to: 'n_hepai_s', name: '西区外环路', major: false }
]

// 26 个校内核心 POI（含楼栋编号 num 与防重叠标签坐标 lx, ly）
export const CAMPUS_PLACES = [
  {
    id: 'library',
    num: '1',
    name: '和润楼·图书馆（1栋）',
    shortName: '1栋图书馆',
    category: 'library',
    x: 591,
    y: 306,
    lx: 591,
    ly: 325,
    nodeId: 'n_lib_front',
    aliases: ['图书馆', '和润楼', '润楼', '1栋', '一栋', '1号楼', '一号楼', '行政楼', '综合楼', '行政综合楼', '阅览室', '阅览区', '自习室', '考研自习室', '借书', '还书'],
    hours: '服务及阅览区 8:20–21:30 · 六楼考研自习区 7:00–22:00',
    summary: '即校园正中央的 1 栋和润楼（集图书馆与行政办公于一体，位于 17 栋和沣堂南侧、2 栋和浚楼东侧），可从和润广场上二楼正门刷卡入馆。'
  },
  {
    id: 'east_gate',
    num: '门',
    name: '东门（主校门）',
    shortName: '东门',
    category: 'gate',
    x: 901,
    y: 372,
    lx: 901,
    ly: 344,
    nodeId: 'n_east_gate',
    aliases: ['东门', '学校东门', '主校门', '大门', '正门', '校门', '胜海大道'],
    hours: '24 小时门岗值守',
    summary: '学校主入口，紧邻胜海大道，进门沿东门弧形主干道向西直行即可到达 1 栋和润楼（图书馆）及中心教学区。'
  },
  {
    id: 'northeast_gate',
    num: '门',
    name: '东北门',
    shortName: '东北门',
    category: 'gate',
    x: 902,
    y: 148,
    lx: 902,
    ly: 172,
    nodeId: 'n_ne_gate',
    aliases: ['东北门', '北门', '小东门'],
    hours: '按校园门禁时段开放',
    summary: '位于校区东北侧，21 栋宿舍楼南侧与田径场北侧之间的路口处。'
  },
  {
    id: 'hejun_building',
    num: '2',
    name: '和浚楼·计算机教学楼（2栋）',
    shortName: '2栋和浚楼',
    category: 'teaching',
    x: 504,
    y: 346,
    lx: 514,
    ly: 372,
    nodeId: 'n_hejun_w',
    aliases: ['和浚楼', '浚楼', '计算机教学楼', '计算机学院', '2栋', '二栋', '2号楼', '二号楼', '2栋教学楼'],
    hours: '教学日 7:30–22:00',
    summary: '紧邻 1 栋和润楼（图书馆）西南侧，为计算机教学楼。'
  },
  {
    id: 'hesu_building',
    num: '3',
    name: '和溯楼（3栋·商教政外人智学院）',
    shortName: '3栋和溯楼',
    category: 'teaching',
    x: 710,
    y: 358,
    lx: 686,
    ly: 372,
    nodeId: 'n_hesu_n',
    aliases: ['和溯楼', '溯楼', '3栋', '三栋', '3号楼', '三号楼', '3栋办公楼', '商教政外人智学院', '商学院', '外国语学院', '人工智能学院', '教育学院', '政法学院'],
    hours: '教学与办公时段开放',
    summary: '位于东门主干道南侧、1 栋图书馆东南方向，为商教政外人智学院办公与教学楼。'
  },
  {
    id: 'heze_building',
    num: '4',
    name: '和泽楼（4栋教学楼）',
    shortName: '4栋和泽楼',
    category: 'teaching',
    x: 522,
    y: 446,
    lx: 522,
    ly: 478,
    nodeId: 'n_plaza_w_n',
    aliases: ['和泽楼', '泽楼', '4栋', '四栋', '4号楼', '四号楼', '4栋教学楼'],
    hours: '教学日 7:30–22:00',
    summary: '位于 2 栋和浚楼正南侧，为南部核心教学楼。'
  },
  {
    id: 'economics_building',
    num: '5',
    name: '和泓楼（5栋教学楼）',
    shortName: '5栋和泓楼',
    category: 'teaching',
    x: 690,
    y: 448,
    lx: 690,
    ly: 486,
    nodeId: 'n_hejun_e',
    aliases: ['和泓楼', '泓楼', '经济学院', '5栋', '五栋', '5号楼', '五号楼', '5栋教学楼'],
    hours: '教学日 7:30–22:00',
    summary: '位于 3 栋和溯楼南侧、4 栋和泽楼东侧、18 栋体育馆西侧。'
  },
  {
    id: 'medical_college',
    num: '6',
    name: '和沁楼·医学院（6栋）',
    shortName: '6栋和沁楼',
    category: 'teaching',
    x: 422,
    y: 446,
    lx: 422,
    ly: 478,
    nodeId: 'n_med_nw',
    aliases: ['和沁楼', '沁楼', '医学院', '转化医学研究中心', '6栋', '六栋', '6号楼', '六号楼', '6栋教学楼', '护理学院'],
    hours: '教学与实验时段开放',
    summary: '位于校区西南侧教学区（8 栋和津堂食堂东南侧、4 栋和泽楼西侧）。'
  },
  {
    id: 'office_7',
    num: '7',
    name: '人文艺术学院（7栋）',
    shortName: '7栋人文艺术',
    category: 'teaching',
    x: 326,
    y: 442,
    lx: 332,
    ly: 465,
    nodeId: 'n_south_7',
    aliases: ['人文艺术学院', '艺术学院', '人文学院', '7栋', '七栋', '7号楼', '七号楼', '7栋办公楼'],
    hours: '工作日 8:30–17:00',
    summary: '位于 6 栋和沁楼（医学院）西侧，南临校园南环路（可直通 24 栋）。'
  },
  {
    id: 'dorm_25',
    num: '25',
    name: '25栋宿舍楼',
    shortName: '25栋宿舍',
    category: 'dorm',
    x: 356,
    y: 40,
    lx: 356,
    ly: 18,
    nodeId: 'n_nw_corner',
    aliases: ['25栋', '25号楼', '二十五栋'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于校区最北侧，紧邻北区商业街西侧与 12 栋北侧。'
  },
  {
    id: 'dorm_12',
    num: '12',
    name: '和滂苑（12栋宿舍）',
    shortName: '12栋和滂苑',
    category: 'dorm',
    x: 341,
    y: 122,
    lx: 341,
    ly: 146,
    nodeId: 'n_dorm12',
    aliases: ['12栋', '12号楼', '十二栋', '和滂苑', '滂苑'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于北区宿舍群西侧，南邻 10 栋、东邻 13 栋。'
  },
  {
    id: 'dorm_13',
    num: '13',
    name: '和湾苑（13栋宿舍）',
    shortName: '13栋和湾苑',
    category: 'dorm',
    x: 433,
    y: 122,
    lx: 433,
    ly: 146,
    nodeId: 'n_dorm13',
    aliases: ['13栋', '13号楼', '十三栋', '和湾苑', '湾苑'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于北区宿舍群中部，西邻 12 栋、东邻 14 栋、南邻 11 栋。'
  },
  {
    id: 'hecheng_dorm',
    num: '14',
    name: '和澄苑（14栋宿舍）',
    shortName: '14栋和澄苑',
    category: 'dorm',
    x: 523,
    y: 122,
    lx: 523,
    ly: 146,
    nodeId: 'n_hecheng_mid',
    aliases: ['和澄苑', '澄苑', '14栋', '14号楼', '十四栋', '北区宿舍'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于北区宿舍群东侧，南侧紧邻 17 栋和沣堂食堂，北侧为北区商业街。'
  },
  {
    id: 'dorm_10',
    num: '10',
    name: '和湃苑（10栋宿舍）',
    shortName: '10栋和湃苑',
    category: 'dorm',
    x: 341,
    y: 234,
    lx: 341,
    ly: 256,
    nodeId: 'n_dorm10',
    aliases: ['10栋', '10号楼', '十栋'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于 12 栋南侧、9 栋东侧、8 栋和津堂食堂北侧。'
  },
  {
    id: 'dorm_11',
    num: '11',
    name: '和港苑（11栋宿舍）',
    shortName: '11栋和港苑',
    category: 'dorm',
    x: 433,
    y: 234,
    lx: 433,
    ly: 256,
    nodeId: 'n_dorm11',
    aliases: ['11栋', '11号楼', '十一栋', '和港苑', '港苑'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于 13 栋南侧、17 栋和沣堂食堂西侧、中心园林景观北侧。'
  },
  {
    id: 'dorm_16',
    num: '16',
    name: '和源苑（16栋宿舍）',
    shortName: '16栋和源苑',
    category: 'dorm',
    x: 622,
    y: 130,
    lx: 622,
    ly: 110,
    nodeId: 'n_dorm16',
    aliases: ['16栋', '16号楼', '十六栋', '和源苑', '源苑'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于 14 栋东侧、15 栋和清苑西北侧。'
  },
  {
    id: 'heqing_dorm',
    num: '15',
    name: '和清苑（15栋宿舍）',
    shortName: '15栋和清苑',
    category: 'dorm',
    x: 681,
    y: 196,
    lx: 681,
    ly: 215,
    nodeId: 'n_heqing_e',
    aliases: ['和清苑', '清苑', '15栋', '15号楼', '十五栋'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于校区东北部（15 栋和清苑），东邻田径场，向南穿过东门弧形路即可到达 1 栋图书馆。'
  },
  {
    id: 'hepai_dorm',
    num: '9',
    name: '和湃苑（9栋宿舍）',
    shortName: '9栋和湃苑',
    category: 'dorm',
    x: 248,
    y: 238,
    lx: 248,
    ly: 258,
    nodeId: 'n_hepai_s',
    aliases: ['和湃苑', '和雅苑', '9栋', '九栋', '9号楼', '西区宿舍'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于校区西部宿舍区（9 栋），南侧紧邻西区菜鸟驿站与 8 栋和津堂食堂。'
  },
  {
    id: 'dorm_21',
    num: '21',
    name: '21栋宿舍楼',
    shortName: '21栋宿舍',
    category: 'dorm',
    x: 839,
    y: 93,
    lx: 846,
    ly: 62,
    nodeId: 'n_dorm21',
    aliases: ['21栋', '21号楼', '二十一栋'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于校区东北角，紧邻 20 栋学术交流中心、一站式服务社区与东北门。'
  },
  {
    id: 'dorm_24',
    num: '24',
    name: '24栋宿舍楼',
    shortName: '24栋宿舍',
    category: 'dorm',
    x: 115,
    y: 424,
    lx: 115,
    ly: 446,
    nodeId: 'n_dorm24',
    aliases: ['24栋', '24号楼', '二十四栋'],
    hours: '宿舍区门禁 6:00–23:00',
    summary: '位于校区最西南角，沿南侧校园南环路向东可直达 7 栋、6 栋及中心教学区。'
  },
  {
    id: 'hefeng_canteen',
    num: '17',
    name: '和沣堂食堂（17栋）',
    shortName: '17栋和沣堂',
    category: 'canteen',
    x: 527,
    y: 231,
    lx: 527,
    ly: 248,
    nodeId: 'n_hefeng',
    aliases: ['和沣堂', '和沣堂食堂', '沣堂', '17栋', '17号楼', '一食堂', '第一食堂', '轻食主义', '食堂'],
    hours: '早中晚三餐时段 6:30–21:00',
    summary: '位于 1 栋和润楼（图书馆）正北侧、14 栋和澄苑正南侧，为校内核心食堂之一。'
  },
  {
    id: 'hejin_canteen',
    num: '8',
    name: '和津堂食堂（8栋）',
    shortName: '8栋和津堂',
    category: 'canteen',
    x: 337,
    y: 338,
    lx: 337,
    ly: 356,
    nodeId: 'n_hejin',
    aliases: ['和津堂', '和津堂食堂', '津堂', '8栋', '8号楼', '二食堂', '第二食堂', '2食堂', '瑞幸', '瑞幸咖啡', '益禾堂'],
    hours: '6:30–21:30',
    summary: '位于 9–10 栋和湃苑南侧、西区菜鸟驿站东侧、7 栋北侧。'
  },
  {
    id: 'commercial_street',
    num: '商',
    name: '北区商业街',
    shortName: '商业街',
    category: 'canteen',
    x: 488,
    y: 40,
    lx: 488,
    ly: 18,
    nodeId: 'n_north_mid',
    aliases: ['商业街', '北区商业街', '宝岛眼镜'],
    hours: '8:30–22:30',
    summary: '位于校园最北侧、14 栋和澄苑宿舍北边，东侧紧邻北区菜鸟驿站。'
  },
  {
    id: 'track_field',
    num: '场',
    name: '田径场（东区操场）',
    shortName: '田径场',
    category: 'sport',
    x: 842,
    y: 254,
    lx: 842,
    ly: 274,
    nodeId: 'n_e_track_n',
    aliases: ['操场', '田径场', '跑道', '足球场', '东区操场'],
    hours: '6:00–22:00',
    summary: '位于校区东侧、东门北边，标准 400 米塑胶跑道与足球场。'
  },
  {
    id: 'west_sports',
    num: '建',
    name: '西区待建运动场',
    shortName: '西区待建区',
    category: 'sport',
    x: 232,
    y: 390,
    lx: 232,
    ly: 408,
    nodeId: 'n_field_sw',
    aliases: ['西区运动场', '西区待建运动场', '待建运动场', '西区待建区', '西操场', '西区操场'],
    hours: '待建区域（请沿南环路或西区外环绕行）',
    summary: '位于校区西南侧、24 栋东侧，目前尚未建成；往返 24 栋请沿南侧校园南环路或北侧外环通行。'
  },
  {
    id: 'cainiao_west',
    num: '邮',
    name: '西区菜鸟驿站（和津堂西侧）',
    shortName: '西区菜鸟驿站',
    category: 'service',
    x: 267,
    y: 315,
    lx: 234,
    ly: 292,
    nodeId: 'n_cainiao_west',
    aliases: ['西区菜鸟驿站', '菜鸟驿站', '快递站', '快递驿站', '取快递', '寄快递', '西区快递', '24栋菜鸟驿站'],
    hours: '9:00–20:30',
    summary: '位于 8 栋和津堂食堂西侧路旁（待建区右上偏下），入口朝东接入南北主干道，往 24 栋需经南北大道绕行南环路。'
  },
  {
    id: 'cainiao_north',
    num: '邮',
    name: '北区菜鸟驿站（商业街东侧）',
    shortName: '商业街菜鸟驿站',
    category: 'service',
    x: 577,
    y: 40,
    lx: 602,
    ly: 18,
    nodeId: 'n_cainiao_north',
    aliases: ['北区菜鸟驿站', '商业街菜鸟驿站', '商业街快递', '北区快递'],
    hours: '9:00–20:30',
    summary: '位于北区商业街最右侧、14 栋和澄苑东北侧，方便北区宿舍同学取寄快递。'
  },
  {
    id: 'gymnasium',
    num: '18',
    name: '和泺楼·体育馆（18栋）',
    shortName: '18栋体育馆',
    category: 'sport',
    x: 836,
    y: 425,
    lx: 836,
    ly: 444,
    nodeId: 'n_e_south1',
    aliases: ['和泺楼', '泺楼', '体育馆', '18栋', '18号楼', '室内体育馆'],
    hours: '按场馆预约及教学时段开放',
    summary: '位于东门西南侧、田径场正南方向、19 栋和洛楼（大学生活动中心）北侧。'
  },
  {
    id: 'student_community',
    num: '服',
    name: '一站式服务社区（学术交流中心）',
    shortName: '一站式服务社区',
    category: 'service',
    x: 817,
    y: 126,
    lx: 748,
    ly: 130,
    nodeId: 'n_dorm20',
    aliases: ['一站式服务社区', '一站式学生社区', '一站式社区', '学术交流中心', '报到处', '事务中心'],
    hours: '工作日 8:30–17:00',
    summary: '位于校区东北角（21 栋宿舍楼南侧、和清苑北侧），提供学生综合事务一站式办理。'
  },
  {
    id: 'logistics_22',
    num: '22',
    name: '后勤楼（22栋）',
    shortName: '22栋后勤',
    category: 'service',
    x: 740,
    y: 254,
    lx: 736,
    ly: 274,
    nodeId: 'n_logistics22',
    aliases: ['后勤', '后勤楼', '后勤处', '后勤服务中心', '22栋', '22号楼'],
    hours: '工作日 8:30–17:00',
    summary: '位于 15 栋和清苑东南角、田径场西侧。'
  },
  {
    id: 'activity_center',
    num: '19',
    name: '和洛楼·大学生活动中心（19栋）',
    shortName: '19栋活动中心',
    category: 'service',
    x: 836,
    y: 491,
    lx: 836,
    ly: 512,
    nodeId: 'n_e_south_act',
    aliases: ['和洛楼', '洛楼', '大学生活动中心', '19栋', '19号楼', '十九栋', '活动中心'],
    hours: '8:30–21:30',
    summary: '位于 18 栋和泺楼（体育馆）南侧、校园东南角区域。'
  },
  {
    id: 'heyang_plaza',
    num: '20',
    name: '产学研综合楼（20栋）',
    shortName: '20栋产学研综合楼',
    category: 'teaching',
    x: 830,
    y: 549,
    lx: 830,
    ly: 582,
    nodeId: 'n_heyang',
    aliases: ['20栋', '20号楼', '二十栋', '产学研综合楼', '产学研', '和洋广场', '和洋购物广场'],
    hours: '教学与科研时段开放',
    summary: '位于校区东南角、19 栋大学生活动中心南侧，靠近胜海大道。'
  }
]

export const QUICK_ORIGINS = [
  'east_gate',
  'northeast_gate',
  'hecheng_dorm',
  'heqing_dorm',
  'hepai_dorm',
  'dorm_24'
]
