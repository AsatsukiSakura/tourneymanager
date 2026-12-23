<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { tournaments as tournamentsApi, errorMessage, toApiError } from '@/api'
import {
  BRACKET_TYPE_LABELS,
  FORMAT_LABELS,
  RULESET_LABELS,
  SEEDING_METHOD_LABELS,
} from '@/utils/labels'
import { useIsMobile } from '@/composables/useMediaQuery'

/**
 * Create / edit tournament dialog. Sends only fields known to the backend (strict Jackson).
 * v-model controls visibility. Emits `saved` with the server response.
 */
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  mode: { type: String, default: 'create' },
  tournament: { type: Object, default: null },
})
const emit = defineEmits(['update:modelValue', 'saved'])

const isMobile = useIsMobile()
const formRef = ref(null)
const saving = ref(false)
const serverError = ref('')
const fieldErrors = ref({})

function blank() {
  return {
    name: '',
    ruleset: 'OSU',
    format: 'SOLO_1V1',
    startDate: '',
    description: '',
    registrationOpensAt: '',
    registrationClosesAt: '',
    minRank: null,
    maxRank: null,
    minBws: null,
    maxBws: null,
    teamMinSize: 2,
    teamMaxSize: 4,
    seedingMethod: 'Z_SCORE',
    bracketType: 'SINGLE_ELIMINATION',
  }
}

const form = reactive(blank())
const isEdit = computed(() => props.mode === 'edit')
const isDraft = computed(() => !isEdit.value || props.tournament?.status === 'DRAFT')
const isTeam = computed(() => form.format === 'TEAM_PREMADE')

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    serverError.value = ''
    fieldErrors.value = {}
    Object.assign(form, blank())
    if (isEdit.value && props.tournament) {
      const t = props.tournament
      for (const k of Object.keys(form)) {
        if (t[k] !== undefined && t[k] !== null) form[k] = t[k]
      }
      if (t.minBws != null) form.minBws = Number(t.minBws)
      if (t.maxBws != null) form.maxBws = Number(t.maxBws)
    }
  },
  { immediate: true },
)

const rules = {
  name: [
    { required: true, message: '请填写赛事名称', trigger: 'blur' },
    { max: 120, message: '名称不超过 120 个字符', trigger: 'blur' },
  ],
  ruleset: [{ required: true, message: '请选择模式', trigger: 'change' }],
  description: [{ max: 2000, message: '简介不超过 2000 个字符', trigger: 'blur' }],
}

function nullable(v) {
  return v === '' || v === undefined ? null : v
}

function intOrNull(v) {
  if (v === '' || v === null || v === undefined) return null
  const n = Number(v)
  return Number.isFinite(n) ? Math.trunc(n) : null
}

function payload() {
  return {
    name: form.name.trim(),
    ruleset: form.ruleset,
    format: form.format,
    startDate: nullable(form.startDate),
    description: nullable(form.description?.trim()),
    registrationOpensAt: nullable(form.registrationOpensAt),
    registrationClosesAt: nullable(form.registrationClosesAt),
    minRank: intOrNull(form.minRank),
    maxRank: intOrNull(form.maxRank),
    minBws: form.minBws === null || form.minBws === undefined || form.minBws === '' ? null : Number(form.minBws),
    maxBws: form.maxBws === null || form.maxBws === undefined || form.maxBws === '' ? null : Number(form.maxBws),
    teamMinSize: isTeam.value ? intOrNull(form.teamMinSize) : null,
    teamMaxSize: isTeam.value ? intOrNull(form.teamMaxSize) : null,
    seedingMethod: form.seedingMethod,
    bracketType: form.bracketType,
  }
}

function close() {
  emit('update:modelValue', false)
}

async function submit() {
  serverError.value = ''
  fieldErrors.value = {}
  let valid = false
  try {
    valid = await formRef.value.validate()
  } catch {
    valid = false
  }
  if (!valid) return
  const body = payload()
  if (body.minRank && body.maxRank && body.minRank > body.maxRank) {
    fieldErrors.value = { maxRank: '最高排名需不小于最低排名' }
    return
  }
  if (isTeam.value && body.teamMinSize && body.teamMaxSize && body.teamMinSize > body.teamMaxSize) {
    fieldErrors.value = { teamMaxSize: '人数上限需不小于下限' }
    return
  }
  saving.value = true
  try {
    const res = isEdit.value
      ? await tournamentsApi.update(props.tournament.id, body)
      : await tournamentsApi.create(body)
    ElMessage.success(isEdit.value ? '赛事配置已保存' : '赛事已创建（草稿）')
    emit('saved', res)
    close()
  } catch (error) {
    const err = toApiError(error)
    fieldErrors.value = err.fieldErrors || {}
    serverError.value = errorMessage(err)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    :title="isEdit ? '编辑赛事配置' : '创建赛事'"
    width="640px"
    :fullscreen="isMobile"
    :close-on-click-modal="false"
    append-to-body
    @update:model-value="emit('update:modelValue', $event)"
  >
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="tfd" @submit.prevent="submit">
      <p class="tfd__intro tm-sm tm-muted">
        新赛事以「草稿」状态创建，你将自动成为主办（HOST）。时间均为 UTC+8（Asia/Shanghai）。
      </p>

      <el-form-item label="赛事名称" prop="name" :error="fieldErrors.name">
        <el-input v-model="form.name" maxlength="120" show-word-limit placeholder="例如 Winter Star Cup 2027" />
      </el-form-item>

      <div class="tfd__grid">
        <el-form-item label="模式 Ruleset" prop="ruleset" :error="fieldErrors.ruleset">
          <el-select v-model="form.ruleset" :disabled="!isDraft">
            <el-option v-for="(label, key) in RULESET_LABELS" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="赛制 Format" :error="fieldErrors.format">
          <el-select v-model="form.format" :disabled="!isDraft">
            <el-option label="1v1 个人赛" value="SOLO_1V1" />
            <el-option label="战队赛 · 自由组队" value="TEAM_PREMADE" />
            <el-option :label="`${FORMAT_LABELS.TEAM_DRAFT}（暂未开放）`" value="TEAM_DRAFT" disabled />
          </el-select>
        </el-form-item>
        <el-form-item label="开赛日期" :error="fieldErrors.startDate">
          <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" style="width: 100%" />
        </el-form-item>
        <el-form-item label="种子计算方法" :error="fieldErrors.seedingMethod">
          <el-select v-model="form.seedingMethod">
            <el-option v-for="(label, key) in SEEDING_METHOD_LABELS" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
        <el-form-item label="淘汰赛类型" :error="fieldErrors.bracketType">
          <el-select v-model="form.bracketType">
            <el-option v-for="(label, key) in BRACKET_TYPE_LABELS" :key="key" :label="label" :value="key" />
          </el-select>
        </el-form-item>
      </div>

      <el-form-item label="赛事简介" prop="description" :error="fieldErrors.description">
        <el-input v-model="form.description" type="textarea" :rows="4" maxlength="2000" show-word-limit placeholder="规则、奖励、联系方式……" />
      </el-form-item>

      <div class="tfd__group">
        <p class="tm-eyebrow">报名窗口 · UTC+8</p>
        <div class="tfd__grid">
          <el-form-item label="开放时间" :error="fieldErrors.registrationOpensAt">
            <el-date-picker
              v-model="form.registrationOpensAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              format="YYYY-MM-DD HH:mm"
              placeholder="不限"
              style="width: 100%"
            />
          </el-form-item>
          <el-form-item label="截止时间" :error="fieldErrors.registrationClosesAt">
            <el-date-picker
              v-model="form.registrationClosesAt"
              type="datetime"
              value-format="YYYY-MM-DDTHH:mm:ss"
              format="YYYY-MM-DD HH:mm"
              placeholder="不限"
              style="width: 100%"
            />
          </el-form-item>
        </div>
      </div>

      <div class="tfd__group">
        <p class="tm-eyebrow">资格限制（留空表示不限）</p>
        <div class="tfd__grid tfd__grid--4">
          <el-form-item label="最高排名（数字小）" :error="fieldErrors.minRank">
            <el-input-number v-model="form.minRank" :min="1" :step="1" step-strictly controls-position="right" placeholder="1" style="width: 100%" />
          </el-form-item>
          <el-form-item label="最低排名（数字大）" :error="fieldErrors.maxRank">
            <el-input-number v-model="form.maxRank" :min="1" :step="1" step-strictly controls-position="right" placeholder="不限" style="width: 100%" />
          </el-form-item>
          <el-form-item label="BWS 下限" :error="fieldErrors.minBws">
            <el-input-number v-model="form.minBws" :min="0" :precision="2" controls-position="right" placeholder="不限" style="width: 100%" />
          </el-form-item>
          <el-form-item label="BWS 上限" :error="fieldErrors.maxBws">
            <el-input-number v-model="form.maxBws" :min="0" :precision="2" controls-position="right" placeholder="不限" style="width: 100%" />
          </el-form-item>
        </div>
      </div>

      <div v-if="isTeam" class="tfd__group">
        <p class="tm-eyebrow">队伍人数（2–16）</p>
        <div class="tfd__grid">
          <el-form-item label="人数下限" :error="fieldErrors.teamMinSize">
            <el-input-number v-model="form.teamMinSize" :min="2" :max="16" :step="1" step-strictly style="width: 100%" />
          </el-form-item>
          <el-form-item label="人数上限" :error="fieldErrors.teamMaxSize">
            <el-input-number v-model="form.teamMaxSize" :min="2" :max="16" :step="1" step-strictly style="width: 100%" />
          </el-form-item>
        </div>
      </div>

      <el-alert v-if="serverError" type="error" :title="serverError" :closable="false" show-icon class="tfd__alert" />
    </el-form>

    <template #footer>
      <div class="tfd__footer">
        <el-button @click="close">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">{{ isEdit ? '保存配置' : '创建赛事' }}</el-button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.tfd__intro {
  margin-bottom: 16px;
}

.tfd__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 16px;
}

.tfd__group {
  margin-top: 4px;
  padding-top: 14px;
  border-top: 1px solid var(--border);
}

.tfd__group > .tm-eyebrow {
  margin-bottom: 10px;
}

.tfd__alert {
  margin-top: 8px;
}

.tfd__footer {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}

@media (max-width: 560px) {
  .tfd__grid {
    grid-template-columns: 1fr;
  }
}
</style>
