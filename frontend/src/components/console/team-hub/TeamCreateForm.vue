<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { teams as teamsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import { previewBws, formatDecimal } from '@/utils/format'
import TmButton from '@/components/TmButton.vue'

/** Create-team form (captain). Emits `created` with the new TeamView. */
const props = defineProps({
  tournament: { type: Object, required: true },
})
const emit = defineEmits(['created'])

const auth = useAuthStore()
const form = reactive({ name: '', tag: '', description: '', rank: null, badgeCount: 0 })
const fieldErrors = ref({})
const error = ref('')
const saving = ref(false)

watch(
  () => auth.user?.globalRank,
  (r) => {
    if (form.rank === null && r) form.rank = r
  },
  { immediate: true },
)

const bws = computed(() => previewBws(form.rank, form.badgeCount))
const sizeText = computed(() => `${props.tournament.teamMinSize ?? 2}–${props.tournament.teamMaxSize ?? 4}`)

async function submit() {
  fieldErrors.value = {}
  error.value = ''
  const name = form.name.trim()
  if (!name) {
    fieldErrors.value = { name: '请填写队伍名称' }
    return
  }
  if (name.length > 80) {
    fieldErrors.value = { name: '队伍名称不超过 80 个字符' }
    return
  }
  if (form.tag.trim().length > 12) {
    fieldErrors.value = { tag: '简称不超过 12 个字符' }
    return
  }
  if (form.description.length > 500) {
    fieldErrors.value = { description: '简介不超过 500 字' }
    return
  }
  const body = {
    name,
    tag: form.tag.trim() || null,
    description: form.description.trim() || null,
    rank: Number.isInteger(form.rank) && form.rank > 0 ? form.rank : null,
    badgeCount: Number.isInteger(form.badgeCount) ? form.badgeCount : 0,
  }
  saving.value = true
  try {
    const team = await teamsApi.create(props.tournament.id, body)
    ElMessage.success('队伍已创建（草稿）。邀请队员后即可提交审核')
    form.name = ''
    form.tag = ''
    form.description = ''
    emit('created', team)
  } catch (e) {
    const err = toApiError(e)
    fieldErrors.value = err.fieldErrors || {}
    error.value = errorMessage(err, '建队失败')
    if (err.status === 409) emit('created', null)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="tc panel panel--pad">
    <p class="tm-eyebrow">创建队伍 NEW TEAM</p>
    <p class="tm-sm tm-secondary tc__lead">
      你将成为队长。队伍需 <span class="tm-num">{{ sizeText }}</span> 名正式成员才能提交审核；先保存为草稿，再邀请队员。
    </p>
    <el-form label-position="top" @submit.prevent="submit">
      <div class="tc__grid">
        <el-form-item label="队伍名称" required :error="fieldErrors.name" class="tc__wide">
          <el-input v-model="form.name" maxlength="80" show-word-limit placeholder="赛事内唯一（忽略大小写）" />
        </el-form-item>
        <el-form-item label="简称 Tag（可选）" :error="fieldErrors.tag">
          <el-input v-model="form.tag" maxlength="12" show-word-limit placeholder="例如 WSC" />
        </el-form-item>
        <el-form-item label="你的排名（可选）" :error="fieldErrors.rank">
          <el-input-number v-model="form.rank" :min="1" :step="1" step-strictly :controls="false" placeholder="缺省取 osu! 档案" style="width: 100%" />
        </el-form-item>
        <el-form-item label="徽章数（0–20）" :error="fieldErrors.badgeCount">
          <el-input-number v-model="form.badgeCount" :min="0" :max="20" :step="1" step-strictly style="width: 100%" />
        </el-form-item>
        <div class="tc__bws">
          <span class="tm-eyebrow">BWS 预览</span>
          <span class="tm-num tc__bwsv">{{ bws != null ? formatDecimal(bws) : '—' }}</span>
        </div>
        <el-form-item label="队伍简介（可选）" :error="fieldErrors.description" class="tc__wide">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="招募需求、活跃时间、联系方式等" />
        </el-form-item>
      </div>
      <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon class="tc__err" />
      <TmButton type="submit" variant="primary" size="lg" icon-left="plus" :loading="saving">创建队伍</TmButton>
    </el-form>
  </section>
</template>

<style scoped>
.tc__lead {
  margin: 6px 0 14px;
}

.tc__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}

.tc__wide {
  grid-column: 1 / -1;
}

.tc__bws {
  display: flex;
  align-items: baseline;
  gap: 10px;
  align-self: center;
  margin-bottom: 18px;
  padding: 8px 12px;
  border-radius: var(--radius-control);
  background: var(--signal-soft);
  border: 1px solid var(--border);
}

.tc__bwsv {
  font-size: 1.25rem;
  font-weight: 700;
}

.tc__err {
  margin-bottom: 14px;
}

@media (max-width: 560px) {
  .tc__grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
