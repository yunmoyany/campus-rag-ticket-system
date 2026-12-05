<template>
  <div class="wx-hist">
    <div
      v-for="s in visible"
      :key="s.id"
      class="wx-ci"
      :class="{ on: s.id === state.currentId, star: s.star }"
      @click="loadSession(s.id)"
    >
      <span class="st">★</span>
      <span class="t" :title="s.title">{{ s.title }}</span>
      <span class="d">{{ s.time }}</span>
      <span class="wx-ci-acts" @click.stop>
        <button
          type="button"
          class="wx-ci-act"
          :class="{ starred: s.star }"
          :title="s.star ? '取消收藏' : '收藏对话'"
          @click="toggleStar(s)"
        >
          <svg viewBox="0 0 16 16" :fill="s.star ? 'currentColor' : 'none'" stroke="currentColor" stroke-width="1.4" stroke-linejoin="round">
            <path d="M8 1.9l1.85 3.75 4.14.6-3 2.92.71 4.12L8 11.34l-3.7 1.95.71-4.12-3-2.92 4.14-.6z" />
          </svg>
        </button>
        <button type="button" class="wx-ci-act" title="归档对话" @click="archiveSession(s)">
          <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round">
            <rect x="2" y="2.8" width="12" height="3" rx="1" />
            <path d="M3.2 5.8v6.4a1.2 1.2 0 0 0 1.2 1.2h7.2a1.2 1.2 0 0 0 1.2-1.2V5.8" />
            <path d="M6.4 8.6h3.2" />
          </svg>
        </button>
        <button type="button" class="wx-ci-act danger" title="删除对话" @click="confirming = s">
          <svg viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round">
            <path d="M2.8 4.4h10.4M6 2.6h4M4.4 4.4l.6 8.2a1.2 1.2 0 0 0 1.2 1.1h3.6a1.2 1.2 0 0 0 1.2-1.1l.6-8.2" />
          </svg>
        </button>
      </span>
    </div>

    <div v-if="state.sessionsLoaded && !visible.length" class="wx-histempty">
      {{ auth.user ? '还没有提问记录' : '登录后可查看历史对话' }}
    </div>

    <div v-if="archived.length" class="wx-arch" @click="archiveOpen = true">
      已归档 {{ archived.length }} →
    </div>
  </div>

  <Teleport to="body">
    <div v-if="archiveOpen" class="wx-mask" @click.self="archiveOpen = false">
      <div class="wx-dialog" style="width: 460px">
        <div class="wx-dh">已归档对话<span class="x" @click="archiveOpen = false">×</span></div>
        <div class="wx-db">
          <div v-for="s in archived" :key="s.id" class="wx-fl" style="cursor: default">
            <span class="dname">{{ s.title }}</span>
            <button type="button" class="wx-arch-act" @click="restoreSession(s)">恢复</button>
            <button type="button" class="wx-arch-act danger" @click="confirming = s">删除</button>
          </div>
          <div v-if="!archived.length" style="color: #9C958B; font-size: 12.5px">暂无归档对话</div>
        </div>
        <div class="wx-df"><button class="wx-btn" @click="archiveOpen = false">关闭</button></div>
      </div>
    </div>

    <div v-if="confirming" class="wx-mask" @click.self="confirming = null">
      <div class="wx-dialog" style="width: 420px">
        <div class="wx-dh">删除对话<span class="x" @click="confirming = null">×</span></div>
        <div class="wx-db">
          <p style="font-size: 12.5px; line-height: 1.8; color: #4A453E">
            删除「<b>{{ confirming.title }}</b>」后无法恢复，确定删除吗？
          </p>
        </div>
        <div class="wx-df">
          <button class="wx-btn" @click="confirming = null">取消</button>
          <button class="wx-btn p" @click="doRemove">删除</button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<script setup>
import { ref } from 'vue'
import { auth } from '../../auth'
import {
  state, visibleSessions, archivedSessions, loadSession,
  toggleStar, archiveSession, restoreSession, removeSession
} from '../../composables/useWorkspace'

const visible = visibleSessions
const archived = archivedSessions

const archiveOpen = ref(false)
const confirming = ref(null)

function doRemove() {
  removeSession(confirming.value)
  confirming.value = null
  archiveOpen.value = false
}
</script>
