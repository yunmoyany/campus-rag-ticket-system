import { reactive } from 'vue'
import * as authApi from './api/auth'
export const auth = reactive({ user: null, demo: false, localEmbedding: false, initialized: false })
let initialization
export async function initialize() {
  if (auth.initialized) return
  if (!initialization) initialization = (async () => {
    try {
      const info = await authApi.getAuthInfo()
      auth.demo = info.demo
      auth.localEmbedding = info.localEmbedding
      try { auth.user = await authApi.getCurrentUser() } catch { auth.user = null }
      auth.initialized = true
    } finally { initialization = null }
  })()
  return initialization
}
export async function login(username, password, remember = false) {
  auth.user = await authApi.login({ username, password, remember })
  auth.initialized = true
}
export async function logout() {
  await authApi.logout()
  auth.user = null
}


