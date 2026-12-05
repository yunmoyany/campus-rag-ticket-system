// 认证 Cookie 与接口均走同源 /api；开发时由 Vite 代理到后端。
export const API_BASE_URL = '/api'
export const REQUEST_HEADERS = { 'X-Requested-With': 'CampusQA' }
