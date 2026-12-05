import { CAMPUS_PLACES, ROAD_EDGES, ROAD_NODES, VIEWBOX } from '../data/campusMapData.js'

const PLACE_BY_ID = Object.fromEntries(CAMPUS_PLACES.map(p => [p.id, p]))

// 构建邻接表（无向图）
const ADJ = (() => {
  const map = {}
  for (const id of Object.keys(ROAD_NODES)) map[id] = []
  for (const edge of ROAD_EDGES) {
    const a = ROAD_NODES[edge.from]
    const b = ROAD_NODES[edge.to]
    if (!a || !b) continue
    const len = Math.hypot(b.x - a.x, b.y - a.y)
    map[edge.from].push({ to: edge.to, len, name: edge.name })
    map[edge.to].push({ to: edge.from, len, name: edge.name })
  }
  return map
})()

export function getPlaceById(id) {
  return PLACE_BY_ID[id] || null
}

// 预编译所有别名匹配项（按关键词长度降序，优先精确长词）
const ALIAS_ENTRIES = (() => {
  const list = []
  for (const p of CAMPUS_PLACES) {
    const terms = new Set([p.name, p.shortName, ...(p.aliases || [])])
    for (const term of terms) {
      if (!term) continue
      list.push({ term, lower: term.toLowerCase(), placeId: p.id })
    }
  }
  return list.sort((a, b) => b.term.length - a.term.length)
})()

const WAYFINDING_RE = /(怎么去|怎么走|怎么到|怎么前往|怎么找|在哪|在哪里|在什么地方|在啥位置|位置|路线|导览|地图|多远|距离|步行|导航|去.*怎么|从.*到|从.*去)/
const FROM_TO_RE = /从\s*([^，。？！,\s]{1,18}?)\s*(?:出发)?(?:到|去|前往|走去|走到|至)\s*([^，。？！,\s]{1,18})/
const PAIR_TO_RE = /([^，。？！,\s]{2,14}?)\s*(?:到|去|前往|至)\s*([^，。？！,\s]{2,14})/

function findPlaceMentions(text) {
  const raw = String(text || '')
  const lower = raw.toLowerCase()
  const occupied = []
  const hits = []

  for (const item of ALIAS_ENTRIES) {
    let idx = lower.indexOf(item.lower)
    while (idx !== -1) {
      const end = idx + item.lower.length
      const overlaps = occupied.some(([s, e]) => !(end <= s || idx >= e))
      if (!overlaps) {
        occupied.push([idx, end])
        hits.push({ placeId: item.placeId, index: idx, term: item.term })
      }
      idx = lower.indexOf(item.lower, end)
    }
  }
  return hits.sort((a, b) => a.index - b.index)
}

function matchSinglePlace(fragment) {
  const hits = findPlaceMentions(fragment)
  return hits.length ? hits[0].placeId : null
}

/**
 * 识别问答文本中的校园地点与问路意图。
 * 返回：
 * - { mode: 'route', originId, targetId, originExplicit }
 * - { mode: 'mention', originId, targetId, originExplicit: false }
 * - null
 */
export function detectMapIntent(question, answer = '') {
  const q = String(question || '').trim()
  if (!q) return null

  const isWayfinding = WAYFINDING_RE.test(q)
  let originId = null
  let targetId = null
  let originExplicit = false

  // 1) 优先匹配「从 A 到/去 B」
  const mFromTo = q.match(FROM_TO_RE)
  if (mFromTo) {
    const a = matchSinglePlace(mFromTo[1])
    const b = matchSinglePlace(mFromTo[2])
    if (a && b && a !== b) {
      originId = a
      targetId = b
      originExplicit = true
    } else if (b) {
      targetId = b
    } else if (a) {
      originId = a
      originExplicit = true
    }
  }

  // 2) 次选匹配「A 到/去 B」
  if (!targetId) {
    const mPair = q.match(PAIR_TO_RE)
    if (mPair) {
      const a = matchSinglePlace(mPair[1])
      const b = matchSinglePlace(mPair[2])
      if (a && b && a !== b) {
        originId = a
        targetId = b
        originExplicit = true
      }
    }
  }

  // 3) 兜底按出现顺序提取问题（及回答）中的地点
  if (!targetId) {
    const qHits = findPlaceMentions(q)
    const uniqueQ = [...new Set(qHits.map(h => h.placeId))]
    if (uniqueQ.length >= 2) {
      originId = uniqueQ[0]
      targetId = uniqueQ[uniqueQ.length - 1]
      originExplicit = true
    } else if (uniqueQ.length === 1) {
      targetId = uniqueQ[0]
    } else if (isWayfinding && answer) {
      const aHits = findPlaceMentions(answer)
      if (aHits.length) targetId = aHits[0].placeId
    }
  }

  if (!targetId) return null

  const defaultOrigin = targetId === 'east_gate' ? 'hefeng_canteen' : 'east_gate'
  return {
    mode: isWayfinding ? 'route' : 'mention',
    originId: originId || defaultOrigin,
    targetId,
    originExplicit
  }
}

function directionLabel(dx, dy) {
  if (Math.hypot(dx, dy) < 1e-3) return ''
  const angle = (Math.atan2(dy, dx) * 180) / Math.PI
  if (angle >= -22.5 && angle < 22.5) return '向东'
  if (angle >= 22.5 && angle < 67.5) return '向东南'
  if (angle >= 67.5 && angle < 112.5) return '向南'
  if (angle >= 112.5 && angle < 157.5) return '向西南'
  if (angle >= 157.5 || angle < -157.5) return '向西'
  if (angle >= -157.5 && angle < -112.5) return '向西北'
  if (angle >= -112.5 && angle < -67.5) return '向北'
  return '向东北'
}

/**
 * 基于统一路网计算两点间最短步行路径（Dijkstra）。
 */
export function findShortestPath(originId, targetId) {
  const origin = getPlaceById(originId)
  const target = getPlaceById(targetId)
  if (!origin || !target) return null

  if (origin.id === target.id) {
    return {
      origin,
      target,
      points: [{ x: target.x, y: target.y }],
      nodeIds: [target.nodeId],
      segments: [],
      distanceMeters: 0,
      walkMinutes: 0,
      summaryText: `当前定位即在${target.name}。`
    }
  }

  const startNode = origin.nodeId
  const endNode = target.nodeId
  if (!ROAD_NODES[startNode] || !ROAD_NODES[endNode]) return null

  // Dijkstra
  const dist = {}
  const prev = {}
  const prevEdge = {}
  const visited = new Set()

  for (const id of Object.keys(ROAD_NODES)) dist[id] = Infinity
  dist[startNode] = 0

  while (true) {
    let u = null
    let best = Infinity
    for (const id of Object.keys(ROAD_NODES)) {
      if (!visited.has(id) && dist[id] < best) {
        best = dist[id]
        u = id
      }
    }
    if (!u || u === endNode) break
    visited.add(u)

    for (const edge of ADJ[u] || []) {
      if (visited.has(edge.to)) continue
      const alt = dist[u] + edge.len
      if (alt < dist[edge.to]) {
        dist[edge.to] = alt
        prev[edge.to] = u
        prevEdge[edge.to] = edge
      }
    }
  }

  if (!Number.isFinite(dist[endNode])) return null

  const nodeIds = []
  const rawEdges = []
  let cur = endNode
  while (cur) {
    nodeIds.unshift(cur)
    if (prevEdge[cur]) rawEdges.unshift({ from: prev[cur], to: cur, name: prevEdge[cur].name, len: prevEdge[cur].len })
    cur = prev[cur]
  }

  // 组装折线点（含起终点建筑锚点，去重过近点）
  const rawPoints = [
    { x: origin.x, y: origin.y },
    ...nodeIds.map(id => ({ x: ROAD_NODES[id].x, y: ROAD_NODES[id].y })),
    { x: target.x, y: target.y }
  ]

  const points = []
  for (const pt of rawPoints) {
    const last = points[points.length - 1]
    if (!last || Math.hypot(pt.x - last.x, pt.y - last.y) > 4) {
      points.push(pt)
    }
  }

  // 计算总长度（节点路网长度 + 起终点接驳段）
  let totalUnits = 0
  for (let i = 1; i < points.length; i++) {
    totalUnits += Math.hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
  }

  const distanceMeters = Math.max(20, Math.round((totalUnits * VIEWBOX.metersPerUnit) / 5) * 5)
  const walkMinutes = Math.max(1, Math.round(distanceMeters / 75))

  // 合并同路段生成清晰文字指引
  const merged = []
  for (const e of rawEdges) {
    const a = ROAD_NODES[e.from]
    const b = ROAD_NODES[e.to]
    const dir = directionLabel(b.x - a.x, b.y - a.y)
    const last = merged[merged.length - 1]
    if (last && last.name === e.name && last.dir === dir) {
      last.len += e.len
      last.to = e.to
    } else {
      merged.push({ name: e.name, dir, len: e.len, to: e.to })
    }
  }

  const stepPhrases = merged.map(s => {
    const m = Math.max(15, Math.round((s.len * VIEWBOX.metersPerUnit) / 5) * 5)
    return `沿${s.name}${s.dir}步行约 ${m} 米`
  })

  const summaryText = stepPhrases.length
    ? `从${origin.shortName}出发，${stepPhrases.join('，然后')}，即可到达${target.name}。`
    : `从${origin.shortName}步行即可直达${target.name}。`

  return {
    origin,
    target,
    points,
    nodeIds,
    segments: merged,
    distanceMeters,
    walkMinutes,
    summaryText
  }
}

/**
 * 当后端知识库未覆盖纯校内问路问题时，提供基于静态路网的本地回答文本。
 */
export function buildLocalWayfindingAnswer(route, targetPlace) {
  if (!route || !targetPlace) return ''
  const lines = [
    `${targetPlace.name}位置指引：${targetPlace.summary}`,
    `推荐步行路线：${route.summaryText}（全程估算约 ${route.distanceMeters} 米，步行约 ${route.walkMinutes} 分钟）`
  ]
  if (targetPlace.hours) {
    lines.push(`参考开放时间：${targetPlace.hours}`)
  }
  lines.push('提示：以上路线与距离基于校园平面路网静态测算，仅供参考；下方地图可切换起点或全屏缩放查看。')
  return lines.join('\n\n')
}
