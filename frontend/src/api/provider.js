import request from './request'

/** 获取 15 家预置大模型供应商元数据 */
export const listProviderPresets = () => request.get('/providers/presets')

/** 获取已配置供应商列表（仅含脱敏 API Key 掩码） */
export const listProviders = () => request.get('/providers')

/** 新增供应商 */
export const createProvider = payload => request.post('/providers', payload)

/** 更新供应商（apiKey 留空保持原密钥不变） */
export const updateProvider = (id, payload) => request.put(`/providers/${id}`, payload)

/** 删除供应商 */
export const deleteProvider = id => request.delete(`/providers/${id}`)

/** 设为系统默认供应商 */
export const setDefaultProvider = id => request.post(`/providers/${id}/default`, {})

/** 服务端代理自动拉取 /v1/models 或 /models */
export const fetchProviderModels = payload =>
  request.post('/providers/fetch-models', payload, { timeout: 25000, quiet: true })

/** 测试供应商连通性（最小 max_tokens 真实探活） */
export const testProvider = (id, model) =>
  request.post(`/providers/${id}/test`, model ? { model } : {}, { timeout: 30000, quiet: true })

/** 聊天页与 Agent 配置页动态读取可用供应商及全部模型（登录态 / 游客态） */
export const listAvailableModels = (guest = false) =>
  request.get(guest ? '/public/chat/models' : '/providers/available', { quiet: true })
