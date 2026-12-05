<template>
  <div class="wx-docs">
    <div class="wx-phead">
      <h2>分类管理</h2>
      <span class="cnt">{{ categories.length }} 类 · {{ totalDocs }} 份资料</span>
      <button class="wx-btn p" @click="openCreate">＋ 新增分类</button>
    </div>

    <div class="wx-table">
      <div class="wx-tr th">
        <span>分类名称</span><span>资料数</span><span>排序</span><span>类型</span><span>对应官网栏目</span><span>操作</span>
      </div>
      <div v-if="loading" class="wx-tempty">加载中…</div>
      <div v-else-if="!categories.length" class="wx-tempty">还没有分类，点右上角新增</div>
      <div v-for="(c, i) in categories" :key="c.id" class="wx-tr">
        <span class="strong">{{ c.name }}</span>
        <span class="num">{{ c.docCount }}</span>
        <span class="num">{{ c.sortNo }}</span>
        <span class="mute">{{ c.builtin ? '内置' : '自建' }}</span>
        <span class="mute desc" :title="c.description">{{ c.description || '—' }}</span>
        <span class="ops">
          <a :class="{ dis: i === 0 }" @click="move(i, -1)">上移</a>
          <a :class="{ dis: i === categories.length - 1 }" @click="move(i, 1)">下移</a>
          <a @click="openEdit(c)">编辑</a>
          <a class="danger" :class="{ dis: c.builtin }" @click="askDelete(c)">删除</a>
        </span>
      </div>
    </div>

    <div class="wx-note">
      分类是数据而不是写死的枚举：改名后所有资料立刻跟着变，排序决定资料管理里下拉的顺序。
      内置分类只允许改名与排序；自建分类删除前必须把资料迁到别的分类。分类与「分级」正交——分类决定“是什么内容”，分级决定“谁能看到”。
    </div>

    <Teleport to="body">
      <div v-if="dialog" class="wx-mask" @click.self="dialog = false">
        <div class="wx-dialog" style="width: 460px">
          <div class="wx-dh">{{ editing ? '编辑分类' : '新增分类' }}<span class="x" @click="dialog = false">×</span></div>
          <div class="wx-db">
            <label class="fld">名称
              <input v-model="form.name" maxlength="50" placeholder="例如：实验室与设备" />
            </label>
            <label class="fld">排序
              <input v-model.number="form.sortNo" type="number" min="0" max="999" />
            </label>
            <label class="fld">对应官网栏目
              <input v-model="form.description" maxlength="200" placeholder="例如：实验室管理、设备采购" />
            </label>
            <p class="hint">排序数字越小越靠前；名称不能与已有分类重复。</p>
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="dialog = false">取消</button>
            <button class="wx-btn p" :disabled="saving" @click="save">{{ saving ? '保存中…' : '保存' }}</button>
          </div>
        </div>
      </div>

      <div v-if="delTarget" class="wx-mask" @click.self="delTarget = null">
        <div class="wx-dialog" style="width: 460px">
          <div class="wx-dh">删除分类<span class="x" @click="delTarget = null">×</span></div>
          <div class="wx-db">
            <p class="hint" v-if="delTarget.docCount">
              「{{ delTarget.name }}」下还有 <b>{{ delTarget.docCount }}</b> 份资料，请选择迁移到哪个分类：
            </p>
            <p class="hint" v-else>「{{ delTarget.name }}」下没有资料，可直接删除。</p>
            <select v-if="delTarget.docCount" v-model="reassignTo" class="fld-input">
              <option value="">请选择迁移目标</option>
              <option v-for="c in categories.filter(x => x.id !== delTarget.id)" :key="c.id" :value="String(c.id)">
                {{ c.name }}（{{ c.docCount }}）
              </option>
            </select>
          </div>
          <div class="wx-df">
            <button class="wx-btn" @click="delTarget = null">取消</button>
            <button class="wx-btn p" :disabled="saving || (delTarget.docCount > 0 && !reassignTo)" @click="doDelete">
              确认删除
            </button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { listCategories, createCategory, updateCategory, deleteCategory } from '../../api/knowledge'

const categories = ref([])
const loading = ref(false)
const saving = ref(false)
const dialog = ref(false)
const editing = ref(null)
const delTarget = ref(null)
const reassignTo = ref('')
const form = ref({ name: '', sortNo: 90, description: '' })

const totalDocs = computed(() => categories.value.reduce((sum, c) => sum + (c.docCount || 0), 0))

async function load() {
  loading.value = true
  try { categories.value = await listCategories() } catch (e) { ElMessage.error(e.message) } finally { loading.value = false }
}

function openCreate() {
  editing.value = null
  form.value = { name: '', sortNo: (categories.value.at(-1)?.sortNo || 90) + 5, description: '' }
  dialog.value = true
}

function openEdit(c) {
  editing.value = c
  form.value = { name: c.name, sortNo: c.sortNo, description: c.description || '' }
  dialog.value = true
}

async function save() {
  if (!form.value.name.trim()) return ElMessage.warning('请填写分类名称')
  saving.value = true
  try {
    const body = { name: form.value.name.trim(), sortNo: Number(form.value.sortNo) || 0, description: form.value.description.trim() }
    if (editing.value) await updateCategory(editing.value.id, body)
    else await createCategory(body)
    dialog.value = false
    await load()
    ElMessage.success('已保存')
  } catch (e) {
    ElMessage.error(e.message)
  } finally { saving.value = false }
}

/** 上移/下移只交换 sortNo，避免整表重排 */
async function move(index, delta) {
  const a = categories.value[index]
  const b = categories.value[index + delta]
  if (!a || !b) return
  const sa = a.sortNo, sb = b.sortNo
  try {
    await updateCategory(a.id, { sortNo: sb })
    await updateCategory(b.id, { sortNo: sa })
    await load()
  } catch (e) { ElMessage.error(e.message) }
}

function askDelete(c) {
  if (c.builtin) return ElMessage.info('内置分类不可删除，可改名或调整排序')
  delTarget.value = c
  reassignTo.value = ''
}

async function doDelete() {
  saving.value = true
  try {
    const target = reassignTo.value ? Number(reassignTo.value) : undefined
    await deleteCategory(delTarget.value.id, target)
    delTarget.value = null
    await load()
    ElMessage.success('已删除')
  } catch (e) {
    ElMessage.error(e.message)
  } finally { saving.value = false }
}

onMounted(load)
</script>

<style scoped>
.wx-tr{grid-template-columns:1.1fr 76px 64px 64px 1.4fr 176px}
.wx-tr .desc{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.wx-tr .ops a.dis{color:#C9C4B8;cursor:not-allowed}
.fld{display:flex;flex-direction:column;gap:6px;font-size:12px;color:#6E6961;margin-bottom:12px}
.fld input,.fld-input{height:32px;border:1px solid #DCD8CF;border-radius:6px;padding:0 8px;font-size:13px;color:#3F3A33;background:#fff}
.fld-input{width:100%}
.hint{font-size:12px;color:#9A948A;line-height:1.7;margin:0 0 10px}
</style>
