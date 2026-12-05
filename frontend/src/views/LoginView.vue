<template>
  <div class="login-page" :class="{ 'login-page--signin': mode === 'login' }">
    <section class="login-story">
      <div class="brand"><span class="brand-mark"><BrandMark /></span><span>知校园<small>CAMPUS COMPANION</small></span></div>
      <div class="login-story-body"><h1>让校园里的每个疑问，<br>都有<span>温暖的回应。</span></h1><p>一位懂校园的知识助手，<br>陪你找到答案，也找到解决问题的下一步。</p><CampusArt /><div class="journey"><span><AppIcon name="search" />资料检索</span><i></i><span><AppIcon name="chat" />有据回答</span><i></i><span><AppIcon name="ticket" />人工协同</span></div></div>
      <small>知校园 · 校园智能问答与工单管理系统</small>
    </section>
    <section class="login-panel">
      <div class="login-topline"><AppIcon name="shield" />校园服务，安心相伴</div>
      <div class="login-form"><span class="login-welcome-icon"><BrandMark /></span><h2>{{ mode === 'register' ? '创建校园账号' : mode === 'recover' ? '找回登录密码' : '欢迎回到知校园' }}</h2><p class="muted">{{ mode === 'register' ? '自主注册学生账号，注册后请妥善保存恢复码。' : mode === 'recover' ? '输入注册时保存的恢复码，或管理员核实身份后提供的限时恢复码。' : '登录你的工作空间，让校园生活简单一点。' }}</p>
        <el-form @submit.prevent="submit" label-position="top">
          <el-form-item label="校园账号"><el-input v-model="username" size="large" placeholder="请输入你的账号" autocomplete="username" aria-label="校园账号" maxlength="50" /></el-form-item>
          <template v-if="mode === 'register'">
            <el-form-item label="姓名 / 昵称"><el-input v-model="realName" aria-label="姓名或昵称" maxlength="50" /></el-form-item>
            <el-form-item label="院系（选填）"><el-input v-model="dept" aria-label="院系" maxlength="50" /></el-form-item>
          </template>
          <el-form-item v-if="mode === 'recover'" label="恢复码"><el-input v-model="recoveryCode" aria-label="恢复码" autocomplete="off" maxlength="100" /></el-form-item>
          <el-form-item :label="mode === 'recover' ? '新密码' : '登录密码'"><el-input v-model="password" size="large" type="password" show-password :placeholder="mode === 'login' ? '请输入密码' : '至少10个字符，UTF-8不超过72字节'" :autocomplete="mode === 'login' ? 'current-password' : 'new-password'" :aria-label="mode === 'recover' ? '新密码' : '登录密码'" maxlength="100" /></el-form-item>
          <el-form-item v-if="mode !== 'login'" label="确认密码"><el-input v-model="confirmation" type="password" show-password autocomplete="new-password" aria-label="确认密码" maxlength="100" /></el-form-item>
          <div v-if="mode === 'login'" class="remember-option"><el-checkbox v-model="remember">30 天内自动登录</el-checkbox><span>请仅在个人设备上使用</span></div>
          <el-button native-type="submit" type="primary" size="large" :loading="busy" class="login-submit">{{ mode === 'register' ? '注册学生账号' : mode === 'recover' ? '验证恢复码并重置密码' : '进入校园工作空间' }}<AppIcon name="arrow" /></el-button>
        </el-form>
        <div class="account-links"><el-button v-if="mode !== 'login'" link :disabled="busy" @click="switchMode('login')">返回登录</el-button><template v-else><el-button link :disabled="busy" @click="switchMode('register')">注册账号</el-button><el-button link :disabled="busy" @click="switchMode('recover')">忘记密码？</el-button></template></div>
        <router-link class="guest-entry" to="/workspace"><AppIcon name="chat" />先以游客身份浏览问答<AppIcon name="arrow" /></router-link>
        <p class="login-footnote"><AppIcon name="help" />{{ mode === 'register' ? '账号4至50位字母、数字或下划线；管理员账号须由现有管理员创建。' : mode === 'recover' ? '没有恢复码时，请联系管理员核实身份；恢复码只能使用一次。' : '可自主注册学生账号；忘记密码可使用恢复码找回。' }}</p>
      </div><div class="login-bottomline">有据可查的答案 · 有始有终的服务</div>
    </section>
    <el-dialog :model-value="!!registered" title="注册成功，请保存恢复码" width="min(520px, 94vw)" :show-close="false" :close-on-click-modal="false" :close-on-press-escape="false">
      <p>账号：{{ registered?.user.username }}。以下恢复码仅此次展示，可用于忘记密码时验证身份；请保存到安全位置，不要公开。</p>
      <el-input :model-value="registered?.recoveryCode" readonly aria-label="注册恢复码" />
      <el-checkbox v-model="savedCode">我已妥善保存恢复码</el-checkbox>
      <template #footer><el-button type="primary" :disabled="!savedCode" @click="finishRegistration">返回登录</el-button></template>
    </el-dialog>
  </div>
</template>
<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { auth, login } from '../auth'
import { homeFor } from '../router'
import CampusArt from '../components/CampusArt.vue'
import { registerAccount, recoverPassword } from '../api/auth'
const router = useRouter(), route = useRoute()
// 登录后进入角色首页：管理员 → 数据概览看板，学生 → 智能问答；带 redirect 时优先回跳
function landing() {
  const redirect = route.query.redirect
  return typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//') ? redirect : homeFor(auth.user)
}
const username = ref(''), password = ref(''), busy = ref(false)
const remember = ref(false)
const mode = ref('login'), realName = ref(''), dept = ref(''), confirmation = ref(''), recoveryCode = ref('')
const registered = ref(null), savedCode = ref(false)
function switchMode(value) { mode.value = value; password.value = ''; confirmation.value = ''; recoveryCode.value = '' }
function finishRegistration() { registered.value = null; savedCode.value = false; switchMode('login') }
async function submit() {
  if (busy.value) return
  if (!username.value.trim() || !password.value) return ElMessage.warning('请填写账号和密码')
  if (mode.value !== 'login') {
    if (password.value.length < 10 || new TextEncoder().encode(password.value).length > 72) return ElMessage.warning('密码至少10个字符，UTF-8编码不超过72字节')
    if (password.value !== confirmation.value) return ElMessage.warning('两次输入的密码不一致')
    if (mode.value === 'register' && (!/^[a-zA-Z0-9][a-zA-Z0-9_]{3,49}$/.test(username.value.trim()) || !realName.value.trim())) return ElMessage.warning('请填写有效账号和姓名/昵称')
    if (mode.value === 'recover' && !recoveryCode.value.trim()) return ElMessage.warning('请输入恢复码')
  }
  busy.value = true
  try {
    if (mode.value === 'register') { registered.value = await registerAccount({ username: username.value.trim(), password: password.value, realName: realName.value.trim(), dept: dept.value.trim() }); username.value = registered.value.user.username; password.value = ''; confirmation.value = '' }
    else if (mode.value === 'recover') { await recoverPassword({ username: username.value.trim(), recoveryCode: recoveryCode.value.trim(), newPassword: password.value }); switchMode('login'); ElMessage.success('密码已重置，请登录；登录后建议重新领取恢复码') }
    else { await login(username.value.trim(), password.value, remember.value); router.replace(landing()) }
  } catch {} finally { busy.value = false }
}
</script>
<style scoped>.guest-entry{display:inline-flex;align-items:center;justify-content:center;gap:7px;width:100%;margin:0 0 4px;padding:10px 14px;border:1px dashed #d8d5c6;border-radius:10px;color:#5f6f54;font-size:13px;text-decoration:none;transition:border-color .18s ease,background .18s ease}.guest-entry:hover{border-color:#a9b79c;background:#f7f9f1}.account-links{display:flex;justify-content:space-between;margin:18px 0}.remember-option{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:12px}.remember-option span{font-size:12px;color:#7d8792}.el-dialog .el-checkbox{margin-top:15px}</style>
