<template>
  <div class="wx-tkpage">
    <div v-if="!state.tickets.length" style="padding: 60px 0; text-align: center; color: #9C958B; font-size: 12.5px; line-height: 1.9">
      还没有工单<br />遇到答不上来的问题，系统会自动帮你转成工单
    </div>

    <div
      v-for="t in state.tickets"
      :key="t.no"
      class="wx-tk"
      @click="toggle(t)"
    >
      <div class="r1">
        <span class="wx-dot" :class="t.status"></span>
        <h3>
          <i v-if="t.fresh" class="wx-newdot"></i>{{ t.title }}
        </h3>
        <span class="no">{{ t.no }}</span>
      </div>
      <div class="p">{{ t.summary }}</div>
      <div class="m">
        <span class="wx-st" :class="t.status">{{ label(t.status) }}</span>
        <span>{{ t.time }}</span>
        <span>{{ t.from }}</span>
        <span style="margin-left: auto">查看详情 ⌄</span>
      </div>

      <div v-if="sessionOf(t)" class="wx-src" @click.stop="loadSession(sessionOf(t).id)">
        <span>关联对话：{{ sessionOf(t).title }}</span>
        <span v-if="sessionOf(t).star" class="star">★ 已收藏</span>
      </div>

      <div v-if="opened[t.no]" class="wx-det" @click.stop>
        <div class="lab">我的提问</div>
        <p>{{ t.q }}</p>
        <div v-if="t.a" class="ans">
          <div class="lab">管理员回复</div>
          <p>{{ t.a }}</p>
        </div>
        <div class="wx-ops">
          <button class="wx-btn" @click="copy(t)">复制工单号</button>
          <button v-if="t.status === 'wait'" class="wx-btn" @click="closeTicket(t)">关闭工单</button>
          <button v-if="t.canRate" class="wx-btn p" @click="openRate(t)">评价处理结果</button>
          <span v-else-if="t.rating" class="wx-rated">已评价 {{ '★'.repeat(t.rating) }}</span>
        </div>
      </div>
    </div>
  </div>
  <Teleport to="body">
    <div v-if="rating" class="wx-mask" @click.self="rating = null">
      <div class="wx-dialog" style="width: 440px">
        <div class="wx-dh">评价处理结果<span class="x" @click="rating = null">×</span></div>
        <div class="wx-db">
          <p style="font-size: 12.5px; line-height: 1.9; color: #4A453E">
            你的评价用于改进服务质量，只统计分数，不会公开给其他学生。
          </p>
          <div class="wx-stars">
            <span
              v-for="n in 5"
              :key="n"
              class="st"
              :class="{ on: n <= (ratingForm.rating || 0) }"
              @click="ratingForm.rating = n"
            >★</span>
          </div>
          <textarea v-model="ratingForm.comment" class="wx-ta" style="margin-top: 12px" placeholder="补充说明（选填）"></textarea>
        </div>
        <div class="wx-df">
          <button class="wx-btn" @click="rating = null">取消</button>
          <button class="wx-btn p" :disabled="!ratingForm.rating" @click="submitRate">提交评价</button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { state, loadSession, closeTicket, markTicketRead, loadTickets, toast } from '../../composables/useWorkspace'
import { rateTicket } from '../../api/ticket'

const opened = reactive({})

const LABEL = { wait: '待处理', doing: '处理中', done: '已解决', closed: '已关闭' }
const label = s => LABEL[s] || s

const sessionOf = t => state.sessions.find(s => s.id === t.sessionId) || null

function toggle(t) {
  opened[t.no] = !opened[t.no]
  if (opened[t.no]) markTicketRead(t)
}

const rating = ref(null)
const ratingForm = reactive({ rating: 0, comment: '' })

function openRate(t) {
  rating.value = t
  ratingForm.rating = 0
  ratingForm.comment = ''
}

async function submitRate() {
  if (!ratingForm.rating) return
  try {
    await rateTicket(rating.value.id, { rating: ratingForm.rating, comment: ratingForm.comment })
    toast('评价已提交，感谢反馈')
    rating.value = null
    await loadTickets()
  } catch (e) {
    toast(e.message || '提交失败')
  }
}

function copy(t) {
  if (navigator.clipboard) {
    navigator.clipboard.writeText(t.no).then(() => toast('工单号已复制')).catch(() => toast(t.no))
  } else {
    toast(t.no)
  }
}
</script>
