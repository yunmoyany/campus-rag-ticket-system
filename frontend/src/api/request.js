import axios from 'axios'
import { ElMessage } from 'element-plus'
import { API_BASE_URL, REQUEST_HEADERS } from './config'
const request = axios.create({
  baseURL: API_BASE_URL, timeout: 90000, withCredentials: true,
  headers: REQUEST_HEADERS
})
request.interceptors.response.use(res => {
  if (res.data?.code === 200) return res.data.data
  const message = res.data?.msg || '请求失败'
  if (!res.config.quiet) ElMessage.error(message)
  return Promise.reject(new Error(message))
}, err => {
  const message = err.response?.data?.msg || (err.code === 'ECONNABORTED' ? '请求超时，请稍后重试' : '连接失败，请检查后端服务')
  if (!err.config?.quiet) ElMessage.error(message)
  if (err.response?.status === 401 && !err.config?.quiet) window.dispatchEvent(new Event('session-expired'))
  return Promise.reject(new Error(message))
})
export default request

