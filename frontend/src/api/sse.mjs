/**
 * 消费 UTF-8 SSE。处理跨网络分片字符、CRLF、注释、多行 data 和无尾空行。
 * onEvent 返回 false 时停止并取消读取；调用方负责判定业务 done。
 * @param {ReadableStream<Uint8Array>} body
 * @param {(event: string, data: unknown) => boolean | void} onEvent
 */
export async function consumeSse(body, onEvent) {
  const reader = body.getReader()
  const decoder = new TextDecoder()
  let buffer = '', lines = [], stopped = false
  const dispatch = frame => {
    let event = 'message'
    const data = []
    for (const line of frame.split(/\r\n|\r|\n/)) {
      if (line.startsWith(':')) continue
      const colon = line.indexOf(':')
      const field = colon < 0 ? line : line.slice(0, colon)
      let value = colon < 0 ? '' : line.slice(colon + 1)
      if (value.startsWith(' ')) value = value.slice(1)
      if (field === 'event') event = value
      if (field === 'data') data.push(value)
    }
    if (!data.length) return
    const raw = data.join('\n')
    let value
    try { value = JSON.parse(raw) } catch { throw new Error('问答服务返回的数据格式不正确，请重试') }
    stopped = onEvent(event, value) === false
  }
  try {
    while (!stopped) {
      const { value, done } = await reader.read()
      buffer += decoder.decode(value, { stream: !done })
      let boundary
      while (!stopped && (boundary = /\r\n|\r|\n/.exec(buffer))) {
        // A CR at the end of a network chunk may be the first half of CRLF.
        if (!done && boundary[0] === '\r' && boundary.index === buffer.length - 1) break
        const line = buffer.slice(0, boundary.index)
        buffer = buffer.slice(boundary.index + boundary[0].length)
        if (line === '') {
          if (lines.length) dispatch(lines.join('\n'))
          lines = []
        } else {
          lines.push(line)
        }
      }
      if (done) {
        if (!stopped && buffer) lines.push(buffer)
        if (!stopped && lines.length) dispatch(lines.join('\n'))
        break
      }
    }
  } finally {
    try { await reader.cancel() } catch { /* 流可能已经被 AbortSignal 中止。 */ }
    reader.releaseLock()
  }
}
