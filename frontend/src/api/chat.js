import { consumeSse } from './sse.mjs'
import { API_BASE_URL, REQUEST_HEADERS } from './config'
import request from './request'

/**
 * 流式问答不使用 Axios，保持 POST + Cookie + AbortSignal。
 * 失败交由页面展示，不重复弹错误提示；不会自动创建工单或重试请求。
 * @param {string} question
 * @param {import('./types').StreamOptions} [options]
 * @returns {Promise<import('./types').AnswerResult>}
 */
export async function streamQuestion(question, options = {}) {
  return stream(`${API_BASE_URL}/chat/stream`, question, options, false)
}

/**
 * 游客问答：同一个流式协议，走公开只读通道。回答不落库，messageId 为空，
 * 因此游客拿到的回答不能直接转工单——要转人工必须先登录。
 */
export async function streamGuestQuestion(question, options = {}) {
  return stream(`${API_BASE_URL}/public/chat/stream`, question, options, true)
}

async function stream(url, question, { signal, onReferences, onToken, providerId, model } = {}, guest) {
  const payload = { question }
  if (providerId != null) payload.providerId = providerId
  if (model) payload.model = model
  const response = await fetch(url, {
    method: 'POST', credentials: 'same-origin', signal,
    headers: { ...REQUEST_HEADERS, 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify(payload)
  })
  if (!response.ok) {
    // 游客通道不会因为会话过期返回401；真收到401说明是把游客请求发到了登录接口。
    if (response.status === 401 && !guest) window.dispatchEvent(new Event('session-expired'))
    const error = await response.json().catch(() => null)
    throw new Error(error?.msg || (guest && response.status === 429 ? '游客提问次数已达上限，请登录后继续' : `问答服务不可用（${response.status}）`))
  }
  if (!response.headers.get('content-type')?.includes('text/event-stream') || !response.body) {
    throw new Error('问答服务未返回事件流，请检查后端接口或代理配置')
  }
  let result
  await consumeSse(response.body, (event, data) => {
    if (event === 'references') onReferences?.(data)
    if (event === 'token') onToken?.(data.delta)
    if (event === 'failure') throw new Error(data.message || '问答生成失败，请重试')
    if (event === 'done') {
      const missingMessage = guest ? false : data.messageId == null
      if (typeof data.answer !== 'string' || missingMessage || !Array.isArray(data.references)) {
        throw new Error('问答结果缺少 answer、messageId 或 references，请检查后端返回格式')
      }
      result = data
      return false
    }
  })
  if (!result) throw new Error(guest ? '连接中断，请重试' : '连接中断，请重试；本次未创建工单')
  return result
}

/** 已登录用户读资料覆盖范围；游客读公开只读版本（字段相同，另带 guest 标记）。 */
export function getCoverage(guest = false) {
  return request.get(guest ? '/public/chat/knowledge-status' : '/chat/knowledge-status')
}
