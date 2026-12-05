<template>
  <div class="wx-docs">
    <div class="wx-phead">
      <h2>账号管理</h2>
      <span class="cnt">{{ total }} 个</span>
      <input v-model="kw" class="wx-bsrch" placeholder="搜索用户名或姓名" />
      <button class="wx-btn p" @click="openCreate">新建账号</button>
    </div>

    <div class="wx-table">
      <div class="wx-tr th acct">
        <span>用户</span><span>角色</span><span>状态</span><span>创建时间</span><span>操作</span>
      </div>

      <div v-if="loading" class="wx-tempty">加载中…</div>
      <div v-else-if="!rows.length" class="wx-tempty">{{ kw ? '没有匹配的账号' : '暂无账号' }}</div>

      <div v-for="u in rows" :key="u.id" class="wx-tr acct">
        <span class="fname">
          <span class="wx-uav">{{ (u.realName || u.username).slice(0, 1) }}</span>
          <i>
            {{ u.realName || u.username }}
            <small>@{{ u.username }}{{ u.dept ? ' · ' + u.dept : '' }}</small>
          </i>
        </span>
        <span><em class="wx-pill" :class="u.role === 'ADMIN' ? 'own' : 'ok'">{{ u.role === 'ADMIN' ? '管理员' : '学生' }}</em></span>
        <span><em class="wx-pill" :class="u.status === 1 ? 'ok' : 'bad'">{{ u.status === 1 ? '正常' : '停用' }}</em></span>
        <span class="mute">{{ fmt(u.createTime) }}</span>
        <span class="ops">
          <a @click="openEdit(u)">编辑</a>
          <a @click="issueCode(u)">恢复码</a>
        </span>
      </div>
    </div>

    <div v-if="total > size" class="wx-pager">
      <span>共 {{ total }} 个 · 第 {{ page }}/{{ totalPages }} 页</span>
      <button class="pg" :class="{ dis: page === 1 }" :disabled="page === 1" @click="goPage(page - 1)">‹</button>
      <button v-for="n in totalPages" :key="n" class="pg" :class="{ on: n === page }" @click="goPage(n)">{{ n }}</button>
      <button class="pg" :class="{ dis: page === totalPages }" :disabled="page === totalPages" @click="goPage(page + 1)">›</button>
    </div>

    <div class="wx-note">
      管理员可处理全部工单与资料；学生仅能提问与查看自己的工单。修改密码或发放恢复码会使该账号已有登录会话失效。
    </div>

    <Teleport to="body">
      <div v-if="formOpen" class="wx-mask" @click.self="formOpen = false">
        <div class="wx-dialog" style="width: 480px">
          <div class="wx-dh">{{ editing ? '编辑账号' : '新建账号' }}<span class="x" @click="formOpen = false">×</span></div>
          <div class="wx-db">
            <div class="wx-field">
              <label>用户名</label>
              <input v-model="form.username" :disabled="!!editing" placeholder="登录账号，字母或数字" />
            </div>
            <div class="wx-field">
              <label>姓名</label>
              <input v-model="form.realName" placeholder="用于工单和回复署名" />
            </div>
            <div class="wx-field">
              <label>院系 / 部门（选填）</label>
              <input v-model="form.dept" placeholder="如：信息工程学院" />
            </div>
            <div class="wx-field" v-if="!editing">
              <label>初始密码</label>
              <input v-model="form.password" type="password" placeholder="至少 10 个字符" />
            </div>
            <div class="wx-field">
              <label>角色</label>
              <div class="wx-seg">
                <span :class="{ on: form.role === 'STUDENT' }" @click="form.role = 'STUDENT'">学生</span>
                <span :class="{ on: form.role === 'ADMIN' }" @click="form.role = 'ADMIN'">管理员</span>
              </div>
            </div>
            <div class="wx-field" v-if="editing">
              <label>状态</label>
              <div class="wx-seg">
                <span :class="{ on: form.status === 1 }" @click="form.status = 1">正常</span>
                <span :class="{ on: form.status === 0 }" @click="form.status = 0">停用</span>
              </div>
            </div>
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="formOpen = false">取消</button>
            <button class="wx-btn p" @click="save">保存</button>
          </div>
        </div>
      </div>

      <div v-if="recovery" class="wx-mask" @click.self="recovery = null">
        <div class="wx-dialog" style="width: 460px">
          <div class="wx-dh">恢复码已生成<span class="x" @click="recovery = null">×</span></div>
          <div class="wx-db">
            <p style="font-size: 12.5px; color: #4A453E; line-height: 1.8">
              为 <b>{{ recovery.realName }}</b> 生成新恢复码，仅本次显示。旧恢复码与已有登录会话同时失效。
            </p>
            <div class="wx-code">{{ recovery.code }}</div>
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="copyCode">复制</button>
            <button class="wx-btn p" @click="recovery = null">完成</button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { listAccounts, createAccount, updateAccount, issueRecoveryCode } from '../../api/account'

const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = 10
const kw = ref('')
const loading = ref(false)
const formOpen = ref(false)
const editing = ref(null)
const recovery = ref(null)

const form = ref({ username: '', realName: '', dept: '', password: '', role: 'STUDENT', status: 1 })

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / size)))

const fmt = t => (t ? String(t).slice(0, 10) : '—')

async function load() {
  loading.value = true
  try {
    const data = await listAccounts({ page: page.value, size, keyword: kw.value.trim() })
    rows.value = data.records || []
    total.value = data.total ?? rows.value.length
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

function goPage(n) {
  if (n < 1 || n > totalPages.value || n === page.value) return
  page.value = n
  load()
}

let timer = null
watch(kw, () => {
  clearTimeout(timer)
  timer = setTimeout(() => { page.value = 1; load() }, 300)
})

function openCreate() {
  editing.value = null
  form.value = { username: '', realName: '', dept: '', password: '', role: 'STUDENT', status: 1 }
  formOpen.value = true
}

function openEdit(u) {
  editing.value = u
  form.value = { username: u.username, realName: u.realName || '', dept: u.dept || '', role: u.role, status: u.status }
  formOpen.value = true
}

async function save() {
  try {
    if (editing.value) {
      await updateAccount(editing.value.id, {
        realName: form.value.realName, dept: form.value.dept,
        role: form.value.role, status: form.value.status
      })
      ElMessage.success('已保存')
    } else {
      await createAccount({
        username: form.value.username, realName: form.value.realName,
        dept: form.value.dept, password: form.value.password, role: form.value.role
      })
      ElMessage.success('账号已创建')
    }
    formOpen.value = false
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function issueCode(u) {
  try {
    const data = await issueRecoveryCode(u.id)
    recovery.value = { realName: u.realName || u.username, code: data?.recoveryCode || data }
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function copyCode() {
  const code = recovery.value?.code
  if (!code) return
  navigator.clipboard?.writeText(code).then(
    () => ElMessage.success('已复制'),
    () => ElMessage.warning('复制失败，请手动选择')
  )
}

onMounted(load)
</script>
