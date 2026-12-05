<template>
  <div
    ref="rootRef"
    class="cps-wrap"
    :class="[`is-${role}`, { 'is-open': isOpen }]"
    @keydown="onKeydown"
  >
    <button
      ref="triggerRef"
      type="button"
      class="cps-trigger"
      :aria-expanded="isOpen"
      aria-haspopup="listbox"
      @click="toggleOpen"
    >
      <span class="cps-role-dot"></span>
      <span class="cps-role-label">{{ label }}</span>
      <span class="cps-sep"></span>
      <span
        class="cps-value"
        :class="{ 'is-empty': !selectedPlace }"
        :title="selectedPlace ? selectedPlace.name : emptyLabel"
      >
        {{ selectedPlace ? selectedPlace.name : emptyLabel }}
      </span>
      <span
        v-if="allowEmpty && modelValue"
        role="button"
        tabindex="-1"
        class="cps-clear"
        title="清除起点（仅定位目的地）"
        aria-label="清除起点"
        @click.stop="clearValue"
      >
        <svg viewBox="0 0 16 16" width="12" height="12" aria-hidden="true">
          <path
            d="M4.5 4.5l7 7m0-7l-7 7"
            fill="none"
            stroke="currentColor"
            stroke-width="1.6"
            stroke-linecap="round"
          />
        </svg>
      </span>
      <svg class="cps-arrow" viewBox="0 0 16 16" width="13" height="13" aria-hidden="true">
        <path
          d="M4 6l4 4 4-4"
          fill="none"
          stroke="currentColor"
          stroke-width="1.6"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
      </svg>
    </button>

    <Transition name="cps-pop">
      <div
        v-if="isOpen"
        class="cps-popover"
        :class="{ 'align-right': alignRight }"
        role="listbox"
      >
        <div class="cps-search-box">
          <svg class="cps-search-ico" viewBox="0 0 16 16" width="14" height="14" aria-hidden="true">
            <circle cx="7" cy="7" r="4.5" fill="none" stroke="currentColor" stroke-width="1.5" />
            <path d="M10.5 10.5L13.5 13.5" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" />
          </svg>
          <input
            ref="searchInputRef"
            v-model="query"
            type="text"
            class="cps-search-input"
            placeholder="搜索建筑、编号或别名..."
            @keydown.stop="onSearchKeydown"
          />
          <button
            v-if="query"
            type="button"
            class="cps-search-clear"
            title="清空搜索"
            aria-label="清空搜索"
            @click="query = ''; searchInputRef?.focus()"
          >
            <svg viewBox="0 0 16 16" width="12" height="12" aria-hidden="true">
              <path
                d="M4.5 4.5l7 7m0-7l-7 7"
                fill="none"
                stroke="currentColor"
                stroke-width="1.6"
                stroke-linecap="round"
              />
            </svg>
          </button>
        </div>

        <div ref="listRef" class="cps-list">
          <div
            v-if="showEmptyOption"
            :ref="el => setOptionRef('', el)"
            class="cps-option cps-empty-opt"
            :class="{
              'is-selected': !modelValue,
              'is-highlighted': highlightedId === ''
            }"
            role="option"
            :aria-selected="!modelValue"
            @mouseenter="highlightedId = ''"
            @click="selectValue('')"
          >
            <span class="cps-empty-ico">
              <svg viewBox="0 0 16 16" width="13" height="13" aria-hidden="true">
                <circle cx="8" cy="8" r="5" fill="none" stroke="currentColor" stroke-width="1.5" />
                <circle cx="8" cy="8" r="1.6" fill="currentColor" />
              </svg>
            </span>
            <span class="cps-opt-main">
              <span class="cps-opt-name">{{ emptyLabel }}</span>
              <span class="cps-opt-sub">不规划路线，仅定位</span>
            </span>
            <svg v-if="!modelValue" class="cps-check" viewBox="0 0 16 16" width="14" height="14" aria-hidden="true">
              <path
                d="M3.5 8.5l3 3 6-6.5"
                fill="none"
                stroke="currentColor"
                stroke-width="1.8"
                stroke-linecap="round"
                stroke-linejoin="round"
              />
            </svg>
          </div>

          <div v-for="group in groupedOptions" :key="group.key" class="cps-group">
            <div class="cps-group-head">
              <i class="cps-group-dot" :style="{ background: group.meta.color }"></i>
              <span>{{ group.meta.label }}</span>
              <span class="cps-group-count">{{ group.items.length }}</span>
            </div>

            <div
              v-for="p in group.items"
              :key="p.id"
              :ref="el => setOptionRef(p.id, el)"
              class="cps-option"
              :class="{
                'is-selected': p.id === modelValue,
                'is-highlighted': p.id === highlightedId
              }"
              role="option"
              :aria-selected="p.id === modelValue"
              :title="p.name"
              @mouseenter="highlightedId = p.id"
              @click="selectValue(p.id)"
            >
              <span
                class="cps-num-badge"
                :style="{ background: group.meta.fill, color: group.meta.color, borderColor: group.meta.stroke }"
              >
                {{ p.num || '•' }}
              </span>
              <span class="cps-opt-name">{{ p.name }}</span>
              <span
                v-if="p.id === otherSelectedId && p.id !== modelValue"
                class="cps-other-tag"
                :class="role === 'origin' ? 'is-dest' : 'is-orig'"
              >
                {{ role === 'origin' ? '终' : '起' }}
              </span>
              <svg v-if="p.id === modelValue" class="cps-check" viewBox="0 0 16 16" width="14" height="14" aria-hidden="true">
                <path
                  d="M3.5 8.5l3 3 6-6.5"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                />
              </svg>
            </div>
          </div>

          <div v-if="!flatOptionIds.length" class="cps-no-result">
            没有找到匹配的校园地点
          </div>
        </div>
      </div>
    </Transition>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'

const props = defineProps({
  modelValue: { type: String, default: '' },
  places: { type: Array, required: true },
  categories: { type: Object, required: true },
  role: { type: String, default: 'origin' },
  label: { type: String, required: true },
  allowEmpty: { type: Boolean, default: false },
  emptyLabel: { type: String, default: '仅定位目的地' },
  otherSelectedId: { type: String, default: '' }
})

const emit = defineEmits(['update:modelValue'])

const isOpen = ref(false)
const query = ref('')
const highlightedId = ref(null)
const alignRight = ref(false)

const rootRef = ref(null)
const triggerRef = ref(null)
const searchInputRef = ref(null)
const listRef = ref(null)
const optionRefs = new Map()

function setOptionRef(id, el) {
  if (el) optionRefs.set(id, el)
  else optionRefs.delete(id)
}

const selectedPlace = computed(() => {
  if (!props.modelValue) return null
  return props.places.find(p => p.id === props.modelValue) || null
})

const normalizedQuery = computed(() => query.value.trim().toLowerCase())

const showEmptyOption = computed(() => {
  if (!props.allowEmpty) return false
  if (!normalizedQuery.value) return true
  return (
    props.emptyLabel.toLowerCase().includes(normalizedQuery.value) ||
    '不规划路线'.includes(normalizedQuery.value)
  )
})

const groupedOptions = computed(() => {
  const kw = normalizedQuery.value
  const catKeys = Object.keys(props.categories)
  const groups = []

  for (const key of catKeys) {
    const meta = props.categories[key]
    const catLabelMatch = kw && meta.label.toLowerCase().includes(kw)
    const items = props.places.filter(p => {
      if (p.category !== key) return false
      if (!kw || catLabelMatch) return true
      return (
        p.name.toLowerCase().includes(kw) ||
        (p.shortName && p.shortName.toLowerCase().includes(kw)) ||
        (p.num && String(p.num).toLowerCase().includes(kw)) ||
        (p.aliases || []).some(a => a.toLowerCase().includes(kw))
      )
    })
    if (items.length) {
      groups.push({ key, meta, items })
    }
  }
  return groups
})

const flatOptionIds = computed(() => {
  const ids = []
  if (showEmptyOption.value) ids.push('')
  for (const g of groupedOptions.value) {
    for (const p of g.items) ids.push(p.id)
  }
  return ids
})

function updatePopoverAlign() {
  const el = rootRef.value
  if (!el) return
  const rect = el.getBoundingClientRect()
  const popoverWidth = 300
  alignRight.value = rect.left + popoverWidth > window.innerWidth - 16 && rect.right >= popoverWidth
}

function openPopover() {
  if (isOpen.value) return
  updatePopoverAlign()
  isOpen.value = true
  query.value = ''
  highlightedId.value = flatOptionIds.value.includes(props.modelValue)
    ? props.modelValue
    : (flatOptionIds.value[0] ?? null)
  nextTick(() => {
    searchInputRef.value?.focus()
    scrollHighlightedIntoView()
  })
}

function closePopover(restoreFocus = false) {
  if (!isOpen.value) return
  isOpen.value = false
  if (restoreFocus) {
    nextTick(() => triggerRef.value?.focus())
  }
}

function toggleOpen() {
  if (isOpen.value) closePopover()
  else openPopover()
}

function selectValue(val) {
  emit('update:modelValue', val)
  closePopover(true)
}

function clearValue() {
  emit('update:modelValue', '')
  if (isOpen.value) {
    highlightedId.value = ''
  }
}

function scrollHighlightedIntoView() {
  if (highlightedId.value === null) return
  const el = optionRefs.get(highlightedId.value)
  if (el && typeof el.scrollIntoView === 'function') {
    el.scrollIntoView({ block: 'nearest' })
  }
}

function moveHighlight(step) {
  const ids = flatOptionIds.value
  if (!ids.length) return
  const curIdx = ids.indexOf(highlightedId.value)
  let nextIdx = 0
  if (curIdx === -1) {
    nextIdx = step > 0 ? 0 : ids.length - 1
  } else {
    nextIdx = (curIdx + step + ids.length) % ids.length
  }
  highlightedId.value = ids[nextIdx]
  nextTick(scrollHighlightedIntoView)
}

function onKeydown(e) {
  if (!isOpen.value) {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp' || e.key === 'Enter' || e.key === ' ') {
      e.preventDefault()
      openPopover()
    }
    return
  }
  if (e.key === 'Escape') {
    e.preventDefault()
    closePopover(true)
  } else if (e.key === 'ArrowDown') {
    e.preventDefault()
    moveHighlight(1)
  } else if (e.key === 'ArrowUp') {
    e.preventDefault()
    moveHighlight(-1)
  } else if (e.key === 'Enter') {
    e.preventDefault()
    if (highlightedId.value !== null && flatOptionIds.value.includes(highlightedId.value)) {
      selectValue(highlightedId.value)
    }
  }
}

function onSearchKeydown(e) {
  if (e.key === 'Escape') {
    e.preventDefault()
    closePopover(true)
  } else if (e.key === 'ArrowDown') {
    e.preventDefault()
    moveHighlight(1)
  } else if (e.key === 'ArrowUp') {
    e.preventDefault()
    moveHighlight(-1)
  } else if (e.key === 'Enter') {
    e.preventDefault()
    if (highlightedId.value !== null && flatOptionIds.value.includes(highlightedId.value)) {
      selectValue(highlightedId.value)
    } else if (flatOptionIds.value.length) {
      selectValue(flatOptionIds.value[0])
    }
  }
}

watch(flatOptionIds, ids => {
  if (!ids.length) {
    highlightedId.value = null
  } else if (!ids.includes(highlightedId.value)) {
    highlightedId.value = ids[0]
  }
})

function onDocumentPointerDown(e) {
  if (!isOpen.value) return
  if (rootRef.value && !rootRef.value.contains(e.target)) {
    closePopover(false)
  }
}

onMounted(() => {
  document.addEventListener('pointerdown', onDocumentPointerDown)
})

onUnmounted(() => {
  document.removeEventListener('pointerdown', onDocumentPointerDown)
})
</script>

<style scoped>
.cps-wrap {
  position: relative;
  display: inline-flex;
  --cps-accent: #2f6f5e;
  --cps-accent-soft: rgba(47, 111, 94, 0.14);
  --cps-accent-bg: #eaf3ef;
}

.cps-wrap.is-target {
  --cps-accent: #c86d3b;
  --cps-accent-soft: rgba(200, 109, 59, 0.16);
  --cps-accent-bg: #fdf1ea;
}

.cps-trigger {
  width: 212px;
  max-width: 100%;
  height: 32px;
  padding: 0 8px 0 10px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border-radius: 9px;
  border: 1px solid #ded5c3;
  background: #faf7f0;
  color: #2f2a23;
  font-size: 12.5px;
  cursor: pointer;
  transition: border-color 0.15s ease, box-shadow 0.15s ease, background 0.15s ease;
  text-align: left;
  outline: none;
}

.cps-trigger:hover {
  border-color: #cfc3ad;
  background: #fdfbf7;
}

.cps-wrap.is-open .cps-trigger,
.cps-trigger:focus-visible {
  border-color: var(--cps-accent);
  background: #ffffff;
  box-shadow: 0 0 0 3px var(--cps-accent-soft);
}

.cps-role-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--cps-accent);
  flex-shrink: 0;
}

.cps-role-label {
  font-size: 11.5px;
  font-weight: 600;
  color: #6b6357;
  flex-shrink: 0;
}

.cps-sep {
  width: 1px;
  height: 12px;
  background: #e1d8c8;
  flex-shrink: 0;
}

.cps-value {
  flex: 1;
  min-width: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: #2f2a23;
  font-weight: 500;
}

.cps-value.is-empty {
  color: #8a8072;
  font-weight: 400;
}

.cps-clear {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #8a8072;
  flex-shrink: 0;
  transition: background 0.14s ease, color 0.14s ease;
}

.cps-clear:hover {
  background: #ebe3d3;
  color: #2f2a23;
}

.cps-arrow {
  color: #7c7366;
  flex-shrink: 0;
  transition: transform 0.18s ease;
}

.cps-wrap.is-open .cps-arrow {
  transform: rotate(180deg);
  color: var(--cps-accent);
}

.cps-popover {
  position: absolute;
  top: calc(100% + 6px);
  left: 0;
  z-index: 60;
  width: 300px;
  max-width: calc(100vw - 32px);
  background: #ffffff;
  border: 1px solid #e2d8c5;
  border-radius: 12px;
  box-shadow: 0 12px 30px rgba(47, 42, 35, 0.13), 0 2px 6px rgba(47, 42, 35, 0.05);
  overflow: hidden;
}

.cps-popover.align-right {
  left: auto;
  right: 0;
}

.cps-pop-enter-active,
.cps-pop-leave-active {
  transition: opacity 0.14s ease, transform 0.14s ease;
}

.cps-pop-enter-from,
.cps-pop-leave-to {
  opacity: 0;
  transform: translateY(-4px);
}

.cps-search-box {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 10px;
  border-bottom: 1px solid #efe8da;
  background: #fcfaf5;
}

.cps-search-ico {
  color: #8a8072;
  flex-shrink: 0;
}

.cps-search-input {
  flex: 1;
  min-width: 0;
  border: none;
  background: transparent;
  font-size: 12.5px;
  color: #2f2a23;
  outline: none;
}

.cps-search-input::placeholder {
  color: #9c9283;
}

.cps-search-clear {
  border: none;
  background: transparent;
  padding: 2px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #8a8072;
  cursor: pointer;
}

.cps-search-clear:hover {
  background: #ebe3d3;
  color: #2f2a23;
}

.cps-list {
  max-height: 300px;
  overflow-y: auto;
  padding: 6px;
}

.cps-list::-webkit-scrollbar {
  width: 6px;
}

.cps-list::-webkit-scrollbar-track {
  background: transparent;
}

.cps-list::-webkit-scrollbar-thumb {
  background: #ded4c1;
  border-radius: 999px;
}

.cps-list::-webkit-scrollbar-thumb:hover {
  background: #c8bca6;
}

.cps-empty-opt {
  padding-bottom: 7px;
  margin-bottom: 6px;
  border-bottom: 1px solid #efe8da;
  border-radius: 8px;
}

.cps-empty-ico {
  width: 22px;
  height: 22px;
  border-radius: 6px;
  background: #f3eee4;
  color: #6b6357;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.cps-opt-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.cps-opt-sub {
  font-size: 10.5px;
  color: #8a8072;
  line-height: 1.25;
}

.cps-group + .cps-group {
  margin-top: 6px;
}

.cps-group-head {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 4px 8px 3px;
  font-size: 11px;
  font-weight: 600;
  color: #8a8072;
}

.cps-group-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  display: block;
}

.cps-group-count {
  margin-left: auto;
  font-weight: 500;
  font-size: 10.5px;
  color: #a3998b;
}

.cps-option {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.12s ease;
}

.cps-option.is-highlighted {
  background: #f5efe3;
}

.cps-option.is-selected {
  background: var(--cps-accent-bg);
}

.cps-option.is-selected .cps-opt-name {
  color: var(--cps-accent);
  font-weight: 600;
}

.cps-num-badge {
  min-width: 22px;
  height: 20px;
  padding: 0 5px;
  border-radius: 6px;
  border: 1px solid transparent;
  font-size: 10.5px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.cps-opt-name {
  flex: 1;
  min-width: 0;
  font-size: 12.5px;
  color: #2f2a23;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.cps-other-tag {
  font-size: 10px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 999px;
  color: #ffffff;
  flex-shrink: 0;
}

.cps-other-tag.is-dest {
  background: #c86d3b;
}

.cps-other-tag.is-orig {
  background: #2f6f5e;
}

.cps-check {
  color: var(--cps-accent);
  flex-shrink: 0;
}

.cps-no-result {
  padding: 20px 10px;
  text-align: center;
  font-size: 12px;
  color: #8a8072;
}

@media (max-width: 640px) {
  .cps-wrap {
    width: 100%;
  }
  .cps-trigger {
    width: 100%;
  }
}
</style>
