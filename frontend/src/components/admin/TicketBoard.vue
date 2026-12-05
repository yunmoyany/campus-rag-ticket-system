<template>
  <div class="wx-board">
    <div class="wx-bhead">
      <h2>工单工作台</h2>
      <span class="cnt">{{ admin.tickets.length }} 单</span>
      <div class="wx-btabs">
        <span
          v-for="f in filters"
          :key="f.key"
          :class="{ on: admin.filter === f.key }"
          @click="admin.filter = f.key"
        >
          {{ f.label }}<em>{{ f.count }}</em>
        </span>
      </div>
      <input v-model="admin.keyword" class="wx-bsrch" placeholder="搜索问题、编号或学生" />
    </div>

    <div class="wx-bcols">
      <div class="wx-blist">
        <div
          v-for="t in filtered"
          :key="t.no"
          class="wx-li"
          :class="{ on: t.no === admin.currentNo }"
          @click="selectTicket(t.no)"
        >
          <div class="l1">
            <i class="wx-dot" :class="t.status"></i>
            <span class="tt">{{ t.title }}</span>
            <i v-if="t.fresh" class="wx-newdot"></i>
          </div>
          <div class="l2">
            <span>{{ t.no }}</span>
            <span class="cf">置信度 {{ t.confidence.toFixed(2) }}</span>
            <span class="tm">{{ t.time }}</span>
          </div>
        </div>
        <div v-if="!filtered.length" class="wx-empty2">没有符合条件的工单</div>
      </div>

      <div v-if="t" class="wx-bdet">
        <div class="wx-dh2">
          <div class="r1">
            <span class="no">{{ t.no }}</span>
            <h3>{{ t.title }}</h3>
            <div class="btns">
              <button class="wx-btn" @click="transfer">转交</button>
              <button class="wx-btn" @click="markDone">标记已解决</button>
              <button class="wx-btn p" @click="depositOpen = true">沉淀到知识库</button>
            </div>
          </div>
          <div class="r2">
            <span class="wx-st" :class="t.status">{{ label(t.status) }}</span>
            <span class="wx-tag2">{{ t.reason }}</span>
            <span v-if="t.settled" class="wx-tag2 ok">已沉淀 {{ t.settledAt }}</span>
          </div>
        </div>

        <div class="wx-db2">
          <div class="wx-grid4">
            <div><div class="k">提问学生</div><div class="v">{{ t.student }} · {{ t.grade }}</div></div>
            <div><div class="k">来源</div><div class="v">{{ t.source }}</div></div>
            <div><div class="k">提问时间</div><div class="v">{{ t.time }}</div></div>
            <div><div class="k">检索置信度</div><div class="v warn">{{ t.confidence.toFixed(2) }} / 阈值 {{ t.threshold.toFixed(2) }}</div></div>
          </div>

          <div class="wx-sec">原始问答记录</div>
          <div class="wx-qa2">
            <div class="q"><b>学生提问：</b>{{ t.question }}</div>
            <div class="a">
              <span class="pill">系统拒答</span>
              <span>{{ t.sysReply }}</span>
            </div>
          </div>

          <div class="wx-sec">参考知识（按相似度）</div>
          <div v-if="t.refs.length" class="wx-refs">
            <div v-for="r in t.refs" :key="r.name" class="wx-ref">
              <span class="sc" :class="{ low: r.score < t.threshold }">{{ r.score.toFixed(2) }}</span>
              <span class="tx">{{ r.name }}</span>
            </div>
            <div class="wx-hint2">低于阈值 {{ t.threshold.toFixed(2) }} 的条目未用于自动作答，仅供人工参考</div>
          </div>
          <div v-else class="wx-hint2">本次检索未命中任何资料</div>

          <div class="wx-sec">处理记录</div>
          <div class="wx-tl">
            <div v-for="(l, i) in t.logs" :key="i" class="row">
              <i class="dot" :class="{ hi: i === t.logs.length - 1 }"></i>
              <div class="c">
                <span class="who">{{ l.who }}</span>
                <span class="at">{{ l.at }}</span>
                <p>{{ l.text }}</p>
              </div>
            </div>
          </div>
        </div>

        <div v-if="!t" class="wx-tempty" style="flex: 1; display: flex; align-items: center; justify-content: center">
          选择左侧一条工单查看详情
        </div>

        <div v-if="t" class="wx-reply">
          <textarea v-model="draft" placeholder="回复学生：说明办理方式、所需材料或后续安排…"></textarea>
          <div class="rbot">
            <span>回复后工单状态转为「已解决」</span>
            <button class="wx-btn" @click="draft = ''">清空</button>
            <button class="wx-btn p" @click="send">发送回复</button>
          </div>
        </div>
      </div>
    </div>

    <Teleport to="body">
      <div v-if="depositOpen" class="wx-mask" @click.self="depositOpen = false">
        <div class="wx-dialog" style="width: 500px">
          <div class="wx-dh">沉淀到知识库<span class="x" @click="depositOpen = false">×</span></div>
          <div class="wx-db">
            <p style="font-size: 12.5px; line-height: 1.9; color: #4A453E">
              这段内容会作为公开资料入库，后续同类问题将优先命中它。入库前请确认不含学生姓名、学号、联系方式等个人信息。
            </p>
            <div class="wx-deposit-preview">{{ t?.reply || t?.sysReply || '（暂无内容，请先回复学生）' }}</div>
            <label class="wx-check">
              <input v-model="depositConfirmed" type="checkbox" />
              已去除个人信息，内容适合公开复用
            </label>
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="depositOpen = false">取消</button>
            <button class="wx-btn p" :disabled="!depositConfirmed" @click="doDeposit">确认沉淀</button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'
import {
  admin, currentTicket, filteredTickets, statusCount,
  selectTicket, sendReply, settleToKnowledge, markDone, transfer
} from '../../composables/useAdmin'

const draft = ref('')
const depositOpen = ref(false)
const depositConfirmed = ref(false)

async function doDeposit() {
  await settleToKnowledge()
  depositOpen.value = false
  depositConfirmed.value = false
}
const t = currentTicket
const filtered = filteredTickets

const LABEL = { wait: '待处理', doing: '处理中', done: '已解决', closed: '已关闭' }
const label = s => LABEL[s] || s

const filters = computed(() => [
  { key: 'all', label: '全部', count: admin.tickets.length },
  { key: 'wait', label: '待处理', count: statusCount('wait') },
  { key: 'doing', label: '处理中', count: statusCount('doing') },
  { key: 'done', label: '已解决', count: statusCount('done') },
  { key: 'closed', label: '已关闭', count: statusCount('closed') }
])

async function send() {
  const ok = await sendReply(draft.value)
  if (ok) draft.value = ''
}
</script>
