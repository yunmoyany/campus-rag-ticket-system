<template>
  <div class="wx-docs">
    <div class="wx-phead">
      <h2>资料管理</h2>
      <span class="cnt">{{ filtered.length }} / {{ docs.length }} 份</span>
      <input v-model="kw" class="wx-bsrch" placeholder="搜索文件名" />
      <div class="pv-sel" @click.stop>
        <button type="button" class="pv-sel-btn" :class="{ open: openMenu === 'scope' }" title="按可检索状态筛选" @click="toggleMenu('scope')">
          <span>{{ scopeLabel }}</span>
          <svg viewBox="0 0 12 12"><path d="M3 4.5l3 3 3-3" /></svg>
        </button>
        <div v-if="openMenu === 'scope'" class="pv-sel-pop">
          <button
            v-for="opt in SCOPE_OPTIONS"
            :key="opt.value"
            type="button"
            class="pv-sel-opt"
            :class="{ on: scope === opt.value }"
            @click="scope = opt.value; openMenu = ''"
          >
            <span>{{ opt.label }}</span>
            <span v-if="scope === opt.value" class="pv-sel-chk">✓</span>
          </button>
        </div>
      </div>
      <div class="pv-sel" @click.stop>
        <button type="button" class="pv-sel-btn" :class="{ open: openMenu === 'level' }" title="上传资料的数据分级" @click="toggleMenu('level')">
          <span>{{ uploadLevelLabel }}</span>
          <svg viewBox="0 0 12 12"><path d="M3 4.5l3 3 3-3" /></svg>
        </button>
        <div v-if="openMenu === 'level'" class="pv-sel-pop">
          <button
            v-for="opt in LEVEL_OPTIONS"
            :key="opt.value"
            type="button"
            class="pv-sel-opt"
            :class="{ on: uploadLevel === opt.value }"
            @click="uploadLevel = opt.value; openMenu = ''"
          >
            <span>{{ opt.label }}</span>
            <span v-if="uploadLevel === opt.value" class="pv-sel-chk">✓</span>
          </button>
        </div>
      </div>
      <label class="wx-btn p upload">
        上传资料
        <input type="file" accept=".txt,.md,.pdf,.doc,.docx" hidden @change="onUpload" />
      </label>
    </div>

    <div class="pv-tabs" role="tablist" aria-label="资料分类筛选">
      <button
        type="button"
        class="pv-tab"
        :class="{ on: !category }"
        @click="category = ''"
      >
        全部 <span>{{ siteScopedDocs.length }}</span>
      </button>
      <button
        v-for="tab in categoryTabs"
        :key="tab.id"
        type="button"
        class="pv-tab"
        :class="{ on: category === tab.id, mute: tab.count === 0 }"
        @click="category = tab.id"
      >
        {{ tab.name }} <span>{{ tab.count }}</span>
      </button>
    </div>

    <div class="pv-bar">
      <span class="pv-crumb">
        当前范围：<b>{{ currentSiteLabel }}</b>
        <template v-if="category"> / <b>{{ categoryNameById(category) }}</b></template>
      </span>
      <a v-if="admin.docSite || category || levelFilter" class="pv-clear" @click="clearFilters">查看全部资料</a>
      <div class="pv-lvls" role="group" aria-label="按数据分级筛选">
        <button type="button" :class="{ on: !levelFilter }" @click="levelFilter = ''">全部分级</button>
        <button
          v-for="lv in levelStats"
          :key="lv.code"
          type="button"
          :class="[lv.cls, { on: levelFilter === lv.code }]"
          @click="levelFilter = lv.code"
        >
          <i class="pv-ldot"></i>{{ lv.label }} <span>{{ lv.count }}</span>
        </button>
      </div>
      <span class="pv-hint">共 {{ filtered.length }} 份匹配</span>
    </div>

    <div v-if="selectedIds.length" class="pv-batch">
      <span class="pv-batch-cnt">已选 <b>{{ selectedIds.length }}</b> 份</span>
      <a v-if="filtered.length > selectedIds.length && filtered.length <= 200" class="pv-clear" @click="selectAllFiltered">全选匹配 {{ filtered.length }} 份</a>
      <a class="pv-clear" @click="selectedIds = []">清空</a>
      <span class="pv-batch-sep"></span>
      <span class="pv-batch-lbl">分级</span>
      <button type="button" class="pv-bact" :disabled="batchBusy" @click="runBatch('SET_VISIBILITY', { visibility: 'PUBLIC' })">公开</button>
      <button type="button" class="pv-bact" :disabled="batchBusy" @click="runBatch('SET_VISIBILITY', { visibility: 'OFFICE' })">办公</button>
      <button type="button" class="pv-bact" :disabled="batchBusy" @click="runBatch('SET_VISIBILITY', { visibility: 'CORE' })">核心</button>
      <span class="pv-batch-sep"></span>
      <select v-model="batchCategoryId" class="pv-bsel" aria-label="批量修改分类">
        <option value="">选择分类…</option>
        <option v-for="c in categories" :key="c.id" :value="String(c.id)">{{ c.name }}</option>
      </select>
      <button type="button" class="pv-bact" :disabled="batchBusy || !batchCategoryId" @click="runBatch('SET_META', { categoryId: Number(batchCategoryId) })">改分类</button>
      <input v-model="batchSite" class="pv-bsite" placeholder="部门/学院" maxlength="50" />
      <button type="button" class="pv-bact" :disabled="batchBusy || !batchSite.trim()" @click="runBatch('SET_META', { site: batchSite.trim() })">改部门</button>
      <span class="pv-batch-sep"></span>
      <button type="button" class="pv-bact" :disabled="batchBusy" @click="runBatch('ARCHIVE')">归档</button>
      <button type="button" class="pv-bact" :disabled="batchBusy" @click="runBatch('UNARCHIVE')">恢复检索</button>
      <button type="button" class="pv-bact" :disabled="batchBusy" @click="runBatch('REINDEX')">重建索引</button>
      <button type="button" class="pv-bact danger" :disabled="batchBusy" @click="batchDelOpen = true">删除</button>
    </div>

    <div class="wx-table">
      <div class="wx-tr th">
        <span class="pv-chk-cell"><input type="checkbox" :checked="allPageSelected" :indeterminate.prop="somePageSelected" aria-label="全选当前页" @change="togglePageSelect" /></span>
        <span>文件名</span><span>分类</span><span>状态</span><span>部门</span><span>上传时间</span><span>操作</span>
      </div>

      <div v-if="loading" class="wx-tempty">加载中…</div>
      <div v-else-if="!filtered.length" class="wx-tempty">
        暂无资料{{ kw || category || admin.docSite ? '，换个分类或学院试试' : '，点右上角上传第一份文档' }}
      </div>

      <div v-for="d in paged" :key="d.id" class="wx-tr" :class="{ sel: isSelected(d.id) }">
        <label class="pv-chk-cell"><input type="checkbox" :checked="isSelected(d.id)" :aria-label="'选择 ' + d.fileName" @change="toggleSelect(d.id)" /></label>
        <span class="fname pv-fname-link" title="点击查看原文" @click="openPreview(d)">
          <svg class="wx-doc" viewBox="0 0 16 18" fill="none" :stroke="fileColor(d.fileName)" stroke-width="1.4" stroke-linejoin="round" stroke-linecap="round">
            <path d="M3.2 1.6h6.1L13 5.5v10.9H3.2z" /><path d="M9.3 1.6v3.9H13" />
          </svg>
          <div class="fname-body">
            <i :title="d.fileName">{{ displayTitle(d.fileName) }}</i>
            <small v-if="d.visibility === 'CORE'">{{ fileExt(d.fileName) }} · {{ d.charCount || 0 }} 字 · 不切片（仅管理员查阅）</small>
            <small v-else>{{ fileExt(d.fileName) }} · {{ d.charCount || 0 }} 字 · {{ d.chunkCount || 0 }} 个片段</small>
          </div>
        </span>
        <span><em class="wx-pill pv-cat-link" :class="catClass(d.category)" title="点击按此分类筛选" @click="d.categoryId && (category = String(d.categoryId))">{{ categoryName(d) }}</em></span>
        <span><em class="wx-pill" :class="statusClass(d.status)">{{ statusLabel(d.status) }}</em><em class="wx-pill" :class="levelClass(d.visibility)" style="margin-left: 6px">{{ levelLabel(d.visibility) }}</em></span>
        <span class="mute pv-dept" :title="d.sourceSite || (d.sourceType === 'TICKET' ? '工单沉淀' : '—')">{{ d.sourceSite || (d.sourceType === 'TICKET' ? '工单沉淀' : '—') }}</span>
        <span class="mute">{{ fmt(d.uploadTime) }}</span>
        <span class="ops">
          <a @click="cycleLevel(d)">分级</a>
          <a @click="toggleArchive(d)">{{ d.status === 'ARCHIVED' ? '恢复' : '归档' }}</a>
          <a v-if="d.visibility === 'CORE'" @click="openPreview(d)">原文</a>
          <a v-else @click="showChunks(d)">切片</a>
          <a v-if="d.visibility !== 'CORE'" @click="reindex(d)">重建</a>
          <a class="danger" @click="askDelete(d)">删除</a>
        </span>
      </div>
    </div>

    <div v-if="filtered.length > pageSize" class="wx-pager pv-pager">
      <span class="pg-info">共 {{ filtered.length }} 份 · 第 {{ page }}/{{ totalPages }} 页</span>
      <div class="pg-list">
        <button class="pg" :class="{ dis: page === 1 }" :disabled="page === 1" title="第一页" @click="page = 1">«</button>
        <button class="pg" :class="{ dis: page === 1 }" :disabled="page === 1" title="上一页" @click="page--">‹</button>
        <template v-for="item in pageItems" :key="item">
          <span v-if="item === '…'" class="pg-gap">…</span>
          <button v-else class="pg" :class="{ on: item === page }" @click="page = item">{{ item }}</button>
        </template>
        <button class="pg" :class="{ dis: page === totalPages }" :disabled="page === totalPages" title="下一页" @click="page++">›</button>
        <button class="pg" :class="{ dis: page === totalPages }" :disabled="page === totalPages" title="最后一页" @click="page = totalPages">»</button>
        <span class="pg-jump">
          跳至
          <input
            v-model="jumpPage"
            type="number"
            min="1"
            :max="totalPages"
            aria-label="跳转页码"
            @keyup.enter="goJumpPage"
          />
          页
          <button type="button" class="pg-go" @click="goJumpPage">跳转</button>
        </span>
      </div>
    </div>

    <div class="wx-note">
      支持 TXT / MD / 文字版 PDF / DOC / DOCX，单文件不超过 10MB。上传后系统会自动解析并切片入向量库，状态变为「已就绪」才可被问答检索命中。
    </div>

    <Teleport to="body">
      <div v-if="viewDoc" class="wx-mask" @click.self="closePreview">
        <div class="wx-dialog pv-dialog">
          <div class="wx-dh">
            {{ displayTitle(viewDoc.fileName) }}
            <span class="x" @click="closePreview">×</span>
          </div>
          <div class="wx-db pv-db">
            <div class="pv-meta">
              <div class="pv-level">
                <span>分级</span>
                <div class="pv-sel" @click.stop>
                  <button type="button" class="pv-sel-btn sm" :class="{ open: openMenu === 'viewLevel' }" @click="toggleMenu('viewLevel')">
                    <span>{{ viewLevelLabel }}</span>
                    <svg viewBox="0 0 12 12"><path d="M3 4.5l3 3 3-3" /></svg>
                  </button>
                  <div v-if="openMenu === 'viewLevel'" class="pv-sel-pop left">
                    <button
                      v-for="opt in LEVEL_OPTIONS"
                      :key="opt.value"
                      type="button"
                      class="pv-sel-opt"
                      :class="{ on: viewLevel === opt.value }"
                      @click="viewLevel = opt.value; openMenu = ''; saveMeta()"
                    >
                      <span>{{ opt.label }}</span>
                      <span v-if="viewLevel === opt.value" class="pv-sel-chk">✓</span>
                    </button>
                  </div>
                </div>
              </div>
              <div class="pv-level">
                <span>分类</span>
                <div class="pv-sel" @click.stop>
                  <button type="button" class="pv-sel-btn sm" :class="{ open: openMenu === 'viewCat' }" @click="toggleMenu('viewCat')">
                    <span>{{ viewCategoryLabel }}</span>
                    <svg viewBox="0 0 12 12"><path d="M3 4.5l3 3 3-3" /></svg>
                  </button>
                  <div v-if="openMenu === 'viewCat'" class="pv-sel-pop left">
                    <button
                      v-for="c in categories"
                      :key="c.id"
                      type="button"
                      class="pv-sel-opt"
                      :class="{ on: viewCategoryId === String(c.id) }"
                      @click="viewCategoryId = String(c.id); openMenu = ''; saveMeta()"
                    >
                      <span>{{ c.name }}</span>
                      <span v-if="viewCategoryId === String(c.id)" class="pv-sel-chk">✓</span>
                    </button>
                  </div>
                </div>
              </div>
              <label class="pv-level">部门
                <input v-model="viewSite" class="pv-site" placeholder="来源单位" @change="saveMeta" />
              </label>
              <span>{{ statusLabel(viewDoc.status) }} · {{ viewDoc.charCount || 0 }} 字 · {{ viewDoc.chunkCount || 0 }} 个切片</span>
              <div class="pv-mode-tabs" role="tablist" aria-label="原文查看模式">
                <button v-if="viewDoc.hasPdf" type="button" :class="{ on: viewMode === 'pdf' }" @click="switchViewMode('pdf')">PDF 原样</button>
                <button type="button" :class="{ on: viewMode === 'read' }" @click="switchViewMode('read')">原版阅读</button>
                <button type="button" :class="{ on: viewMode === 'raw' }" @click="switchViewMode('raw')">原始文本</button>
                <button
                  v-if="viewDoc.visibility !== 'CORE' || (viewDoc.chunkCount || 0) > 0"
                  type="button"
                  :class="{ on: viewMode === 'chunks' }"
                  @click="switchViewMode('chunks')"
                >
                  切片视图 ({{ viewDoc.chunkCount || 0 }})
                </button>
              </div>
            </div>
            <div v-if="viewLoading" class="wx-tempty">正在读取原文…</div>
            <div v-else-if="viewMode === 'chunks'" class="pv-chunks-wrap">
              <div v-if="viewChunksLoading" class="wx-tempty">正在加载切片…</div>
              <div v-else-if="!viewChunks.length" class="wx-tempty">暂无切片</div>
              <div v-for="(c, i) in viewChunks" :key="c.id" class="wx-chunk">
                <div class="hd"><span>#{{ i + 1 }}</span><span>{{ c.charCount || (c.content || '').length }} 字</span></div>
                <p>{{ c.content }}</p>
              </div>
            </div>
            <div v-else-if="viewMode === 'pdf'" class="pv-pdf-wrap">
              <PdfViewer :key="viewDoc.id" :src="pdfSrc" :title="`${displayTitle(viewDoc.fileName)} · 表格原样`" class="pv-pdf" />
            </div>
            <div v-else-if="articles.length" class="pv-split">
              <div class="pv-nav">
                <input v-model="artKw" class="pv-search" placeholder="搜索条目标题" />
                <span class="pv-count">{{ filteredArticles.length }} / {{ articles.length }} 条</span>
                <a v-for="(a, i) in filteredArticles" :key="a.idx" :class="{ on: a.idx === activeArt }" @click="activeArt = a.idx">
                  <b>{{ a.title }}</b>
                  <i v-if="a.meta">{{ a.meta }}</i>
                </a>
                <p v-if="!filteredArticles.length" class="pv-empty">没有匹配的条目</p>
              </div>
              <div class="pv-text">
                <h4>{{ articles[activeArt]?.title }}</h4>
                <p class="pv-src">{{ articles[activeArt]?.meta }}</p>
                <pre>{{ articles[activeArt]?.body }}</pre>
              </div>
            </div>
            <pre v-else-if="viewMode === 'raw'" class="pv-full">{{ viewText }}</pre>
            <div v-else class="pv-read-wrap">
              <div v-if="parsedViewDoc.site || parsedViewDoc.column || parsedViewDoc.date || parsedViewDoc.url" class="pv-art-meta">
                <span v-if="parsedViewDoc.site" class="pv-art-pill">{{ parsedViewDoc.site }}</span>
                <span v-if="parsedViewDoc.column">{{ parsedViewDoc.column }}</span>
                <span v-if="parsedViewDoc.date">发布于 {{ parsedViewDoc.date }}</span>
                <a v-if="parsedViewDoc.url" class="pv-art-link" :href="parsedViewDoc.url" target="_blank" rel="noopener">
                  <span>查看原网页</span>
                  <svg viewBox="0 0 14 14" fill="none" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                    <path d="M5.5 3.5H3.5a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h6a1 1 0 0 0 1-1v-2" />
                    <path d="M8 2.5h3.5V6M11.5 2.5L6.5 7.5" />
                  </svg>
                </a>
              </div>
              <article class="pv-article" v-html="parsedViewDoc.html"></article>
            </div>
          </div>
          <div class="wx-df"><button class="wx-btn" @click="closePreview">关闭</button></div>
        </div>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="chunkOpen" class="wx-mask" @click.self="chunkOpen = false">
        <div class="wx-dialog" style="width: 720px">
          <div class="wx-dh">
            {{ chunkDoc.fileName }} · {{ chunks.length }} 个切片
            <span class="x" @click="chunkOpen = false">×</span>
          </div>
          <div class="wx-db" style="max-height: 60vh">
            <div v-if="!chunks.length" class="wx-tempty">正在解析，暂无切片</div>
            <div v-for="(c, i) in chunks" :key="c.id" class="wx-chunk">
              <div class="hd"><span>#{{ i + 1 }}</span><span>{{ c.charCount || (c.content || '').length }} 字</span></div>
              <p>{{ c.content }}</p>
            </div>
          </div>
          <div class="wx-df"><button class="wx-btn" @click="chunkOpen = false">关闭</button></div>
        </div>
      </div>

      <div v-if="batchDelOpen" class="wx-mask" @click.self="batchDelOpen = false">
        <div class="wx-dialog" style="width: 440px">
          <div class="wx-dh">批量删除资料<span class="x" @click="batchDelOpen = false">×</span></div>
          <div class="wx-db">
            <p style="font-size: 12.5px; line-height: 1.8; color: #4A453E">
              确定删除已选中的 <b>{{ selectedIds.length }}</b> 份资料吗？删除后切片将从向量库移除，无法恢复。
            </p>
          </div>
          <div class="wx-df">
            <button class="wx-btn" :disabled="batchBusy" @click="batchDelOpen = false">取消</button>
            <button class="wx-btn p" :disabled="batchBusy" @click="confirmBatchDelete">确认删除</button>
          </div>
        </div>
      </div>

      <div v-if="delDoc" class="wx-mask" @click.self="delDoc = null">
        <div class="wx-dialog" style="width: 440px">
          <div class="wx-dh">删除资料<span class="x" @click="delDoc = null">×</span></div>
          <div class="wx-db">
            <p style="font-size: 12.5px; line-height: 1.8; color: #4A453E">
              删除「<b>{{ delDoc.fileName }}</b>」后，其切片会从向量库移除，已引用它的历史回答不受影响，但后续提问不再命中。确定删除吗？
            </p>
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="delDoc = null">取消</button>
            <button class="wx-btn p" @click="doDelete">删除</button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { listDocuments, uploadDocument, getDocumentChunks, getDocumentText, deleteDocument, reindexDocument, setDocumentVisibility, setDocumentMeta, setDocumentArchive, listCategories, batchDocuments } from '../../api/knowledge'
import { admin, syncDocSites } from '../../composables/useAdmin'
import PdfViewer from '../common/PdfViewer.vue'

const LEVELS = { PUBLIC: ['公开', 'ok'], OFFICE: ['办公信息', 'warn'], CORE: ['核心数据', 'bad'] }
// 分类来自后端字典（可增删改），颜色只按内置代码区分
const CAT_COLOR = { ADMISSION: 'warn', ACADEMIC: 'ok', RULE: 'bad', PROFILE: 'info', NOTICE: 'warn', GUIDE: 'ok', FEE: 'bad', OTHER: '' }
const categories = ref([])
const catClass = v => CAT_COLOR[v] ?? ''
const categoryName = d => {
  const hit = categories.value.find(c => String(c.id) === String(d.categoryId))
  return hit ? hit.name : (d.category || '未分类')
}
const levelLabel = v => (LEVELS[v] || LEVELS.PUBLIC)[0]
const levelClass = v => (LEVELS[v] || LEVELS.PUBLIC)[1]
const CYCLE = ['PUBLIC', 'OFFICE', 'CORE']
const uploadLevel = ref('PUBLIC')
const SCOPE_OPTIONS = [
  { value: 'READY', label: '仅可检索' },
  { value: 'ALL', label: '全部（含归档）' },
  { value: 'ARCHIVED', label: '已归档' }
]
const LEVEL_OPTIONS = [
  { value: 'PUBLIC', label: '公开 · 游客可查' },
  { value: 'OFFICE', label: '办公信息 · 仅登录' },
  { value: 'CORE', label: '核心数据 · 不切片/只走工单' }
]
const openMenu = ref('')
const toggleMenu = name => { openMenu.value = openMenu.value === name ? '' : name }
const closeMenus = () => { openMenu.value = '' }

const docs = ref([])
const kw = ref('')
const scope = ref('READY')
const scopeLabel = computed(() => (SCOPE_OPTIONS.find(o => o.value === scope.value) || SCOPE_OPTIONS[0]).label)
const uploadLevelLabel = computed(() => (LEVEL_OPTIONS.find(o => o.value === uploadLevel.value) || LEVEL_OPTIONS[0]).label)
const category = ref('')
const levelFilter = ref('')
const viewCategoryId = ref('')
const viewSite = ref('')
const viewDoc = ref(null)
const viewText = ref('')
const viewMode = ref('read')
const viewChunks = ref([])
const viewChunksLoading = ref(false)
const viewLevel = ref('PUBLIC')
const viewLevelLabel = computed(() => (LEVEL_OPTIONS.find(o => o.value === viewLevel.value) || LEVEL_OPTIONS[0]).label)
const viewCategoryLabel = computed(() => categoryNameById(viewCategoryId.value))
/** 表格原样版 PDF 原件的内嵌地址；无原件时为空串。 */
const pdfSrc = computed(() => (viewDoc.value?.hasPdf ? `/api/kb/documents/${viewDoc.value.id}/pdf` : ''))
const viewLoading = ref(false)
const articles = ref([])
const artKw = ref('')
const activeArt = ref(0)
const loading = ref(false)
const chunkOpen = ref(false)
const chunkDoc = ref({})
const chunks = ref([])
const delDoc = ref(null)
const selectedIds = ref([])
const batchBusy = ref(false)
const batchCategoryId = ref('')
const batchSite = ref('')
const batchDelOpen = ref(false)

const COLOR = { txt: '#6E6961', md: '#6E6961', pdf: '#B0442E', doc: '#8A5A2E', docx: '#8A5A2E' }
const fileColor = name => COLOR[String(name).split('.').pop().toLowerCase()] || '#6E6961'
const displayTitle = name => String(name || '').replace(/\.(md|txt|pdf|docx?)$/i, '')
const fileExt = name => {
  const m = String(name || '').match(/\.([a-z0-9]+)$/i)
  return m ? m[1].toUpperCase() : 'DOC'
}

const STATUS = {
  READY: ['已就绪', 'ok'],
  ARCHIVED: ['已归档', 'info'],
  STALE: ['待重建', 'warn'],
  PENDING: ['待解析', 'warn'],
  PARSING: ['解析中', 'warn'],
  EMBEDDING: ['向量化', 'warn'],
  FAILED: ['失败', 'bad']
}
const statusLabel = s => (STATUS[s] || [s, 'warn'])[0]
const statusClass = s => (STATUS[s] || [s, 'warn'])[1]

const fmt = t => (t ? String(t).slice(0, 10) : '—')

const page = ref(1)
const pageSize = 10
const jumpPage = ref('')
function goJumpPage() {
  const n = parseInt(jumpPage.value, 10)
  if (Number.isNaN(n)) return
  page.value = Math.min(totalPages.value, Math.max(1, n))
  jumpPage.value = ''
}

function docSiteKey(d) {
  if (d.sourceSite) return d.sourceSite
  return d.sourceType === 'TICKET' ? '__TICKET__' : '__NONE__'
}

function siteLabel(key) {
  if (!key) return '全部资料'
  if (key === '__TICKET__') return '工单沉淀'
  if (key === '__NONE__') return '未标注部门'
  return key
}

const currentSiteLabel = computed(() => siteLabel(admin.docSite))

function categoryNameById(id) {
  const hit = categories.value.find(c => String(c.id) === String(id))
  return hit ? hit.name : '未分类'
}

const siteScopedDocs = computed(() => {
  const k = kw.value.trim()
  return docs.value
    .filter(d => scope.value === 'ALL' || d.status === scope.value)
    .filter(d => !admin.docSite || docSiteKey(d) === admin.docSite)
    .filter(d => !k || d.fileName.includes(k))
})

const categoryTabs = computed(() => {
  const counts = new Map()
  siteScopedDocs.value.forEach(d => {
    const id = d.categoryId ? String(d.categoryId) : ''
    if (id) counts.set(id, (counts.get(id) || 0) + 1)
  })
  return categories.value
    .map(c => ({
      id: String(c.id),
      name: c.name,
      count: counts.get(String(c.id)) || 0
    }))
    .filter(t => t.count > 0 || category.value === t.id)
})

const levelStats = computed(() => {
  const base = siteScopedDocs.value.filter(d => !category.value || String(d.categoryId) === category.value)
  const counts = { PUBLIC: 0, OFFICE: 0, CORE: 0 }
  base.forEach(d => {
    const v = d.visibility || 'PUBLIC'
    if (counts[v] != null) counts[v]++
  })
  return [
    { code: 'PUBLIC', label: '公开', cls: 'ok', count: counts.PUBLIC },
    { code: 'OFFICE', label: '办公', cls: 'warn', count: counts.OFFICE },
    { code: 'CORE', label: '核心', cls: 'bad', count: counts.CORE }
  ]
})

const filtered = computed(() => {
  return siteScopedDocs.value
    .filter(d => !category.value || String(d.categoryId) === category.value)
    .filter(d => !levelFilter.value || (d.visibility || 'PUBLIC') === levelFilter.value)
})

function clearFilters() {
  admin.docSite = ''
  category.value = ''
  levelFilter.value = ''
  selectedIds.value = []
}

const isSelected = id => selectedIds.value.includes(id)
function toggleSelect(id) {
  selectedIds.value = isSelected(id)
    ? selectedIds.value.filter(x => x !== id)
    : [...selectedIds.value, id]
}
const allPageSelected = computed(() => paged.value.length > 0 && paged.value.every(d => isSelected(d.id)))
const somePageSelected = computed(() => paged.value.some(d => isSelected(d.id)) && !allPageSelected.value)
function togglePageSelect() {
  const pageIds = paged.value.map(d => d.id)
  if (allPageSelected.value) {
    selectedIds.value = selectedIds.value.filter(id => !pageIds.includes(id))
  } else {
    selectedIds.value = [...new Set([...selectedIds.value, ...pageIds])]
  }
}
function selectAllFiltered() {
  selectedIds.value = filtered.value.slice(0, 200).map(d => d.id)
}
async function runBatch(action, extra = {}) {
  if (!selectedIds.value.length || batchBusy.value) return
  batchBusy.value = true
  try {
    const res = await batchDocuments({ ids: selectedIds.value, action, ...extra })
    if (res.failed > 0) {
      ElMessage.warning(`完成 ${res.succeeded} 份，失败 ${res.failed} 份`)
    } else {
      ElMessage.success(`已批量处理 ${res.succeeded} 份资料`)
    }
    selectedIds.value = []
    if (action === 'SET_META') {
      batchCategoryId.value = ''
      batchSite.value = ''
    }
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    batchBusy.value = false
  }
}
async function confirmBatchDelete() {
  batchDelOpen.value = false
  await runBatch('DELETE')
}

const totalPages = computed(() => Math.max(1, Math.ceil(filtered.value.length / pageSize)))
// 页数多时只渲染首尾与当前页附近的按钮，避免 77 个页码把工具栏挤爆
const pageItems = computed(() => {
  const total = totalPages.value
  const cur = page.value
  if (total <= 7) return Array.from({ length: total }, (_, i) => i + 1)
  const nums = new Set([1, total, cur])
  ;[cur - 1, cur + 1].forEach(n => n >= 1 && n <= total && nums.add(n))
  if (cur <= 4) [2, 3, 4, 5].forEach(n => n < total && nums.add(n))
  if (cur >= total - 3) [total - 1, total - 2, total - 3, total - 4].forEach(n => n > 1 && nums.add(n))
  const sorted = [...nums].sort((a, b) => a - b)
  const out = []
  sorted.forEach((n, i) => {
    if (i && n - sorted[i - 1] > 1) out.push('…')
    out.push(n)
  })
  return out
})
const paged = computed(() => filtered.value.slice((page.value - 1) * pageSize, page.value * pageSize))

// 搜索或切换学院/分类/范围时回到第一页，避免停在一个已经没有结果的页码上
watch(() => admin.docSite, () => { category.value = '' })
watch([kw, category, scope, levelFilter, () => admin.docSite], () => { page.value = 1 })
watch(() => docs.value.length, () => {
  if (page.value > totalPages.value) page.value = totalPages.value
})

async function load() {
  loading.value = true
  try {
    docs.value = await listDocuments({ quiet: true })
    syncDocSites(docs.value)
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function onUpload(e) {
  const file = e.target.files?.[0]
  if (!file) return
  try {
    await uploadDocument(file, uploadLevel.value)
    ElMessage.success('已上传，正在解析')
    await load()
  } catch (err) {
    ElMessage.error(err.message)
  } finally {
    e.target.value = ''
  }
}

// 查看原文：合并语料按 "## 标题" 拆成条目，左侧列表可检索，右侧看正文
function splitArticles(text) {
  if (!text) return []
  const parts = text.split(/^##\s+/m)
  if (parts.length < 2) return []
  return parts.slice(1).map((part, idx) => {
    const lines = part.split('\n')
    const title = (lines.shift() || '').trim()
    let body = lines.join('\n').trim()
    let meta = ''
    const line = body.match(/^发布：(.+)$/m)
    if (line) {
      meta = line[1].trim()
      body = body.replace(/^发布：.+\n?/m, '').trim()
    }
    return { idx, title, meta, body }
  }).filter(a => a.title)
}
const filteredArticles = computed(() => {
  const k = artKw.value.trim()
  return k ? articles.value.filter(a => a.title.includes(k)) : articles.value
})
function escapeHtml(s) {
  return String(s || '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

const parsedViewDoc = computed(() => {
  const raw = String(viewText.value || '').trim()
  if (!raw) return { site: '', column: '', date: '', url: '', html: '' }

  const dateMatch = raw.match(/发布：(\d{4}-\d{2}-\d{2})/)
  const urlMatch = raw.match(/来源：(https?:\/\/\S+)/)
  const colMatch = raw.match(/原栏目：([^/\n]+?)(?=\s*\/\s*站点：|\n|$)/)
  const siteMatch = raw.match(/站点：([^\s/\n]+)/)

  const lines = raw
    .split(/\r?\n/)
    .map(l => l.trim())
    .filter(Boolean)
    .filter((l, idx) => {
      if (idx === 0 && /^#\s+/.test(l)) return false
      if (/^发布：\d{4}-\d{2}-\d{2}/.test(l)) return false
      if (/^原栏目：/.test(l)) return false
      if (/^来源：https?:\/\//.test(l)) return false
      if (/^站点：/.test(l)) return false
      return true
    })

  const html = lines.map(line => {
    const safe = escapeHtml(line).replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    if (/^###\s+/.test(line)) return `<h4>${safe.replace(/^###\s+/, '')}</h4>`
    if (/^##?\s+/.test(line)) return `<h3>${safe.replace(/^##?\s+/, '')}</h3>`
    if (/^[一二三四五六七八九十]+、/.test(line)) return `<h4 class="pv-sec-hd">${safe}</h4>`
    if (/^第[一二三四五六七八九十百\d]+章(\s|$)/.test(line)) return `<h4 class="pv-sec-hd">${safe}</h4>`
    if (/^(第[一二三四五六七八九十百\d]+条)(\s|　)/.test(line)) {
      return `<p>${safe.replace(/^(第[一二三四五六七八九十百\d]+条)/, '<strong>$1</strong>')}</p>`
    }
    if (/^[-•]\s+/.test(line)) return `<p class="pv-li">${safe.replace(/^[-•]\s+/, '')}</p>`
    return `<p>${safe}</p>`
  }).join('')

  return {
    site: siteMatch ? siteMatch[1].trim() : '',
    column: colMatch ? colMatch[1].trim() : '',
    date: dateMatch ? dateMatch[1] : '',
    url: urlMatch ? urlMatch[1] : '',
    html
  }
})

async function switchViewMode(mode) {
  viewMode.value = mode
  if (mode === 'chunks' && !viewChunks.value.length && viewDoc.value) {
    viewChunksLoading.value = true
    try {
      viewChunks.value = await getDocumentChunks(viewDoc.value.id)
    } catch (e) {
      ElMessage.error(e.message)
    } finally {
      viewChunksLoading.value = false
    }
  }
}

async function openPreview(d) {
  viewDoc.value = d
  viewText.value = ''
  // 有 PDF 原件的资料默认直接看原件，避免表格被拍平后失真
  viewMode.value = d.hasPdf ? 'pdf' : 'read'
  viewChunks.value = []
  articles.value = []
  artKw.value = ''
  activeArt.value = 0
  viewLevel.value = d.visibility || 'PUBLIC'
  viewCategoryId.value = d.categoryId ? String(d.categoryId) : ''
  viewSite.value = d.sourceSite || ''
  viewLoading.value = true
  try {
    const result = await getDocumentText(d.id)
    viewText.value = result.text || ''
    articles.value = splitArticles(viewText.value)
  } catch (e) {
    viewText.value = '原文读取失败：' + e.message
  } finally {
    viewLoading.value = false
  }
}
function closePreview() { viewDoc.value = null }
async function saveMeta() {
  try {
    const payload = { visibility: viewLevel.value, categoryId: viewCategoryId.value ? Number(viewCategoryId.value) : null, site: viewSite.value.trim() }
    const saved = await setDocumentMeta(viewDoc.value.id, payload)
    const row = docs.value.find(d => d.id === viewDoc.value.id)
    if (row) {
      row.visibility = saved.visibility
      row.category = saved.category
      row.categoryId = saved.categoryId
      row.sourceSite = saved.sourceSite
      row.hasPdf = !!saved.hasPdf
      syncDocSites(docs.value)
    }
    if (viewDoc.value && viewDoc.value.id === saved.id) {
      viewDoc.value.hasPdf = !!saved.hasPdf
      if (viewMode.value === 'pdf' && !saved.hasPdf) viewMode.value = 'read'
    }
    ElMessage.success('已保存')
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function showChunks(d) {  chunkDoc.value = d
  chunks.value = []
  chunkOpen.value = true
  try {
    chunks.value = await getDocumentChunks(d.id)
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function reindex(d) {
  try {
    await reindexDocument(d.id)
    ElMessage.success('已提交重建')
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function askDelete(d) { delDoc.value = d }

// 分级按 公开 → 办公信息 → 核心数据 循环；核心数据会被检索层排除，只能走工单。
async function cycleLevel(d) {
  const next = CYCLE[(CYCLE.indexOf(d.visibility || 'PUBLIC') + 1) % CYCLE.length]
  try {
    await setDocumentVisibility(d.id, next)
    d.visibility = next
    ElMessage.success(next === 'CORE' ? '已设为核心数据，问答不再检索该资料' : `已改为「${levelLabel(next)}」`)
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function toggleArchive(d) {
  const nextArchived = d.status !== 'ARCHIVED'
  try {
    const saved = await setDocumentArchive(d.id, nextArchived)
    d.status = saved.status
    ElMessage.success(nextArchived ? '已归档，不再出现在前台公开列表与问答检索中' : '已恢复可检索状态')
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function doDelete() {
  try {
    await deleteDocument(delDoc.value.id)
    delDoc.value = null
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function loadCategories() {
  try { categories.value = await listCategories() } catch { /* 字典读取失败时表格回退显示代码 */ }
}

onMounted(() => {
  load()
  loadCategories()
  document.addEventListener('click', closeMenus)
})
onBeforeUnmount(() => {
  document.removeEventListener('click', closeMenus)
})
</script>

<style scoped>
.pv-dialog{width:1040px;max-width:96vw;display:flex;flex-direction:column}
.pv-db{max-height:74vh;display:flex;flex-direction:column;gap:12px;overflow:hidden}
.pv-meta{display:flex;align-items:center;gap:12px;font-size:12px;color:#6E6961;flex-wrap:wrap;padding:9px 12px;background:#FBFAF6;border:1px solid #EDE8DE;border-radius:8px}
.pv-mode-tabs{margin-left:auto;display:inline-flex;background:#EFECE4;padding:2px;border-radius:7px;gap:2px}
.pv-mode-tabs button{border:0;background:transparent;padding:3px 9px;font-size:11.5px;color:#6E6961;border-radius:5px;cursor:pointer;line-height:1.5;transition:all .12s}
.pv-mode-tabs button.on{background:#fff;color:#8A4A20;font-weight:600;box-shadow:0 1px 2px rgba(0,0,0,.06)}
.pv-pdf-wrap{display:flex;flex-direction:column;gap:8px}
.pv-pdf{height:min(660px,calc(88vh - 250px))}
.pv-read-wrap,.pv-chunks-wrap,.pv-full{overflow-y:auto;max-height:58vh;scrollbar-width:none;-ms-overflow-style:none}
.pv-read-wrap::-webkit-scrollbar,.pv-chunks-wrap::-webkit-scrollbar,.pv-full::-webkit-scrollbar{display:none}
.pv-art-meta{display:flex;align-items:center;flex-wrap:wrap;gap:10px;padding-bottom:10px;margin-bottom:12px;border-bottom:1px solid #EFECE4;font-size:11.5px;color:#8A8275}
.pv-art-pill{padding:2px 8px;border-radius:999px;background:#F6ECE4;color:#8A4A20;font-weight:500}
.pv-art-link{margin-left:auto;display:inline-flex;align-items:center;gap:5px;height:28px;padding:0 11px;border-radius:999px;border:1px solid #E6D8C6;background:#FFFDF9;color:#8A4A20;font-size:12px;font-weight:500;text-decoration:none;white-space:nowrap;transition:all .15s}
.pv-art-link svg{width:12px;height:12px;transition:transform .15s}
.pv-art-link:hover{background:#F6ECE4;border-color:#D4B593;color:#6E3814;box-shadow:0 1px 3px rgba(138,74,32,.1)}
.pv-art-link:hover svg{transform:translate(1px,-1px)}
.pv-article{font-size:13.5px;line-height:1.9;color:#3A3630}
.pv-article :deep(h3),.pv-article h3{font-size:15px;font-weight:600;color:#26221E;margin:14px 0 8px}
.pv-article :deep(h4),.pv-article h4{font-size:13.5px;font-weight:600;color:#3A3630;margin:12px 0 6px}
.pv-article :deep(h4.pv-sec-hd),.pv-article h4.pv-sec-hd{color:#8A4A20;margin-top:14px}
.pv-article :deep(p),.pv-article p{margin:0 0 10px;text-align:justify}
.pv-article :deep(p.pv-li),.pv-article p.pv-li{padding-left:14px;position:relative}
.pv-article :deep(p.pv-li)::before,.pv-article p.pv-li::before{content:"•";position:absolute;left:2px;color:#A85828}
.pv-level{display:flex;align-items:center;gap:6px;color:#3F3A33}
.pv-level select{height:28px;border:1px solid #DCD8CF;border-radius:6px;padding:0 6px;font-size:12px;background:#fff;color:#3F3A33}
.pv-split{display:grid;grid-template-columns:290px 1fr;gap:14px;flex:1;min-height:0}
.pv-nav{display:flex;flex-direction:column;gap:2px;overflow:auto;border-right:1px solid #EDEAE3;padding-right:10px;max-height:62vh}
.pv-nav a{display:block;padding:7px 8px;border-radius:6px;font-size:12.5px;line-height:1.45;cursor:pointer;color:#3F3A33}
.pv-nav a:hover{background:#F6F4EE}
.pv-nav a.on{background:#EDF3EC;color:#2F5D3A;font-weight:500}
.pv-nav a i{display:block;font-style:normal;color:#9A948A;font-size:11px;margin-top:2px}
.pv-search{height:30px;border:1px solid #DCD8CF;border-radius:6px;padding:0 8px;font-size:12px;margin-bottom:6px}
.pv-count{font-size:11px;color:#9A948A;margin-bottom:4px}
.pv-empty{font-size:12px;color:#9A948A;text-align:center;padding:16px 0}
.pv-text{overflow:auto;max-height:62vh}
.pv-text h4{margin:0 0 6px;font-size:14px}
.pv-src{margin:0 0 10px;font-size:11.5px;color:#9A948A}
.pv-text pre,.pv-full{white-space:pre-wrap;word-break:break-word;font-family:inherit;font-size:13px;line-height:1.85;color:#3F3A33;margin:0}
.pv-full{overflow:auto;max-height:66vh}
@media(max-width:820px){.pv-split{grid-template-columns:1fr}.pv-nav{max-height:24vh;border-right:0;border-bottom:1px solid #EDEAE3;padding:0 0 8px}}
.pv-pager{flex-wrap:wrap;row-gap:6px}
.pg-info{white-space:nowrap;flex:0 0 auto}
.pg-list{display:flex;align-items:center;gap:4px;flex-wrap:wrap}
.pg-gap{color:#9A948A;padding:0 2px}
.pg-jump{display:inline-flex;align-items:center;gap:5px;margin-left:8px;font-size:12px;color:#6E6961}
.pg-jump input{width:48px;height:28px;border:1px solid #DCD8CF;border-radius:6px;padding:0 6px;font-size:12px;text-align:center;color:#3F3A33;background:#fff;-moz-appearance:textfield}
.pg-jump input::-webkit-outer-spin-button,.pg-jump input::-webkit-inner-spin-button{-webkit-appearance:none;margin:0}
.pg-jump input:focus{outline:none;border-color:#A85828}
.pg-go{height:28px;padding:0 9px;border:1px solid #DCD8CF;border-radius:6px;background:#FBFAF6;color:#575148;font-size:11.5px;cursor:pointer;transition:all .12s}
.pg-go:hover{border-color:#A85828;color:#8A4A20;background:#F6ECE4}
.wx-tr{grid-template-columns:36px minmax(180px,1fr) 92px 116px 108px 96px 136px}
.wx-tr>span:nth-child(n+3){text-align:center;justify-content:center}
.pv-dept{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.pv-chk-cell{display:flex;align-items:center;justify-content:center;width:100%;height:100%;min-height:28px;cursor:pointer}
.pv-chk-cell input{width:16px;height:16px;accent-color:#A85828;cursor:pointer}
.pv-fname-link{cursor:pointer}
.pv-fname-link:hover .fname-body i{color:#8A4A20;text-decoration:underline}
.wx-tr.sel{background:#FDF9F4}
.pv-batch{display:flex;align-items:center;flex-wrap:wrap;gap:8px;margin:0 0 10px;padding:8px 12px;background:#FAF5EE;border:1px solid #E8DAC8;border-radius:10px;font-size:12px;color:#3F3A33}
.pv-batch-cnt b{color:#8A4A20;font-weight:600}
.pv-batch-sep{width:1px;height:16px;background:#E2D6C5}
.pv-batch-lbl{font-size:11.5px;color:#6E6961}
.pv-bact{height:26px;padding:0 10px;border:1px solid #DCD3C4;border-radius:6px;background:#fff;color:#3F3A33;font-size:11.5px;cursor:pointer;transition:all .12s}
.pv-bact:hover:not(:disabled){border-color:#B89B7A;background:#FDFBF8;color:#8A4A20}
.pv-bact:disabled{opacity:.45;cursor:not-allowed}
.pv-bact.danger{color:#A34A2A;border-color:#E8C9BF}
.pv-bact.danger:hover:not(:disabled){background:#FDF3F0;border-color:#D49B8A}
.pv-bsel{height:26px;border:1px solid #DCD3C4;border-radius:6px;padding:0 6px;font-size:11.5px;background:#fff;color:#3F3A33}
.pv-bsite{width:96px;height:26px;border:1px solid #DCD3C4;border-radius:6px;padding:0 8px;font-size:11.5px;background:#fff;color:#3F3A33}
.fname-body{min-width:0;flex:1}
.fname-body i{display:block}
.pv-tabs{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin:0 0 10px}
.pv-tab{border:1px solid #E5E0D6;background:#FBFAF6;color:#575148;border-radius:999px;padding:5px 12px;font-size:12px;line-height:1.4;cursor:pointer;display:inline-flex;align-items:center;gap:6px;transition:all .15s}
.pv-tab:hover{border-color:#D3C8B8;background:#F5F1E8;color:#2F2B26}
.pv-tab.on{background:#F6ECE4;border-color:#D8B89C;color:#8A4A20;font-weight:600}
.pv-tab.mute{color:#9A948A}
.pv-tab span{font-size:11px;color:#9A948A;font-variant-numeric:tabular-nums}
.pv-tab.on span{color:#A85828}
.pv-bar{display:flex;align-items:center;flex-wrap:wrap;gap:10px;margin:0 0 10px;font-size:12px;color:#6E6961}
.pv-crumb b{color:#3F3A33;font-weight:600}
.pv-clear{display:inline-flex;align-items:center;padding:2px 9px;border-radius:6px;border:1px solid #E8D9C6;background:#FFFDF9;font-size:11.5px;font-weight:500;color:#8A4A20;cursor:pointer;transition:all .15s}
.pv-clear:hover{background:#F6ECE4;border-color:#D4B593;color:#6E3814;text-decoration:none}
.pv-lvls{display:inline-flex;align-items:center;gap:3px;background:#F3EFE6;padding:2px;border-radius:8px;margin-left:auto}
.pv-lvls button{border:0;background:transparent;padding:3px 9px;border-radius:6px;font-size:11.5px;color:#575148;cursor:pointer;display:inline-flex;align-items:center;gap:5px;transition:all .12s}
.pv-lvls button:hover{color:#2F2B26}
.pv-lvls button.on{background:#fff;color:#2F2B26;font-weight:600;box-shadow:0 1px 2px rgba(0,0,0,.06)}
.pv-lvls button span{font-size:10.5px;color:#9A948A;font-variant-numeric:tabular-nums}
.pv-ldot{width:6px;height:6px;border-radius:50%;display:inline-block}
.pv-lvls button.ok .pv-ldot{background:#5C8B5A}
.pv-lvls button.warn .pv-ldot{background:#C2913A}
.pv-lvls button.bad .pv-ldot{background:#C0553D}
.pv-hint{font-size:11px;color:#9A948A}
.pv-cat-link{cursor:pointer}
.pv-cat-link:hover{filter:brightness(.95)}
.pv-site{width:112px;height:28px;border:1px solid #E2DDD3;border-radius:7px;padding:0 9px;font-size:12px;color:#3F3A33;background:#fff;transition:border-color .15s}
.pv-site:focus{outline:none;border-color:#A85828}
.pv-sel{position:relative}
.pv-sel-btn{height:32px;padding:0 10px 0 12px;border:1px solid #E2DDD3;border-radius:8px;background:#fff;color:#3F3A33;font-size:12px;display:inline-flex;align-items:center;gap:8px;cursor:pointer;white-space:nowrap;transition:border-color .15s,background .15s}
.pv-sel-btn.sm{height:28px;padding:0 8px 0 10px;border-radius:7px}
.pv-sel-btn:hover,.pv-sel-btn.open{border-color:#CBBBA6;background:#FDFBF8}
.pv-sel-btn svg{width:12px;height:12px;fill:none;stroke:#8A8275;stroke-width:1.5;stroke-linecap:round;stroke-linejoin:round;transition:transform .15s}
.pv-sel-btn.open svg{transform:rotate(180deg);stroke:#8A4A20}
.pv-sel-pop{position:absolute;top:calc(100% + 6px);right:0;min-width:100%;width:max-content;padding:4px;background:#fff;border:1px solid #E5DFD3;border-radius:10px;box-shadow:0 8px 24px rgba(45,35,20,.1);z-index:30;display:flex;flex-direction:column;gap:2px}
.pv-sel-pop.left{right:auto;left:0;max-height:220px;overflow-y:auto}
.pv-sel-opt{border:0;background:transparent;padding:7px 10px;border-radius:7px;font-size:12px;color:#3F3A33;text-align:left;cursor:pointer;display:flex;align-items:center;justify-content:space-between;gap:14px;white-space:nowrap;transition:background .12s,color .12s}
.pv-sel-opt:hover{background:#F6F3EC}
.pv-sel-opt.on{background:#F6ECE4;color:#8A4A20;font-weight:600}
.pv-sel-chk{font-size:11px;color:#A85828}
</style>
