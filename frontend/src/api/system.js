import request from './request'

/** @returns {Promise<import('./types').SystemStatus>} */
export const getSystemStatus = () => request.get('/system/status')
/** 仅在管理员主动点击时调用，可能产生模型费用。@returns {Promise<import('./types').ModelCheckResult>} */
export const checkModels = () => request.post('/system/check-models', {}, { timeout: 150000 })
