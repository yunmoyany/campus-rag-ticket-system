<template>
  <div class="cmp-panel">
    <div class="cmp-bar">
      <div class="cmp-route-inputs">
        <CampusPlaceSelect
          v-model="originId"
          role="origin"
          label="起点"
          :allow-empty="false"
          :other-selected-id="targetId"
          :places="CAMPUS_PLACES"
          :categories="PLACE_CATEGORIES"
        />
        <button type="button" class="cmp-swap" title="互换" :disabled="!originId" @click="swap">⇄</button>
        <CampusPlaceSelect
          v-model="targetId"
          role="target"
          label="目的地"
          :allow-empty="false"
          :other-selected-id="originId"
          :places="CAMPUS_PLACES"
          :categories="PLACE_CATEGORIES"
        />
        <button type="button" class="cmp-quick-lib" @click="goToLibrary">一键去图书馆</button>
        <button type="button" class="cmp-toggle-side" @click="sideCollapsed = !sideCollapsed">
          {{ sideCollapsed ? '展开列表 ▸' : '收起列表 ◂' }}
        </button>
      </div>

      <div class="cmp-cats">
        <button
          type="button"
          class="cmp-cat"
          :class="{ on: activeCategory === 'all' }"
          @click="activeCategory = 'all'"
        >全部</button>
        <button
          v-for="(meta, key) in PLACE_CATEGORIES"
          :key="key"
          type="button"
          class="cmp-cat"
          :class="{ on: activeCategory === key }"
          @click="activeCategory = key"
        >
          <i :style="{ background: meta.color }"></i>{{ meta.label }}
        </button>
      </div>
    </div>

    <div class="cmp-body" :class="{ 'is-collapsed': sideCollapsed }">
      <aside v-show="!sideCollapsed" class="cmp-side">
        <input
          v-model="keyword"
          type="search"
          class="cmp-search"
          placeholder="搜索建筑，如 图书馆 / 2号楼 / 东门"
        />
        <div class="cmp-list">
          <div
            v-for="p in filteredPlaces"
            :key="p.id"
            class="cmp-item"
            :class="{ 'is-target': p.id === targetId, 'is-origin': p.id === originId }"
            @click="pickPlace(p)"
          >
            <span class="cmp-dot" :style="{ background: catColor(p.category) }"></span>
            <div class="cmp-item-txt">
              <b>{{ p.name }}</b>
              <small v-if="p.hours">{{ p.hours }}</small>
            </div>
            <span v-if="p.id === targetId" class="cmp-tag dest">终</span>
            <span v-else-if="p.id === originId" class="cmp-tag orig">起</span>
          </div>
          <div v-if="!filteredPlaces.length" class="cmp-empty">没有找到匹配的校园地点</div>
        </div>
      </aside>

      <div class="cmp-stage">
        <button
          type="button"
          class="cmp-edge-toggle"
          :title="sideCollapsed ? '展开建筑列表' : '收起建筑列表'"
          :aria-label="sideCollapsed ? '展开建筑列表' : '收起建筑列表'"
          @click="sideCollapsed = !sideCollapsed"
        >
          {{ sideCollapsed ? '›' : '‹' }}
        </button>
        <CampusMapSvg
          :origin-id="originId"
          :target-id="targetId"
          :route-points="routeInfo ? routeInfo.points : []"
          :active-category="activeCategory"
          :interactive="true"
          :fill-height="true"
          @select-place="pickPlace"
        />

        <div class="cmp-summary">
          <div class="cmp-summary-head">
            <b v-if="routeInfo">{{ routeInfo.origin.shortName }} → {{ routeInfo.target.shortName }}</b>
            <b v-else-if="targetPlace">{{ targetPlace.name }}</b>
            <span v-if="routeInfo" class="cmp-badge">
              约 {{ routeInfo.distanceMeters }} 米 · 步行约 {{ routeInfo.walkMinutes }} 分钟
            </span>
          </div>
          <p v-if="routeInfo">{{ routeInfo.summaryText }}</p>
          <p v-else-if="targetPlace">{{ targetPlace.summary }}</p>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { CAMPUS_PLACES, PLACE_CATEGORIES } from '../../data/campusMapData'
import { findShortestPath, getPlaceById } from '../../utils/campusMapRouter'
import CampusMapSvg from './CampusMapSvg.vue'
import CampusPlaceSelect from './CampusPlaceSelect.vue'

const originId = ref('east_gate')
const targetId = ref('library')
const activeCategory = ref('all')
const keyword = ref('')
const sideCollapsed = ref(false)

const targetPlace = computed(() => getPlaceById(targetId.value))

const routeInfo = computed(() => {
  if (!originId.value || !targetId.value || originId.value === targetId.value) return null
  return findShortestPath(originId.value, targetId.value)
})

const filteredPlaces = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return CAMPUS_PLACES.filter(p => {
    if (activeCategory.value !== 'all' && p.category !== activeCategory.value) return false
    if (!kw) return true
    return (
      p.name.toLowerCase().includes(kw) ||
      p.shortName.toLowerCase().includes(kw) ||
      (p.aliases || []).some(a => a.toLowerCase().includes(kw))
    )
  })
})

function catColor(cat) {
  return (PLACE_CATEGORIES[cat] || PLACE_CATEGORIES.service).color
}

function swap() {
  if (!originId.value || !targetId.value) return
  const tmp = originId.value
  originId.value = targetId.value
  targetId.value = tmp
}

function goToLibrary() {
  if (originId.value === 'library' || !originId.value) originId.value = 'east_gate'
  targetId.value = 'library'
}

function pickPlace(place) {
  const prevTarget = targetId.value
  targetId.value = place.id
  if (originId.value === place.id) {
    originId.value = (prevTarget && prevTarget !== place.id)
      ? prevTarget
      : (place.id === 'east_gate' ? 'library' : 'east_gate')
  }
}
</script>

<style scoped>
.cmp-panel {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding: 12px 20px 16px;
  gap: 10px;
}

.cmp-bar {
  position: relative;
  z-index: 20;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 12px;
  background: #ffffff;
  border: 1px solid #e8dfcd;
  border-radius: 12px;
}

.cmp-route-inputs {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.cmp-swap {
  height: 32px;
  border: 1px solid #ded5c3;
  background: #ffffff;
  border-radius: 8px;
  padding: 0 9px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.cmp-swap:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.cmp-quick-lib {
  border: 1px solid #dda182;
  background: #fff5ee;
  color: #b85023;
  border-radius: 8px;
  padding: 5px 11px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.cmp-quick-lib:hover {
  background: #fbe7da;
}

.cmp-toggle-side {
  border: 1px solid #ded5c3;
  background: #ffffff;
  color: #5c5449;
  border-radius: 8px;
  padding: 5px 10px;
  font-size: 12px;
  cursor: pointer;
  transition: all 0.14s ease;
}

.cmp-toggle-side:hover {
  border-color: #2f6f5e;
  color: #2f6f5e;
}

.cmp-cats {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.cmp-cat {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  border: 1px solid #e2dac9;
  background: #faf7f0;
  color: #635b4f;
  border-radius: 999px;
  padding: 3px 10px;
  font-size: 11.5px;
  cursor: pointer;
}

.cmp-cat i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  display: block;
}

.cmp-cat.on {
  border-color: #2f6f5e;
  background: #2f6f5e;
  color: #ffffff;
}

.cmp-cat.on i {
  background: #ffffff !important;
}

.cmp-body {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 248px 1fr;
  gap: 12px;
}

.cmp-body.is-collapsed {
  grid-template-columns: 1fr;
}

.cmp-side {
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: #ffffff;
  border: 1px solid #e8dfcd;
  border-radius: 12px;
  padding: 10px;
  gap: 8px;
}

.cmp-search {
  width: 100%;
  padding: 7px 10px;
  border: 1px solid #dfd6c5;
  border-radius: 8px;
  background: #faf7f0;
  font-size: 12.5px;
  outline: none;
}

.cmp-search:focus {
  border-color: #2f6f5e;
}

.cmp-list {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.cmp-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 7px 8px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.14s ease;
}

.cmp-item:hover {
  background: #f5efe3;
}

.cmp-item.is-target {
  background: #fcebe2;
}

.cmp-item.is-origin {
  background: #e6f2ed;
}

.cmp-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
}

.cmp-item-txt {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.cmp-item-txt b {
  font-size: 12.5px;
  font-weight: 500;
  color: #2f2a23;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cmp-item-txt small {
  font-size: 10.5px;
  color: #8a8072;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cmp-tag {
  font-size: 10px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 999px;
  color: #ffffff;
}

.cmp-tag.dest {
  background: #c86d3b;
}

.cmp-tag.orig {
  background: #2f6f5e;
}

.cmp-empty {
  padding: 16px 8px;
  text-align: center;
  font-size: 12px;
  color: #8a8072;
}

.cmp-stage {
  position: relative;
  display: flex;
  flex-direction: column;
  min-height: 0;
  gap: 10px;
  overflow: hidden;
}

.cmp-edge-toggle {
  position: absolute;
  left: 0;
  top: 42%;
  transform: translateY(-50%);
  z-index: 8;
  width: 18px;
  height: 48px;
  padding: 0;
  border: 1px solid #dfd6c3;
  border-left: none;
  border-radius: 0 8px 8px 0;
  background: rgba(255, 255, 255, 0.94);
  color: #5c5449;
  font-size: 16px;
  line-height: 1;
  cursor: pointer;
  box-shadow: 2px 2px 8px rgba(63, 58, 51, 0.08);
  transition: all 0.15s ease;
}

.cmp-edge-toggle:hover {
  width: 22px;
  color: #2f6f5e;
  border-color: #2f6f5e;
  background: #ffffff;
}

.cmp-summary {
  padding: 10px 14px;
  background: #ffffff;
  border: 1px solid #e8dfcd;
  border-radius: 12px;
}

.cmp-summary-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 4px;
}

.cmp-summary-head b {
  font-size: 13.5px;
  color: #2f2a23;
}

.cmp-badge {
  padding: 2px 9px;
  border-radius: 999px;
  background: #e4efe9;
  color: #24584a;
  font-size: 11.5px;
  font-weight: 600;
}

.cmp-summary p {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.55;
  color: #4f483f;
}

@media (max-width: 900px) {
  .cmp-body {
    grid-template-columns: 1fr;
  }
  .cmp-side {
    max-height: 190px;
  }
}
</style>
