import { reactive, computed } from 'vue'
import request from '../api/request'

let seq = 0
const uid = () => 'a' + Date.now() + (++seq)

export const admin = reactive({
  view: 'stats',
  providerOpenAdd: false,
  filter: 'all',
  keyword: '',
  docSite: '',
  docSites: [],
  docTotal: 0,
  toasts: [],
  stats: null,
  statsLoading: false,
  statsError: '',
  tickets: [],
  loading: false,
  currentNo: null,
  kpi: {
    answers: 115, handoff: 21, solved: 17, settled: 9,
    answerDelta: '+23%', handoffRate: '18.3%', solveRate: '81.0%', hitAfter: 6
  },
  topQuestions: [
    { name: '图书馆开放时间', count: 18 },
    { name: '假期留校住宿申请', count: 14 },
    { name: '宿舍电费充值', count: 11 },
    { name: '缓考与补考安排', count: 8 },
    { name: '校园卡补办流程', count: 6 }
  ],
  handoffReasons: [
    { name: '知识库未覆盖（置信度 < 0.55）', count: 11, percent: 52, color: '#B4652F' },
    { name: '问题超出校园范围', count: 5, percent: 24, color: '#C9A47F' },
    { name: '答案被学生判定不准', count: 5, percent: 24, color: '#E0CFBB' }
  ],
  trend: [8, 12, 19, 15, 22, 26, 13],
  agents: [
    { name: '坐席 01', handled: 12, settled: 7 },
    { name: '坐席 02', handled: 7, settled: 2 },
    { name: '坐席 03', handled: 2, settled: 0 }
  ]
})

export function syncDocSites(list = []) {
  const ready = list.filter(d => d.status === 'READY')
  admin.docTotal = ready.length
  const counts = new Map()
  ready.forEach(d => {
    const key = d.sourceSite ? d.sourceSite : (d.sourceType === 'TICKET' ? '__TICKET__' : '__NONE__')
    counts.set(key, (counts.get(key) || 0) + 1)
  })
  const labelOf = key => (key === '__TICKET__' ? '工单沉淀' : key === '__NONE__' ? '未标注部门' : key)
  const rankOf = (key, label) => {
    if (key === '__TICKET__' || key === '__NONE__') return 2
    return label.includes('学院') ? 1 : 0
  }
  admin.docSites = [...counts.entries()]
    .map(([key, count]) => {
      const label = labelOf(key)
      return { key, label, count, rank: rankOf(key, label) }
    })
    .sort((a, b) => a.rank - b.rank || b.count - a.count || a.label.localeCompare(b.label, 'zh-CN'))
}

export async function loadDocSites() {
  try {
    const list = await request.get('/kb/documents', { quiet: true })
    if (Array.isArray(list)) syncDocSites(list)
  } catch { /* 忽略静默预加载失败 */ }
}

export async function loadStats(days = 7) {
  admin.statsLoading = true
  admin.statsError = ''
  try {
    admin.stats = await request.get('/admin/statistics', { params: { days }, quiet: true })
  } catch (e) {
    admin.stats = null
    admin.statsError = e?.message || '统计数据加载失败'
  } finally {
    admin.statsLoading = false
  }
}

export const currentTicket = computed(() => admin.tickets.find(t => t.no === admin.currentNo) || admin.tickets[0] || null)

const STATUS = { PENDING: 'wait', PROCESSING: 'doing', RESOLVED: 'done', CLOSED: 'closed' }
const fmt = t => (t ? String(t).slice(5, 16).replace('T', ' ') : '—')

function mapTicket(r) {
  return {
    id: r.id,
    no: r.ticketNo,
    title: r.title,
    status: STATUS[r.status] || 'wait',
    time: fmt(r.createTime),
    student: r.userId ? '用户 ' + r.userId : '学生',
    grade: '',
    source: r.source === 'AI_FALLBACK' ? '智能问答页' : '手动提交',
    confidence: 0.2,
    threshold: 0.55,
    reason: r.source === 'AI_FALLBACK' ? '置信度低于阈值，未作答' : '学生主动提交',
    question: r.content || '',
    sysReply: '',
    refs: [],
    logs: [],
    reply: '',
    settled: false,
    loaded: false,
    fresh: r.status === 'PENDING'
  }
}

export async function loadBoard() {
  admin.loading = true
  try {
    const data = await request.get('/ticket/page', { params: { page: 1, size: 100 }, quiet: true })
    const list = (data?.records || []).map(mapTicket)
    admin.tickets = list
    if (!list.find(t => t.no === admin.currentNo)) admin.currentNo = list[0]?.no || null
  } catch (e) {
    admin.tickets = []
  } finally {
    admin.loading = false
  }
}

async function loadDetail(t) {
  if (!t || t.loaded) return
  try {
    const d = await request.get(`/ticket/${t.id}`, { quiet: true })
    let ctx = {}
    try { ctx = JSON.parse(d.ticket?.contextJson || '{}') } catch { ctx = {} }
    t.question = ctx.question || d.ticket?.content || t.question
    t.sysReply = ctx.answer || ''
    if (typeof ctx.score === 'number') t.confidence = ctx.score
    t.student = d.ticket?.userId ? '用户 ' + d.ticket.userId : t.student
    t.logs = (d.records || []).map(r => ({
      at: fmt(r.createTime),
      who: r.operatorId ? '管理员' : '系统',
      text: r.content || (r.action === 'CREATE' ? '系统创建工单' : r.action)
    }))
    t.loaded = true
  } catch { /* 详情失败保留列表信息 */ }
}

export const filteredTickets = computed(() => {
  const k = admin.keyword.trim()
  return admin.tickets.filter(t => {
    const okStatus = admin.filter === 'all' || t.status === admin.filter
    const okKey = !k || t.title.includes(k) || t.no.includes(k) || t.student.includes(k)
    return okStatus && okKey
  })
})

export const statusCount = s => admin.tickets.filter(t => t.status === s).length

export const waitingTotal = computed(() => statusCount('wait'))

export function toast(text) {
  const id = uid()
  admin.toasts.push({ id, text })
  setTimeout(() => {
    const i = admin.toasts.findIndex(t => t.id === id)
    if (i >= 0) admin.toasts.splice(i, 1)
  }, 2000)
}

export function selectTicket(no) {
  admin.currentNo = no
  const t = admin.tickets.find(x => x.no === no)
  if (t) { t.fresh = false; loadDetail(t) }
}

export async function sendReply(text) {
  const t = currentTicket.value
  if (!t || !text.trim()) return false
  try {
    await request.post(`/ticket/admin/${t.id}/reply`, { content: text.trim(), resolve: true })
    const keep = t.no
    t.reply = text.trim()
    t.status = 'done'
    toast('回复已发送，工单转为已解决')
    await loadBoard()
    selectTicket(keep)
    return true
  } catch (e) {
    toast(e.message || '回复失败')
    return false
  }
}

export async function settleToKnowledge() {
  const t = currentTicket.value
  if (!t) return
  if (t.settled) { toast('该工单已沉淀'); return }
  const body = t.reply || t.sysReply
  if (!body) { toast('请先回复学生，再沉淀内容'); return }
  try {
    await request.post(`/ticket/admin/${t.id}/deposit`, {
      title: t.title, content: body, confirmed: true
    })
    t.settled = true
    t.settledAt = '刚刚'
    toast('已沉淀到知识库，后续同类问题可直接命中')
  } catch (e) {
    toast(e.message || '沉淀失败')
  }
}

export async function markDone() {
  const t = currentTicket.value
  if (!t) return
  try {
    await request.post(`/ticket/admin/${t.id}/reply`, { content: '已处理完成。', resolve: true })
    const keep = t.no
    toast('已标记为已解决')
    await loadBoard()
    selectTicket(keep)
  } catch (e) {
    toast(e.message || '操作失败')
  }
}

export async function transfer() {
  const t = currentTicket.value
  if (!t) return
  try {
    await request.post(`/ticket/admin/${t.id}/start`)
    const keep = t.no
    t.status = 'doing'
    toast('已接手，工单转为处理中')
    await loadBoard()
    selectTicket(keep)
  } catch (e) {
    toast(e.message || '操作失败')
  }
}

export function closeTicket() {
  toast('请在工单详情中使用回复并解决')
}
