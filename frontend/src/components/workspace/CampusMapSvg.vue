<template>
  <div
    ref="wrapEl"
    class="cmap-wrap"
    :class="{ 'is-interactive': interactive, 'is-compact': compact, 'is-fill': fillHeight, 'is-grabbing': dragging }"
    @wheel="onWheel"
    @pointerdown="onPointerDown"
    @pointermove="onPointerMove"
    @pointerup="onPointerUp"
    @pointercancel="onPointerUp"
  >
    <svg
      class="cmap-svg"
      :viewBox="`0 0 ${VIEWBOX.width} ${VIEWBOX.height}`"
      preserveAspectRatio="xMidYMid meet"
      role="img"
      aria-label="武汉文理学院武湖校区平面导览图"
    >
      <defs>
        <marker
          id="cmap-arrow"
          viewBox="0 0 10 10"
          refX="7"
          refY="5"
          markerWidth="5.5"
          markerHeight="5.5"
          orient="auto-start-reverse"
        >
          <path d="M1.5 1.5L8.5 5L1.5 8.5" fill="none" stroke="#2F6F5E" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round" />
        </marker>
        <filter id="cmap-shadow" x="-10%" y="-10%" width="120%" height="120%">
          <feDropShadow dx="0" dy="1.5" stdDeviation="1.8" flood-color="#3F3A33" flood-opacity="0.12" />
        </filter>
        <pattern id="cmap-hatch" width="8" height="8" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
          <line x1="0" y1="0" x2="0" y2="8" stroke="#D9C48C" stroke-width="2" opacity="0.45" />
        </pattern>
      </defs>

      <g :transform="`translate(${pan.x}, ${pan.y}) scale(${zoom})`">
        <!-- 1. 底色与校外水系、胜海大道 -->
        <rect :width="VIEWBOX.width" :height="VIEWBOX.height" fill="#F5F1E6" />
        <polygon
          v-for="(poly, idx) in WATER_POLYGONS"
          :key="'w' + idx"
          :points="polyStr(poly)"
          fill="#CFE6EF"
          stroke="#B3D4E2"
          stroke-width="1.2"
        />
        <text x="58" y="96" font-size="11" fill="#6395AA" font-weight="500" opacity="0.85">武湖水系</text>

        <!-- 胜海大道 -->
        <line
          :x1="EAST_AVENUE.x1"
          :y1="EAST_AVENUE.y1"
          :x2="EAST_AVENUE.x2"
          :y2="EAST_AVENUE.y2"
          :stroke="'#E3DDD0'"
          :stroke-width="EAST_AVENUE.width"
        />
        <line
          :x1="EAST_AVENUE.x1"
          :y1="EAST_AVENUE.y1"
          :x2="EAST_AVENUE.x2"
          :y2="EAST_AVENUE.y2"
          stroke="#FFFFFF"
          stroke-width="1.4"
          stroke-dasharray="8 7"
          opacity="0.75"
        />
        <text x="920" y="218" font-size="11" fill="#7D7465" font-weight="600" writing-mode="tb" letter-spacing="3">胜海大道</text>

        <!-- 2. 校区边界与绿地 -->
        <polygon
          :points="polyStr(CAMPUS_BOUNDARY)"
          fill="#FCF9F2"
          stroke="#C2B8A3"
          stroke-width="1.8"
          stroke-dasharray="7 4"
        />
        <polygon
          v-for="(lawn, idx) in LAWNS"
          :key="'l' + idx"
          :points="polyStr(lawn)"
          fill="#DCEAD6"
          opacity="0.9"
        />

        <!-- 西区待建区虚线边界 -->
        <rect
          :x="UNBUILT_AREA.x"
          :y="UNBUILT_AREA.y"
          :width="UNBUILT_AREA.w"
          :height="UNBUILT_AREA.h"
          rx="6"
          fill="#E4EDE0"
          fill-opacity="0.6"
          stroke="#9BB694"
          stroke-width="1.3"
          stroke-dasharray="5 4"
        />

        <!-- 1栋图书馆南侧和润广场铺装 -->
        <rect
          :x="CENTRAL_PLAZA.x"
          :y="CENTRAL_PLAZA.y"
          :width="CENTRAL_PLAZA.w"
          :height="CENTRAL_PLAZA.h"
          rx="5"
          fill="#EFE9DA"
          stroke="#DED5C2"
          stroke-width="1"
        />
        <circle :cx="CENTRAL_PLAZA.x + CENTRAL_PLAZA.w / 2" :cy="CENTRAL_PLAZA.y + CENTRAL_PLAZA.h * 0.45" r="3.5" fill="#C86D3B" opacity="0.75" />

        <!-- 球场与田径场 -->
        <g v-for="(c, idx) in SPORTS_FEATURES.courts" :key="'ct' + idx">
          <rect :x="c.x" :y="c.y" :width="c.w" :height="c.h" rx="3" fill="#D2E4CE" stroke="#B4CEAF" stroke-width="1" />
          <line :x1="c.x + c.w / 2" :y1="c.y + 3" :x2="c.x + c.w / 2" :y2="c.y + c.h - 3" stroke="#FFFFFF" stroke-width="0.9" opacity="0.8" />
        </g>

        <g class="cmap-track" @click.stop="selectById('track_field')">
          <rect
            :x="SPORTS_FEATURES.track.cx - SPORTS_FEATURES.track.rx"
            :y="SPORTS_FEATURES.track.cy - SPORTS_FEATURES.track.ry"
            :width="SPORTS_FEATURES.track.rx * 2"
            :height="SPORTS_FEATURES.track.ry * 2"
            :rx="SPORTS_FEATURES.track.rx"
            fill="#E39D83"
            stroke="#CE7F63"
            stroke-width="1.4"
          />
          <rect
            :x="SPORTS_FEATURES.track.cx - SPORTS_FEATURES.track.rx + 12"
            :y="SPORTS_FEATURES.track.cy - SPORTS_FEATURES.track.ry + 14"
            :width="(SPORTS_FEATURES.track.rx - 12) * 2"
            :height="(SPORTS_FEATURES.track.ry - 14) * 2"
            :rx="SPORTS_FEATURES.track.rx - 12"
            fill="#A8CE9F"
            stroke="#FFFFFF"
            stroke-width="1.1"
          />
          <line
            :x1="SPORTS_FEATURES.track.cx - SPORTS_FEATURES.track.rx + 14"
            :y1="SPORTS_FEATURES.track.cy"
            :x2="SPORTS_FEATURES.track.cx + SPORTS_FEATURES.track.rx - 14"
            :y2="SPORTS_FEATURES.track.cy"
            stroke="#FFFFFF"
            stroke-width="1"
            opacity="0.85"
          />
          <circle
            :cx="SPORTS_FEATURES.track.cx"
            :cy="SPORTS_FEATURES.track.cy"
            r="11"
            fill="none"
            stroke="#FFFFFF"
            stroke-width="1"
            opacity="0.85"
          />
        </g>

        <!-- 3. 统一道路网（先描边再填充，路口自然融合） -->
        <g stroke-linecap="round" stroke-linejoin="round">
          <line
            v-for="(e, idx) in ROAD_EDGES"
            :key="'rb' + idx"
            :x1="ROAD_NODES[e.from].x"
            :y1="ROAD_NODES[e.from].y"
            :x2="ROAD_NODES[e.to].x"
            :y2="ROAD_NODES[e.to].y"
            stroke="#DED5C2"
            :stroke-width="e.major ? 14 : 10"
          />
          <line
            v-for="(e, idx) in ROAD_EDGES"
            :key="'rf' + idx"
            :x1="ROAD_NODES[e.from].x"
            :y1="ROAD_NODES[e.from].y"
            :x2="ROAD_NODES[e.to].x"
            :y2="ROAD_NODES[e.to].y"
            stroke="#FFFFFF"
            :stroke-width="e.major ? 10.5 : 7"
          />
        </g>

        <!-- 4. 建筑轮廓块 -->
        <g
          v-for="b in BUILDINGS"
          :key="b.id"
          class="cmap-building"
          :class="{
            'is-target': b.placeId === targetId,
            'is-origin': b.placeId === originId,
            'is-dim': isDimmed(b.category)
          }"
          filter="url(#cmap-shadow)"
          @click.stop="selectById(b.placeId)"
        >
          <rect
            v-for="(s, si) in b.shapes"
            :key="si"
            :x="s.x"
            :y="s.y"
            :width="s.w"
            :height="s.h"
            :rx="s.rx || 4"
            :fill="buildingFill(b)"
            :stroke="buildingStroke(b)"
            :stroke-width="b.placeId === targetId || b.placeId === originId ? 2.2 : 1.2"
          />
        </g>

        <!-- 5. 步行路线高亮层 -->
        <g v-if="routePolyline">
          <polyline
            :points="routePolyline"
            fill="none"
            stroke="#FFFFFF"
            stroke-width="8.5"
            stroke-linecap="round"
            stroke-linejoin="round"
            opacity="0.92"
          />
          <polyline
            :points="routePolyline"
            fill="none"
            stroke="#2F6F5E"
            stroke-width="4.2"
            stroke-linecap="round"
            stroke-linejoin="round"
            stroke-dasharray="9 6"
            class="cmap-route-anim"
            marker-end="url(#cmap-arrow)"
          />
        </g>

        <!-- 6. 建筑编号标点与起终点水滴定位标 -->
        <g v-for="p in visibleLabels" :key="p.id" class="cmap-poi" @click.stop="selectById(p.id)">
          <!-- 起点水滴定位标 -->
          <template v-if="p.id === originId">
            <g :transform="`translate(${p.x}, ${p.y})`">
              <path
                d="M0 0 C-7 -9 -11 -14 -11 -20 A11 11 0 1 1 11 -20 C11 -14 7 -9 0 0 Z"
                fill="#2F6F5E"
                stroke="#FFFFFF"
                stroke-width="2"
              />
              <text x="0" y="-20" text-anchor="middle" dominant-baseline="central" font-size="9.5" font-weight="700" fill="#FFFFFF">起</text>
            </g>
          </template>

          <!-- 终点水滴定位标（带脉冲外环） -->
          <template v-else-if="p.id === targetId">
            <circle :cx="p.x" :cy="p.y" r="14" fill="#C86D3B" opacity="0.24" class="cmap-pulse" />
            <g :transform="`translate(${p.x}, ${p.y})`">
              <path
                d="M0 0 C-8 -10 -12 -15 -12 -22 A12 12 0 1 1 12 -22 C12 -15 8 -10 0 0 Z"
                fill="#C86D3B"
                stroke="#FFFFFF"
                stroke-width="2.2"
              />
              <text x="0" y="-22" text-anchor="middle" dominant-baseline="central" font-size="10" font-weight="700" fill="#FFFFFF">终</text>
            </g>
          </template>

          <!-- 普通建筑小编号徽章 -->
          <template v-else>
            <g :opacity="isDimmed(p.category) ? 0.28 : 0.96">
              <circle
                :cx="p.x"
                :cy="p.y"
                :r="p.num && p.num.length > 2 ? 9.5 : 7.2"
                :fill="categoryColor(p.category)"
                stroke="#FFFFFF"
                stroke-width="1.4"
              />
              <text
                :x="p.x"
                :y="p.y + 0.4"
                text-anchor="middle"
                dominant-baseline="central"
                :font-size="p.num && p.num.length > 2 ? 6.5 : 8"
                font-weight="700"
                fill="#FFFFFF"
              >{{ p.num || '·' }}</text>
            </g>
          </template>

          <!-- 防重叠胶囊标签 -->
          <g :transform="`translate(${labelX(p)}, ${labelY(p)})`" :opacity="isDimmed(p.category) && p.id !== targetId && p.id !== originId ? 0.28 : 1">
            <rect
              :x="-pillWidth(p) / 2"
              y="-9"
              :width="pillWidth(p)"
              height="18"
              rx="9"
              :fill="pillFill(p)"
              :stroke="pillStroke(p)"
              stroke-width="1"
            />
            <text
              x="0"
              y="0.5"
              text-anchor="middle"
              dominant-baseline="central"
              :font-size="p.id === targetId || p.id === originId ? 10.5 : 9.2"
              :font-weight="p.id === targetId || p.id === originId || p.id === 'library' ? 600 : 500"
              :fill="pillText(p)"
            >{{ p.shortName }}</text>
          </g>
        </g>

        <!-- 7. 指北针与比例尺 -->
        <g transform="translate(946, 540)">
          <circle cx="0" cy="0" r="15" fill="#FFFFFF" fill-opacity="0.88" stroke="#D7CEBC" stroke-width="1" />
          <path d="M0 -10 L4 4 L0 1 L-4 4 Z" fill="#C86D3B" />
          <text x="0" y="11" text-anchor="middle" font-size="8" font-weight="700" fill="#5D5548">N</text>
        </g>
        <g transform="translate(838, 602)">
          <line x1="0" y1="0" x2="113" y2="0" stroke="#6B6256" stroke-width="1.6" />
          <line x1="0" y1="-4" x2="0" y2="2" stroke="#6B6256" stroke-width="1.4" />
          <line x1="113" y1="-4" x2="113" y2="2" stroke="#6B6256" stroke-width="1.4" />
          <text x="56.5" y="-5" text-anchor="middle" font-size="9.5" fill="#6B6256">约 100 米</text>
        </g>
      </g>
    </svg>

    <!-- 交互控制浮钮 -->
    <div v-if="interactive" class="cmap-controls" @pointerdown.stop>
      <button type="button" title="放大" @click="zoomBy(1.25)">+</button>
      <button type="button" title="缩小" @click="zoomBy(0.8)">−</button>
      <button type="button" title="复位视图" @click="resetView">复位</button>
    </div>
  </div>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import {
  BUILDINGS,
  CAMPUS_BOUNDARY,
  CAMPUS_PLACES,
  CENTRAL_PLAZA,
  EAST_AVENUE,
  LAWNS,
  PLACE_CATEGORIES,
  ROAD_EDGES,
  ROAD_NODES,
  SPORTS_FEATURES,
  UNBUILT_AREA,
  VIEWBOX,
  WATER_POLYGONS
} from '../../data/campusMapData'

const props = defineProps({
  originId: { type: String, default: '' },
  targetId: { type: String, default: '' },
  routePoints: { type: Array, default: () => [] },
  interactive: { type: Boolean, default: false },
  compact: { type: Boolean, default: false },
  fillHeight: { type: Boolean, default: false },
  activeCategory: { type: String, default: 'all' }
})

const emit = defineEmits(['select-place'])

const wrapEl = ref(null)
const zoom = ref(1)
const pan = reactive({ x: 0, y: 0 })
const dragging = ref(false)
let dragStart = null
let dragMoved = false
let pointerCaptured = false

function clamp(v, min, max) {
  return Math.max(min, Math.min(max, v))
}

function clampPan(nx, ny, z = zoom.value) {
  const minX = Math.min(0, VIEWBOX.width * (1 - z)) - 120
  const maxX = Math.max(0, VIEWBOX.width * (1 - z)) + 120
  const minY = Math.min(0, VIEWBOX.height * (1 - z)) - 90
  const maxY = Math.max(0, VIEWBOX.height * (1 - z)) + 90
  return {
    x: clamp(nx, minX, maxX),
    y: clamp(ny, minY, maxY)
  }
}

function getSvgPoint(clientX, clientY) {
  if (!wrapEl.value) return { x: VIEWBOX.width / 2, y: VIEWBOX.height / 2, unitPerPx: 1 }
  const rect = wrapEl.value.getBoundingClientRect()
  const scale = Math.min(rect.width / VIEWBOX.width, rect.height / VIEWBOX.height) || 1
  const renderedW = VIEWBOX.width * scale
  const renderedH = VIEWBOX.height * scale
  const offsetX = rect.left + (rect.width - renderedW) / 2
  const offsetY = rect.top + (rect.height - renderedH) / 2
  return {
    x: (clientX - offsetX) / scale,
    y: (clientY - offsetY) / scale,
    unitPerPx: 1 / scale
  }
}

function zoomBy(factor, focal = { x: VIEWBOX.width / 2, y: VIEWBOX.height / 2 }) {
  const next = clamp(zoom.value * factor, 0.85, 4.0)
  const ratio = next / zoom.value
  const nx = focal.x - (focal.x - pan.x) * ratio
  const ny = focal.y - (focal.y - pan.y) * ratio
  zoom.value = next
  const clamped = clampPan(nx, ny, next)
  pan.x = clamped.x
  pan.y = clamped.y
}

function resetView() {
  zoom.value = 1
  pan.x = 0
  pan.y = 0
}

function onWheel(e) {
  if (!props.interactive) return
  e.preventDefault()
  const pt = getSvgPoint(e.clientX, e.clientY)
  zoomBy(e.deltaY < 0 ? 1.18 : 0.85, pt)
}

function onPointerDown(e) {
  if (!props.interactive || e.button !== 0) return
  dragging.value = false
  dragMoved = false
  pointerCaptured = false
  const { unitPerPx } = getSvgPoint(e.clientX, e.clientY)
  dragStart = { x: e.clientX, y: e.clientY, px: pan.x, py: pan.y, unitPerPx }
}

function onPointerMove(e) {
  if (!dragStart) return
  const dx = e.clientX - dragStart.x
  const dy = e.clientY - dragStart.y
  if (!dragMoved) {
    if (Math.hypot(dx, dy) <= 4) return
    dragMoved = true
    dragging.value = true
    try {
      e.currentTarget?.setPointerCapture?.(e.pointerId)
      pointerCaptured = true
    } catch { /* ignore */ }
  }
  const clamped = clampPan(
    dragStart.px + dx * dragStart.unitPerPx,
    dragStart.py + dy * dragStart.unitPerPx
  )
  pan.x = clamped.x
  pan.y = clamped.y
}

function onPointerUp(e) {
  if (!dragStart) return
  if (pointerCaptured) {
    try {
      if (e?.pointerId != null) e.currentTarget?.releasePointerCapture?.(e.pointerId)
    } catch { /* ignore */ }
  }
  dragging.value = false
  dragStart = null
  pointerCaptured = false
  if (dragMoved) {
    setTimeout(() => { dragMoved = false }, 0)
  }
}

const polyStr = pts => pts.map(p => `${p[0]},${p[1]}`).join(' ')

const routePolyline = computed(() => {
  if (!props.routePoints || props.routePoints.length < 2) return ''
  return props.routePoints.map(p => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(' ')
})

const visibleLabels = computed(() => {
  // 始终保证起点、终点在最顶层绘制
  const ordered = [...CAMPUS_PLACES].sort((a, b) => {
    const score = p => (p.id === props.targetId ? 2 : p.id === props.originId ? 1 : 0)
    return score(a) - score(b)
  })
  return ordered
})

function isDimmed(category) {
  return props.activeCategory && props.activeCategory !== 'all' && props.activeCategory !== category
}

function categoryColor(cat) {
  return (PLACE_CATEGORIES[cat] || PLACE_CATEGORIES.service).color
}

function buildingFill(b) {
  if (b.placeId === props.targetId) return '#FCE7DB'
  if (b.placeId === props.originId) return '#DFEFE9'
  return (PLACE_CATEGORIES[b.category] || PLACE_CATEGORIES.service).fill
}

function buildingStroke(b) {
  if (b.placeId === props.targetId) return '#C86D3B'
  if (b.placeId === props.originId) return '#2F6F5E'
  return (PLACE_CATEGORIES[b.category] || PLACE_CATEGORIES.service).stroke
}

function labelX(p) {
  return p.lx ?? p.x
}

function labelY(p) {
  if (p.ly != null) return p.ly
  if (p.id === 'east_gate' || p.id === 'heyang_plaza') return p.y - 19
  return p.y + 20
}

function pillWidth(p) {
  return Math.max(42, p.shortName.length * 10.5 + 14)
}

function pillFill(p) {
  if (p.id === props.targetId) return '#C86D3B'
  if (p.id === props.originId) return '#2F6F5E'
  if (p.id === 'library') return '#FFF5EE'
  return '#FFFFFF'
}

function pillStroke(p) {
  if (p.id === props.targetId) return '#B85023'
  if (p.id === props.originId) return '#24584A'
  if (p.id === 'library') return '#DDA182'
  return '#DDD4C3'
}

function pillText(p) {
  if (p.id === props.targetId || p.id === props.originId) return '#FFFFFF'
  if (p.id === 'library') return '#B85023'
  return '#4A443B'
}

function selectById(placeId) {
  if (dragMoved) {
    dragMoved = false
    return
  }
  const place = CAMPUS_PLACES.find(p => p.id === placeId)
  if (place) emit('select-place', place)
}
</script>

<style scoped>
.cmap-wrap {
  position: relative;
  width: 100%;
  background: #f5f1e6;
  border-radius: 10px;
  overflow: hidden;
  user-select: none;
}

.cmap-wrap.is-interactive {
  cursor: grab;
  touch-action: none;
}

.cmap-wrap.is-grabbing {
  cursor: grabbing;
}

.cmap-svg {
  display: block;
  width: 100%;
  height: auto;
}

.cmap-wrap.is-fill {
  flex: 1;
  min-height: 0;
  height: 100%;
}

.cmap-wrap.is-fill .cmap-svg {
  width: 100%;
  height: 100%;
}

.cmap-building,
.cmap-poi,
.cmap-track {
  cursor: pointer;
  transition: opacity 0.16s ease;
}

.cmap-building:hover rect {
  filter: brightness(0.95);
}

.cmap-building.is-dim {
  opacity: 0.35;
}

.cmap-route-anim {
  stroke-dashoffset: 0;
  animation: cmap-dash 1.2s linear infinite;
}

@keyframes cmap-dash {
  to {
    stroke-dashoffset: -30;
  }
}

.cmap-pulse {
  transform-origin: center;
  animation: cmap-pulse-anim 1.8s ease-out infinite;
}

@keyframes cmap-pulse-anim {
  0% { opacity: 0.35; }
  70% { opacity: 0.08; }
  100% { opacity: 0.35; }
}

.cmap-controls {
  position: absolute;
  right: 12px;
  top: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  z-index: 5;
}

.cmap-controls button {
  min-width: 34px;
  height: 30px;
  padding: 0 8px;
  border-radius: 8px;
  border: 1px solid #dfd6c3;
  background: rgba(255, 255, 255, 0.94);
  color: #3f3a33;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  box-shadow: 0 2px 8px rgba(63, 58, 51, 0.08);
  transition: border-color 0.15s ease, color 0.15s ease;
}

.cmap-controls button:hover {
  border-color: #2f6f5e;
  color: #2f6f5e;
}
</style>
