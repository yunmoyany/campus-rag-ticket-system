import { reactive, computed, ref } from 'vue'
import request from '../api/request'
import { streamQuestion, streamGuestQuestion } from '../api/chat'
import { listAvailableModels } from '../api/provider'
import { auth } from '../auth'
import {
  buildLocalWayfindingAnswer,
  detectMapIntent,
  findShortestPath,
  getPlaceById
} from '../utils/campusMapRouter'

const KB = [
  {
    keys: ['图书馆', '开放', '借阅', '自习', '阅览'],
    answer: '图书馆阅览区的周末开放时间为周六 9:00—17:00，周日 10:00—16:00，与工作日的 8:20—21:30 不同；借阅台办理时间统一为 8:30—17:00。寒暑假及法定节假日的开放安排会另行通知。',
    file: '【武汉文理学院公开资料】图书馆阅览区周末开放时间.txt',
    snip: '……阅览区周末开放时间为周六 9:00—17:00，周日 10:00—16:00，请提前在官网查询当日安排，以馆内公告为准……',
    hl: '周六 9:00—17:00，周日 10:00—16:00',
    size: '2.4 KB',
    date: '11-18',
    full: [
      '第一章　开放时间',
      '阅览区开放时间：周一至周五 8:20—21:30；周六 9:00—17:00，周日 10:00—16:00。',
      '借阅台办理时间：每日 8:30—17:00，中午不休息。',
      '寒暑假及法定节假日的开放安排另行通知，请提前在官网查询当日安排，以馆内公告为准。',
      '第二章　入馆须知',
      '入馆需刷校园卡，不得携带食品饮料进入阅览区；离馆时请带走个人物品，闭馆前 15 分钟开始清场。'
    ]
  },
  {
    keys: ['电费', '宿舍', '充值', '水电'],
    answer: '宿舍电费通过「校园一卡通」线上充值：进入一卡通小程序选择「电费缴纳」，输入楼栋与房间号即可。充值后约 5 分钟到账，若未到账可前往后勤服务中心核查。',
    file: '【武汉文理学院公开资料】宿舍水电与缴费方式.txt',
    snip: '……电费充值为线上办理，通过一卡通小程序缴纳，到账时间约为 5 分钟……',
    hl: '通过一卡通小程序缴纳',
    size: '1.8 KB',
    date: '11-16',
    full: [
      '一、缴费方式',
      '宿舍电费通过校园一卡通线上缴纳：进入一卡通小程序，选择「电费缴纳」，输入楼栋号与房间号后确认支付。',
      '充值后约 5 分钟到账，可在小程序内查询余额与缴费记录。',
      '二、异常处理',
      '若超过 30 分钟仍未到账，请携缴费凭证至后勤服务中心核查，工作日 8:30—17:00 受理。'
    ]
  },
  {
    keys: ['缓考', '补考', '考试', '请假'],
    answer: '缓考申请需提交三项材料：缓考申请表（教务系统下载）、二级甲等以上医院证明或相关事由证明、辅导员签字确认。材料交至教务处 305，受理时间为每学期第 15 周前。',
    file: '【武汉文理学院公开资料】缓考与补考办理流程.txt',
    snip: '……缓考申请材料包括申请表、证明材料与辅导员签字，提交至教务处……',
    hl: '缓考申请表',
    size: '3.1 KB',
    date: '11-12',
    full: [
      '一、申请条件',
      '因疾病或其他不可抗力无法参加考试的，可申请缓考。',
      '二、所需材料',
      '1. 缓考申请表（教务系统下载打印）；2. 二级甲等以上医院证明或相关事由证明；3. 辅导员签字确认。',
      '三、受理时间',
      '材料交至教务处 305，受理截止为每学期第 15 周，逾期不再受理。'
    ]
  }
]

const DOCS = [
  '图书馆阅览区周末开放时间.txt', '图书馆阅览区管理规定.pdf', '关于调整图书馆阅览区开放时间的通知.doc',
  '图书馆阅览区设施维护记录.xlsx', '学校概况.txt', '院系与专业.txt', '学籍与注册.txt', '专升本与招生.txt',
  '宿舍水电与缴费方式.txt', '缓考与补考办理流程.txt', '校园卡补办指南.doc', '奖学金评定办法.pdf',
  '学生宿舍管理规定.pdf', '校园网使用说明.txt', '勤工助学岗位说明.doc', '实验室安全守则.pdf', '学生手册 2026.pdf'
]

let seq = 0
const uid = () => 'id' + Date.now() + (++seq)

export const state = reactive({
  view: 'chat',
  currentId: null,
  sidebar: true,
  docsExpanded: false,
  source: null,
  toasts: [],
  sessions: [],
  tickets: [],
  sessionsLoaded: false,
  busy: false,
  ticketsLoaded: false
})

/** 动态读取的可用模型供应商目录（无硬编码模型名；未指定时默认跟随后端配置的默认供应商模型） */
export const modelCatalog = reactive({
  loaded: false,
  configured: false,
  hasDbProviders: false,
  demo: false,
  defaultProviderId: null,
  defaultProviderName: '',
  defaultProviderType: '',
  defaultModel: '',
  providers: []
})

export const selectedModel = reactive({
  providerId: null,
  model: ''
})

export async function loadAvailableModels() {
  try {
    const data = await listAvailableModels(!auth.user)
    modelCatalog.configured = !!data?.configured
    modelCatalog.hasDbProviders = !!data?.hasDbProviders
    modelCatalog.demo = !!data?.demo
    modelCatalog.defaultProviderId = data?.defaultProviderId ?? null
    modelCatalog.defaultProviderName = data?.defaultProviderName || ''
    modelCatalog.defaultProviderType = data?.defaultProviderType || ''
    modelCatalog.defaultModel = data?.defaultModel || ''
    modelCatalog.providers = Array.isArray(data?.providers) ? data.providers : []
    // 若先前选中的供应商或模型已停用/移除，自动回退为跟随默认模型
    if (selectedModel.providerId != null) {
      const hit = modelCatalog.providers.find(p => p.id === selectedModel.providerId)
      if (!hit || (selectedModel.model && !hit.models.includes(selectedModel.model))) {
        selectedModel.providerId = null
        selectedModel.model = ''
      }
    }
  } catch {
    modelCatalog.providers = []
  } finally {
    modelCatalog.loaded = true
  }
}

export const docs = DOCS

/** 学生端右栏资料：来自后端真实知识库，而非前端写死的演示数组。 */
export const publicDocs = ref([])
export const docsLoaded = ref(false)

export async function loadPublicDocs() {
  try {
    publicDocs.value = await request.get('/kb/public/documents', { quiet: true })
  } catch {
    publicDocs.value = []
  } finally {
    docsLoaded.value = true
  }
}

export const docPreview = ref(null)
let docPreviewReqId = 0

export async function openPublicDoc(doc) {
  const reqId = ++docPreviewReqId
  docPreview.value = {
    id: doc.id,
    fileName: doc.fileName,
    sourceSite: doc.sourceSite || '',
    categoryLabel: doc.categoryLabel || '',
    visibility: doc.visibility || 'PUBLIC',
    hasPdf: !!doc.hasPdf,
    chunks: [],
    loading: true,
    error: ''
  }
  try {
    const chunks = await request.get(`/kb/public/documents/${doc.id}/chunks`, { quiet: true })
    if (reqId !== docPreviewReqId || !docPreview.value) return
    docPreview.value = { ...docPreview.value, chunks, loading: false, error: '' }
  } catch {
    if (reqId !== docPreviewReqId || !docPreview.value) return
    docPreview.value = { ...docPreview.value, chunks: [], loading: false, error: '登录后可查看原文' }
  }
}
export const kb = KB

/** 加载当前登录用户自己的会话历史（后端按 user_id 过滤）。 */
export async function loadSessions() {
  try {
    const rows = await request.get('/chat/sessions', { quiet: true })
    state.sessions = (rows || []).map(r => ({
      id: String(r.id),
      title: r.title || '未命名对话',
      time: String(r.updateTime || r.createTime || '').slice(5, 16).replace('T', ' '),
      star: !!r.star,
      archived: !!r.archived,
      msgs: [],
      loaded: false
    }))
  } catch {
    state.sessions = []
  } finally {
    state.sessionsLoaded = true
  }
}

/** 打开历史会话时再拉消息，避免一次性把所有正文读进内存。 */
export async function loadSessionMessages(id) {
  const s = state.sessions.find(x => x.id === String(id))
  if (!s || s.loaded) return
  // 本地新开的会话只存在于内存（问答尚未接后端），不要去后端查，否则会把自己的消息清空
  if (!/^\d+$/.test(String(id))) { s.loaded = true; return }
  try {
    const rows = await request.get(`/chat/sessions/${id}/messages`, { quiet: true })
    const list = rows || []
    s.msgs = list.map((m, idx) => {
      const prevUser = idx > 0 && list[idx - 1]?.role === 'user' ? list[idx - 1].content : ''
      return {
        role: m.role === 'user' ? 'user' : 'ai',
        text: m.content,
        question: m.role === 'user' ? '' : prevUser,
        shown: null,
        score: m.score
      }
    })
    s.loaded = true
  } catch {
    s.msgs = []
  }
}

/** 加载当前用户的工单（后端同样按身份过滤）。 */
export async function loadTickets() {
  try {
    const data = await request.get('/ticket/page', { params: { page: 1, size: 50 }, quiet: true })
    const STATUS = { PENDING: 'wait', PROCESSING: 'doing', RESOLVED: 'done', CLOSED: 'closed' }
    state.tickets = (data?.records || []).map(t => ({
      id: t.id,
      rating: t.rating ?? null,
      ratedAt: t.ratedAt || null,
      no: t.ticketNo,
      title: t.title,
      status: STATUS[t.status] || 'wait',
      time: String(t.createTime || '').slice(5, 16).replace('T', ' '),
      from: t.source === 'AUTO' ? '智能问答页' : '手动提交',
      q: t.content || '',
      a: '',
      summary: t.status === 'RESOLVED' ? '管理员已回复并解决。' : '等待管理员处理。',
      canRate: (t.status === 'RESOLVED' || t.status === 'CLOSED') && !t.ratedAt,
      sessionId: null,
      fresh: false
    }))
  } catch {
    state.tickets = []
  } finally {
    state.ticketsLoaded = true
  }
}

export const activeSession = computed(() => state.sessions.find(s => s.id === state.currentId) || null)
export const visibleSessions = computed(() => state.sessions.filter(s => !s.archived))
export const archivedSessions = computed(() => state.sessions.filter(s => s.archived))
export const waitingCount = computed(() => state.tickets.filter(t => t.status === 'wait').length)
export const unreadCount = computed(() => state.tickets.filter(t => t.fresh).length)

export function toast(text) {
  const id = uid()
  state.toasts.push({ id, text })
  setTimeout(() => {
    const i = state.toasts.findIndex(t => t.id === id)
    if (i >= 0) state.toasts.splice(i, 1)
  }, 2000)
}

export function findDoc(name) {
  if (/图书馆|阅览|借阅/.test(name)) return KB[0]
  if (/宿舍|水电|电费/.test(name)) return KB[1]
  if (/缓考|补考|考试/.test(name)) return KB[2]
  return null
}

function stream(msg, text, done) {
  msg.shown = ''
  let i = 0
  const timer = setInterval(() => {
    i += 3
    msg.shown = text.slice(0, i)
    if (i >= text.length) {
      clearInterval(timer)
      msg.shown = null
      done && done()
    }
  }, 16)
}

export async function ask(text) {
  const q = String(text || '').trim()
  if (!q || state.busy) return
  state.view = 'chat'
  state.busy = true

  let s = activeSession.value
  if (!s) {
    s = reactive({ id: uid(), title: q.slice(0, 20), time: '刚刚', star: false, archived: false, msgs: [], loaded: true })
    state.sessions.unshift(s)
    state.currentId = s.id
  }

  s.msgs.push({ role: 'user', text: q })
  const msg = reactive({ role: 'ai', shown: '', answer: '', refs: [], demo: false, error: false, key: null, messageId: null, question: q })
  s.msgs.push(msg)

  const routeIntent = detectMapIntent(q)

  try {
    const send = auth.user ? streamQuestion : streamGuestQuestion
    const res = await send(q, {
      providerId: selectedModel.providerId,
      model: selectedModel.model || undefined,
      onToken: delta => { msg.answer += delta; msg.shown = msg.answer },
      onReferences: refs => { msg.refs = Array.isArray(refs) ? refs : [] }
    })
    // done 事件带回完整结果，以它为准（demo 模式可能不逐字推送）
    msg.answer = res.answer || msg.answer
    msg.shown = null
    msg.refs = res.references || msg.refs
    msg.demo = !!res.demo
    msg.usedModel = res.usedModel || ''
    msg.usedProviderName = res.usedProviderName || ''
    msg.messageId = res.messageId ?? null
    // 若知识库未覆盖纯校内问路问题，则以静态路网指引补充完整回答
    if (routeIntent?.mode === 'route' && (res.fallback || !msg.refs?.length)) {
      const route = findShortestPath(routeIntent.originId, routeIntent.targetId)
      const targetPlace = getPlaceById(routeIntent.targetId)
      const localText = buildLocalWayfindingAnswer(route, targetPlace)
      if (localText) {
        msg.answer = localText
        msg.mapGuideOnly = true
      }
    }
    // 后端已落库，把本地临时 id 换成真实 sessionId，历史记录才能对上
    if (res.sessionId && !/^\d+$/.test(String(s.id))) {
      s.id = String(res.sessionId)
      state.currentId = s.id
    }
    s.time = '刚刚'
  } catch (e) {
    if (routeIntent?.mode === 'route') {
      const route = findShortestPath(routeIntent.originId, routeIntent.targetId)
      const targetPlace = getPlaceById(routeIntent.targetId)
      const localText = buildLocalWayfindingAnswer(route, targetPlace)
      if (localText) {
        msg.answer = localText
        msg.shown = null
        msg.error = false
        msg.mapGuideOnly = true
        s.time = '刚刚'
        return
      }
    }
    msg.answer = e?.message || '问答服务暂时不可用，请稍后重试'
    msg.shown = null
    msg.error = true
  } finally {
    state.busy = false
  }
}

export function addTicket(title, q, sessionId) {
  const n = state.tickets.filter(t => t.no.startsWith('T-20261119')).length + 7
  const no = 'T-20261119-' + String(n).padStart(3, '0')
  state.tickets.unshift({
    no, title, status: 'wait', time: '刚刚', from: '智能问答页',
    q, a: '', summary: '知识库未覆盖，已转人工处理，预计 1 个工作日内回复。',
    sessionId: sessionId || state.currentId, fresh: true
  })
  return no
}

export function newChat() {
  state.currentId = null
  state.view = 'chat'
  toast('已开始新对话')
}

export function loadSession(id) {
  state.currentId = id
  state.view = 'chat'
  loadSessionMessages(id)
}

export async function toggleStar(s) {
  const next = !s.star
  s.star = next
  if (/^\d+$/.test(String(s.id))) {
    try {
      await request.patch(`/chat/sessions/${s.id}`, { star: next }, { quiet: true })
    } catch {
      s.star = !next
      throw new Error('收藏失败，请稍后重试')
    }
  }
}

export async function archiveSession(s) {
  s.archived = true
  if (state.currentId === s.id) state.currentId = null
  toast('已归档，可在列表底部恢复')
  if (/^\d+$/.test(String(s.id))) {
    request.patch(`/chat/sessions/${s.id}`, { archived: true }, { quiet: true }).catch(() => {})
  }
}

export async function restoreSession(s) {
  s.archived = false
  toast('已恢复到最近对话')
  if (/^\d+$/.test(String(s.id))) {
    request.patch(`/chat/sessions/${s.id}`, { archived: false }, { quiet: true }).catch(() => {})
  }
}

export async function removeSession(s) {
  const i = state.sessions.findIndex(x => x.id === s.id)
  if (i >= 0) state.sessions.splice(i, 1)
  if (state.currentId === s.id) state.currentId = null
  if (/^\d+$/.test(String(s.id))) {
    try {
      await request.delete(`/chat/sessions/${s.id}`, { quiet: true })
    } catch {
      toast('删除失败，请刷新后重试')
      return
    }
  }
  toast('对话已删除')
}

export function exportSession(s) {
  if (!s || !s.msgs.length) { toast('当前没有可导出的内容'); return }
  const lines = ['# ' + s.title, '']
  s.msgs.forEach(m => {
    if (m.role === 'user') lines.push('**我**：' + m.text, '')
    else if (m.role === 'ai') {
      const k = KB[m.key]
      lines.push('**知校园助手**：' + k.answer, '', '来源：' + k.file, '')
    } else lines.push('**知校园助手**：' + m.text, '')
  })
  const blob = new Blob([lines.join('\n')], { type: 'text/markdown;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = s.title + '.md'
  a.click()
  setTimeout(() => URL.revokeObjectURL(a.href), 1000)
  toast('已导出为 Markdown')
}

export function openSource(item) {
  state.source = item
}

export function closeSource() {
  state.source = null
}



export async function closeTicket(t) {
  if (!t?.id) { toast('该工单暂不支持关闭'); return }
  try {
    await request.post(`/ticket/${t.id}/close`, {}, { quiet: true })
    t.status = 'closed'
    t.summary = '已由你关闭，不再跟踪处理进度。'
    toast('工单已关闭')
    await loadTickets()
  } catch (e) {
    toast(e.message || '关闭失败')
  }
}

export function markTicketRead(t) {
  if (t.fresh) t.fresh = false
}
