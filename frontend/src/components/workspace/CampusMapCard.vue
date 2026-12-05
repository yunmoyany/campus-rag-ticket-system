<template>
  <div class="cmap-card">
    <div class="cmap-card-head">
      <div class="cmap-card-title">
        <span class="cmap-dot"></span>
        <span>校园地图指引</span>
        <b v-if="activeOrigin && targetPlace">
          {{ activeOrigin.shortName }} → {{ targetPlace.shortName }}
        </b>
        <b v-else-if="targetPlace">{{ targetPlace.name }}</b>
      </div>
      <div class="cmap-card-actions">
        <span v-if="routeInfo" class="cmap-badge">
          约 {{ routeInfo.distanceMeters }} 米 · 步行 {{ routeInfo.walkMinutes }} 分钟
        </span>
        <button type="button" class="cmap-expand-btn" @click="modalOpen = true">
          全屏查看 ⤢
        </button>
      </div>
    </div>

    <div class="cmap-origins">
      <span class="cmap-origins-lbl">出发地：</span>
      <button
        v-for="oid in quickOriginList"
        :key="oid"
        type="button"
        class="cmap-chip"
        :class="{ on: currentOriginId === oid }"
        @click="currentOriginId = oid"
      >
        {{ placeShortName(oid) }}
      </button>
      <button
        type="button"
        class="cmap-chip"
        :class="{ on: !currentOriginId }"
        @click="currentOriginId = ''"
      >
        仅看位置
      </button>
    </div>

    <div class="cmap-card-body">
      <CampusMapSvg
        :origin-id="currentOriginId"
        :target-id="currentTargetId"
        :route-points="routeInfo ? routeInfo.points : []"
        :compact="true"
        @select-place="onSelectPlaceInCard"
      />
    </div>

    <div class="cmap-card-foot">
      <p v-if="routeInfo" class="cmap-route-text">{{ routeInfo.summaryText }}</p>
      <p v-else-if="targetPlace" class="cmap-route-text">{{ targetPlace.summary }}</p>
      <div class="cmap-meta-row">
        <span v-if="targetPlace?.hours" class="cmap-hours">开放参考：{{ targetPlace.hours }}</span>
        <span class="cmap-disclaimer">校内平面示意 · 步行距离为路网估算值</span>
      </div>
    </div>

    <Teleport to="body">
      <div v-if="modalOpen" class="cmap-modal-mask" @click.self="modalOpen = false">
        <div class="cmap-modal" role="dialog" aria-modal="true" aria-label="校园平面导览图">
          <div class="cmap-modal-head">
            <div>
              <h3>武汉文理学院（武湖校区）· 校园导览</h3>
              <p>点击图上建筑可设为目的地，支持滚轮缩放与拖拽平移</p>
            </div>
            <button type="button" class="cmap-close-btn" @click="modalOpen = false">关闭 ×</button>
          </div>

          <div class="cmap-modal-toolbar">
            <label>
              <span>起点</span>
              <select v-model="currentOriginId">
                <option value="">（仅查看目的地位置）</option>
                <option v-for="p in CAMPUS_PLACES" :key="p.id" :value="p.id">{{ p.name }}</option>
              </select>
            </label>
            <button
              type="button"
              class="cmap-swap-btn"
              title="互换起终点"
              :disabled="!currentOriginId"
              @click="swapPlaces"
            >⇄</button>
            <label>
              <span>目的地</span>
              <select v-model="currentTargetId">
                <option v-for="p in CAMPUS_PLACES" :key="p.id" :value="p.id">{{ p.name }}</option>
              </select>
            </label>
            <span v-if="routeInfo" class="cmap-badge">
              约 {{ routeInfo.distanceMeters }} 米 · 步行 {{ routeInfo.walkMinutes }} 分钟
            </span>
          </div>

          <div class="cmap-modal-map">
            <CampusMapSvg
              :origin-id="currentOriginId"
              :target-id="currentTargetId"
              :route-points="routeInfo ? routeInfo.points : []"
              :interactive="true"
              @select-place="onSelectPlaceInModal"
            />
          </div>

          <div class="cmap-modal-foot">
            <div v-if="routeInfo" class="cmap-route-text">{{ routeInfo.summaryText }}</div>
            <div v-else-if="targetPlace" class="cmap-route-text">{{ targetPlace.summary }}</div>
            <span v-if="targetPlace?.hours" class="cmap-hours">{{ targetPlace.hours }}</span>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { CAMPUS_PLACES, QUICK_ORIGINS } from '../../data/campusMapData'
import { findShortestPath, getPlaceById } from '../../utils/campusMapRouter'
import CampusMapSvg from './CampusMapSvg.vue'

const props = defineProps({
  originId: { type: String, default: 'east_gate' },
  targetId: { type: String, required: true }
})

const currentOriginId = ref(props.originId)
const currentTargetId = ref(props.targetId)
const modalOpen = ref(false)

watch(() => props.originId, val => { currentOriginId.value = val })
watch(() => props.targetId, val => { currentTargetId.value = val })

const targetPlace = computed(() => getPlaceById(currentTargetId.value))
const activeOrigin = computed(() => (currentOriginId.value ? getPlaceById(currentOriginId.value) : null))

const quickOriginList = computed(() =>
  QUICK_ORIGINS.filter(id => id !== currentTargetId.value)
)

const routeInfo = computed(() => {
  if (!currentOriginId.value || !currentTargetId.value || currentOriginId.value === currentTargetId.value) {
    return null
  }
  return findShortestPath(currentOriginId.value, currentTargetId.value)
})

function placeShortName(id) {
  return getPlaceById(id)?.shortName || id
}

function swapPlaces() {
  if (!currentOriginId.value || !currentTargetId.value) return
  const prevOrigin = currentOriginId.value
  currentOriginId.value = currentTargetId.value
  currentTargetId.value = prevOrigin
}

function onSelectPlaceInCard(place) {
  if (place.id === currentTargetId.value) return
  if (QUICK_ORIGINS.includes(place.id)) {
    currentOriginId.value = place.id
  } else {
    currentTargetId.value = place.id
  }
}

function onSelectPlaceInModal(place) {
  currentTargetId.value = place.id
  if (currentOriginId.value === place.id) currentOriginId.value = ''
}
</script>

<style scoped>
.cmap-card {
  margin: 10px 0 6px;
  border: 1px solid #e4dccb;
  border-radius: 12px;
  background: #faf7f0;
  overflow: hidden;
}

.cmap-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  padding: 9px 12px;
  background: #ffffff;
  border-bottom: 1px solid #ede6d8;
}

.cmap-card-title {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 12.5px;
  color: #6b6357;
}

.cmap-card-title b {
  color: #2f2a23;
  font-weight: 600;
}

.cmap-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #c86d3b;
}

.cmap-card-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.cmap-badge {
  display: inline-flex;
  align-items: center;
  padding: 2px 9px;
  border-radius: 999px;
  background: #e4efe9;
  color: #24584a;
  font-size: 11.5px;
  font-weight: 600;
}

.cmap-expand-btn {
  border: 1px solid #ded5c3;
  background: #ffffff;
  color: #4a443b;
  border-radius: 7px;
  padding: 3px 9px;
  font-size: 11.5px;
  cursor: pointer;
  transition: border-color 0.15s ease, color 0.15s ease;
}

.cmap-expand-btn:hover {
  border-color: #2f6f5e;
  color: #2f6f5e;
}

.cmap-origins {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  padding: 8px 12px;
  border-bottom: 1px solid #ede6d8;
  background: #fcfaf4;
}

.cmap-origins-lbl {
  font-size: 11.5px;
  color: #857b6c;
}

.cmap-chip {
  border: 1px solid #dfd6c5;
  background: #ffffff;
  color: #5c5449;
  border-radius: 999px;
  padding: 2px 9px;
  font-size: 11.5px;
  cursor: pointer;
  transition: all 0.14s ease;
}

.cmap-chip:hover {
  border-color: #2f6f5e;
  color: #2f6f5e;
}

.cmap-chip.on {
  border-color: #2f6f5e;
  background: #2f6f5e;
  color: #ffffff;
}

.cmap-card-body {
  padding: 8px 10px 4px;
  max-width: 620px;
  margin: 0 auto;
  width: 100%;
}

.cmap-card-foot {
  padding: 6px 12px 10px;
}

.cmap-route-text {
  margin: 0 0 4px;
  font-size: 12.5px;
  line-height: 1.55;
  color: #3f3a33;
}

.cmap-meta-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 11px;
  color: #8a8072;
}

.cmap-hours {
  color: #8a4a20;
  font-size: 11.5px;
}

.cmap-modal-mask {
  position: fixed;
  inset: 0;
  z-index: 2000;
  background: rgba(34, 30, 24, 0.52);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 18px;
}

.cmap-modal {
  width: min(1040px, 96vw);
  max-height: 92vh;
  background: #faf7f0;
  border-radius: 14px;
  border: 1px solid #ded5c3;
  box-shadow: 0 18px 46px rgba(28, 24, 18, 0.25);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.cmap-modal-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 16px;
  background: #ffffff;
  border-bottom: 1px solid #e8dfcd;
}

.cmap-modal-head h3 {
  margin: 0;
  font-size: 15px;
  color: #2f2a23;
}

.cmap-modal-head p {
  margin: 2px 0 0;
  font-size: 12px;
  color: #857b6c;
}

.cmap-close-btn {
  border: 1px solid #ded5c3;
  background: #ffffff;
  color: #4a443b;
  border-radius: 8px;
  padding: 5px 12px;
  font-size: 12.5px;
  cursor: pointer;
}

.cmap-close-btn:hover {
  border-color: #c86d3b;
  color: #c86d3b;
}

.cmap-modal-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding: 10px 16px;
  background: #fcfaf4;
  border-bottom: 1px solid #e8dfcd;
}

.cmap-modal-toolbar label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: #6b6357;
}

.cmap-modal-toolbar select {
  padding: 5px 9px;
  border-radius: 7px;
  border: 1px solid #ded5c3;
  background: #ffffff;
  color: #2f2a23;
  font-size: 12.5px;
}

.cmap-swap-btn {
  border: 1px solid #ded5c3;
  background: #ffffff;
  border-radius: 7px;
  padding: 4px 9px;
  cursor: pointer;
  color: #4a443b;
}

.cmap-swap-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.cmap-modal-map {
  padding: 10px 14px;
  overflow: auto;
  flex: 1;
}

.cmap-modal-foot {
  padding: 10px 16px;
  background: #ffffff;
  border-top: 1px solid #e8dfcd;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}
</style>
