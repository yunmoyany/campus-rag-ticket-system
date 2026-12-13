<template>
  <div class="wx-app">
    <aside class="wx-side">
      <div class="wx-brand">
        <img src="/zhixiaoyuan-brand.png" alt="" />
        <b>知校园</b>
      </div>

      <div class="wx-nav">
        <div class="wx-nav-cap">运营概览</div>
        <div
          v-for="m in primaryMenus"
          :key="m.key"
          class="wx-ni"
          :class="{ on: admin.view === m.key }"
          @click="admin.view = m.key"
        >
          <svg viewBox="0 0 16 16" v-html="m.icon"></svg>
          {{ m.label }}
          <span v-if="m.key === 'board' && waitingTotal" class="wx-bdg">{{ waitingTotal }}</span>
        </div>

        <div class="wx-nav-cap">知识与系统</div>
        <div
          v-for="m in secondaryMenus"
          :key="m.key"
          class="wx-ni"
          :class="{ on: admin.view === m.key }"
          @click="admin.view = m.key"
        >
          <svg viewBox="0 0 16 16" v-html="m.icon"></svg>
          {{ m.label }}
        </div>

        <div class="wx-ni-group">
          <div
            class="wx-ni"
            :class="{ on: admin.view === 'docs' && !admin.docSite }"
            @click="onDocsNavClick"
          >
            <svg viewBox="0 0 16 16"><path d="M4 2.5h5l3 3v8H4z"/><path d="M9 2.5v3h3"/></svg>
            资料管理
            <span class="wx-ni-arrow" :class="{ open: docsExpanded }" @click.stop="docsExpanded = !docsExpanded">
              <svg viewBox="0 0 12 12"><path d="M4.5 3l3 3-3 3" /></svg>
            </span>
          </div>
          <div v-if="docsExpanded" class="wx-subnav">
            <div
              class="wx-subni"
              :class="{ on: admin.view === 'docs' && !admin.docSite }"
              @click="selectDocSite('')"
            >
              <span>全部资料</span>
              <small v-if="admin.docTotal">{{ admin.docTotal }}</small>
            </div>
            <div v-for="grp in siteGroups" :key="grp.key" class="wx-subfold">
              <div class="wx-subgrp-btn" @click="toggleGroup(grp.key)">
                <span class="wx-subgrp-arrow">{{ groupOpen[grp.key] ? '▾' : '▸' }}</span>
                <span class="wx-subgrp-name">{{ grp.label }}</span>
                <small>{{ grp.total }}</small>
              </div>
              <div v-if="groupOpen[grp.key]" class="wx-sublist">
                <div
                  v-for="s in grp.items"
                  :key="s.key"
                  class="wx-subni"
                  :class="{ on: admin.view === 'docs' && admin.docSite === s.key }"
                  @click="selectDocSite(s.key)"
                >
                  <span>{{ s.label }}</span>
                  <small>{{ s.count }}</small>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div class="wx-acct" @click.stop="acctOpen = !acctOpen">
        <span class="wx-av">
          <svg width="15" height="15" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4">
            <circle cx="8" cy="6" r="2.4" /><path d="M3.5 13c0-2.2 2-3.6 4.5-3.6s4.5 1.4 4.5 3.6" />
          </svg>
        </span>
        <div>
          <div class="n">{{ auth.user?.realName || '管理员' }}</div>
          <div class="r">管理工作空间</div>
        </div>
        <span class="wx-cv">
          <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">
            <path d="M4 6.5l4 4 4-4" />
          </svg>
        </span>
      </div>

      <div v-if="acctOpen" class="wx-menu" @click.stop>
        <div class="wx-mi" @click="goStudent">切到学生视图</div>
        <div class="wx-mi sep" @click="doLogout">退出登录</div>
      </div>
    </aside>

    <main class="wx-main">
      <div class="wx-top2">
        <span class="crumb">知校园 <i>/</i> <b>{{ title }}</b></span>
        <span class="role">管理员视图</span>
      </div>

      <StatsPanel v-if="admin.view === 'stats'" />
      <TicketBoard v-else-if="admin.view === 'board'" />

      <DocsPanel v-else-if="admin.view === 'docs'" />
      <CategoriesPanel v-else-if="admin.view === 'categories'" />
      <EvalPanel v-else-if="admin.view === 'retrieval'" />
      <AccountsPanel v-else-if="admin.view === 'accounts'" />
      <ProvidersPanel v-else-if="admin.view === 'providers'" />
    </main>

    <Teleport to="body">
      <div class="wx-toasts">
        <div v-for="t in admin.toasts" :key="t.id" class="wx-toast">{{ t.text }}</div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { auth, logout } from '../auth'
import StatsPanel from '../components/admin/StatsPanel.vue'
import TicketBoard from '../components/admin/TicketBoard.vue'
import DocsPanel from '../components/admin/DocsPanel.vue'
import CategoriesPanel from '../components/admin/CategoriesPanel.vue'
import EvalPanel from '../components/admin/EvalPanel.vue'
import AccountsPanel from '../components/admin/AccountsPanel.vue'
import ProvidersPanel from '../components/admin/ProvidersPanel.vue'
import { admin, waitingTotal, loadStats, loadBoard, loadDocSites } from '../composables/useAdmin'
import '../styles/workspace.css'
import '../styles/admin.css'

const router = useRouter()
const acctOpen = ref(false)
const docsExpanded = ref(false)
const groupOpen = ref({ dept: true, college: true, other: false })

const GROUP_META = [
  { rank: 0, key: 'dept', label: '职能部门' },
  { rank: 1, key: 'college', label: '各学院' },
  { rank: 2, key: 'other', label: '其他' }
]
const siteGroups = computed(() =>
  GROUP_META.map(g => {
    const items = admin.docSites.filter(s => s.rank === g.rank)
    const total = items.reduce((sum, s) => sum + s.count, 0)
    return { ...g, items, total }
  }).filter(g => g.items.length > 0)
)
function toggleGroup(key) {
  groupOpen.value = { ...groupOpen.value, [key]: !groupOpen.value[key] }
}

const primaryMenus = [
  { key: 'stats', label: '数据统计', icon: '<path d="M3 13V8M8 13V3M13 13v-6"/>' },
  { key: 'board', label: '工单工作台', icon: '<rect x="2.5" y="3" width="11" height="10" rx="1.5"/><path d="M5 6.5h6M5 9.5h4"/>' }
]
const secondaryMenus = [
  { key: 'providers', label: '模型供应商', icon: '<path d="M6 2.5v3M10 2.5v3M4 5.5h8v2.2a4 4 0 0 1-8 0zM8 11.7V14"/>' },
  { key: 'retrieval', label: '检索评估', icon: '<circle cx="7" cy="7" r="4"/><path d="M10 10l3 3"/>' },
  { key: 'accounts', label: '账号管理', icon: '<circle cx="8" cy="6" r="2.4"/><path d="M3.5 13c0-2.2 2-3.6 4.5-3.6s4.5 1.4 4.5 3.6"/>' },
  { key: 'categories', label: '分类管理', icon: '<path d="M2.5 4.5h4l1.2 1.6h5.8v6.4h-11z"/>' }
]

const TITLES = { stats: '数据统计', board: '工单工作台', docs: '资料管理', categories: '分类管理', retrieval: '检索评估', accounts: '账号管理', providers: '模型供应商' }
const title = computed(() => TITLES[admin.view] || '工作台')

onMounted(() => {
  loadStats(7)
  loadBoard()
  loadDocSites()
  const params = new URLSearchParams(location.search)
  const v = params.get('view')
  if (v && TITLES[v]) {
    admin.view = v
    if (v === 'docs') docsExpanded.value = true
    if (v === 'providers' && params.get('action') === 'add') {
      admin.providerOpenAdd = true
    }
  }
})

function onDocsNavClick() {
  admin.view = 'docs'
  admin.docSite = ''
  docsExpanded.value = !docsExpanded.value
}

function selectDocSite(key) {
  admin.view = 'docs'
  admin.docSite = key
  docsExpanded.value = true
}

function goStudent() {
  acctOpen.value = false
  router.push('/workspace')
}

async function doLogout() {
  acctOpen.value = false
  try {
    await logout()
    router.replace('/login')
  } catch {
    /* 忽略登出失败，保持在当前页 */
  }
}
</script>

<style scoped>
.wx-nav-cap{font-size:10.5px;color:#9C958B;padding:10px 10px 4px;letter-spacing:.4px;font-weight:500}
.wx-nav-cap:first-child{padding-top:2px}
.wx-ni-group{display:flex;flex-direction:column}
.wx-ni-arrow{margin-left:auto;width:20px;height:20px;display:inline-flex;align-items:center;justify-content:center;border-radius:5px;color:#9A948A;transition:background .12s,transform .18s}
.wx-ni-arrow svg{width:12px;height:12px;stroke:currentColor;fill:none;stroke-width:1.6;stroke-linecap:round;stroke-linejoin:round;opacity:1}
.wx-ni-arrow.open{transform:rotate(90deg);color:#8A4A20}
.wx-ni-arrow:hover{background:rgba(0,0,0,.05);color:#3F3A33}
.wx-subnav{display:flex;flex-direction:column;gap:2px;margin:2px 0 4px 12px;padding-left:6px;border-left:1px dashed #DFDAD0}
.wx-nav{overflow-y:auto;scrollbar-width:none;-ms-overflow-style:none}
.wx-nav::-webkit-scrollbar{display:none}
.wx-subni{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:5px 8px;border-radius:6px;font-size:12px;color:#575148;cursor:pointer;transition:background .15s,color .15s}
.wx-subni:hover{background:rgba(0,0,0,.04);color:#2F2B26}
.wx-subni.on{background:#F6ECE4;color:#8A4A20;font-weight:600}
.wx-subni span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.wx-subni small{flex:0 0 auto;font-size:10.5px;color:#9A948A;font-variant-numeric:tabular-nums}
.wx-subni.on small{color:#A85828}
.wx-subfold{display:flex;flex-direction:column;gap:1px;margin-top:2px}
.wx-subgrp-btn{display:flex;align-items:center;gap:5px;padding:5px 8px;border-radius:6px;font-size:11.5px;font-weight:600;color:#6E6961;cursor:pointer;user-select:none;transition:background .15s,color .15s}
.wx-subgrp-btn:hover{background:rgba(0,0,0,.04);color:#2F2B26}
.wx-subgrp-arrow{width:10px;font-size:10px;color:#9A948A;text-align:center}
.wx-subgrp-name{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.wx-subgrp-btn small{font-size:10.5px;font-weight:400;color:#9A948A;font-variant-numeric:tabular-nums}
.wx-sublist{display:flex;flex-direction:column;gap:2px;margin:1px 0 3px 8px;padding-left:6px;border-left:1px dashed #E5E0D6}
</style>
