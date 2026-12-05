import test from 'node:test'
import assert from 'node:assert/strict'
import { consumeSse } from '../src/api/sse.mjs'
const encoder = new TextEncoder()
function stream(chunks) {
  return new ReadableStream({ start(controller) { for (const chunk of chunks) controller.enqueue(typeof chunk === 'string' ? encoder.encode(chunk) : chunk); controller.close() } })
}
test('UTF-8 Chinese tokens and CRLF survive one-byte network chunks', async () => {
  const bytes = encoder.encode(': heartbeat\r\nevent: token\r\ndata: {"delta":"校园你好"}\r\n\r\nevent: done\r\ndata: {"answer":"完成"}\r\n\r\n')
  const events = []
  await consumeSse(stream(Array.from(bytes, byte => Uint8Array.of(byte))), (event, data) => { events.push([event, data]) })
  assert.deepEqual(events, [['token', { delta: '校园你好' }], ['done', { answer: '完成' }]])
})
test('multi-line data, comments and EOF without a blank line', async () => {
  const events = []
  await consumeSse(stream([':keepalive\n\nevent: references\ndata: [\ndata: {"chunkId":1}\ndata: ]']), (event, data) => { events.push([event, data]) })
  assert.deepEqual(events, [['references', [{ chunkId: 1 }]]])
})
test('several frames in a chunk and an empty references list', async () => {
  const events = []
  await consumeSse(stream(['event: references\ndata: []\n\nevent: token\ndata: {"delta":"A"}\n\nevent: token\ndata: {"delta":"B"}\n\n']), (event, data) => { events.push([event, data]) })
  assert.deepEqual(events, [['references', []], ['token', { delta: 'A' }], ['token', { delta: 'B' }]])
})
test('mixed SSE line endings and a CRLF split across chunks dispatch separate events', async () => {
  const chunks = ['event: token\r\ndata: {"delta":"A"}\r', '\n\nevent: token\rdata: {"delta":"B"}\r\nevent: ignored\r', '\n\r', '\nevent: done\ndata: {}\r\n\r\n']
  const events = []
  await consumeSse(stream(chunks), (event, data) => { events.push([event, data]) })
  assert.deepEqual(events, [['token', { delta: 'A' }], ['ignored', { delta: 'B' }], ['done', {}]])
})
test('consumer can stop at done without waiting for connection close', async () => {
  let canceled = false
  const body = new ReadableStream({ start(c) { c.enqueue(encoder.encode('event: done\ndata: {}\n\nevent: token\ndata: {}\n\n')) }, cancel() { canceled = true } })
  const events = []
  await consumeSse(body, event => { events.push(event); return false })
  assert.deepEqual(events, ['done']); assert.equal(canceled, true); assert.equal(body.locked, false)
})
test('malformed JSON rejects and releases the reader', async () => {
  const body = stream(['event: token\ndata: broken\n\n'])
  await assert.rejects(consumeSse(body, () => {}), /数据格式不正确/)
  assert.equal(body.locked, false)
})
test('failure callbacks reject and do not consume later frames', async () => {
  const events = []
  await assert.rejects(consumeSse(stream(['event: failure\ndata: {"message":"服务暂不可用"}\n\nevent: done\ndata: {}\n\n']), (event, data) => { events.push(event); if (event === 'failure') throw new Error(data.message) }), /服务暂不可用/)
  assert.deepEqual(events, ['failure'])
})
test('aborted reader errors propagate to caller', async () => {
  const body = new ReadableStream({ start(c) { c.error(new DOMException('Canceled', 'AbortError')) } })
  await assert.rejects(consumeSse(body, () => {}), { name: 'AbortError' })
  assert.equal(body.locked, false)
})

