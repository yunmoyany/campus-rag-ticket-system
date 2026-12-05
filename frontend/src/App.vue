<template>
  <router-view />
</template>
<script setup>
import { onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { auth } from './auth'

const router = useRouter()

// 会话过期：公开页面（智能问答）直接降级为游客浏览，其余页面回登录页。
function expired() {
  auth.user = null
  if (!router.currentRoute.value.meta.public) router.replace('/login')
}

onMounted(() => window.addEventListener('session-expired', expired))
onUnmounted(() => window.removeEventListener('session-expired', expired))
</script>
