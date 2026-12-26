<script setup lang="ts">
import type { PropType } from 'vue'
import type { TournamentDetail } from '@/api/types'
import type { TeamView } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { teams as teamsApi } from '@/api'
import { errorMessage, toApiError } from '@/api/client'
import { useAuthStore } from '@/stores/auth'
import { previewBws, formatDecimal } from '@/utils/format'
import TmButton from '@/components/TmButton.vue'

/** Create-team form (captain). Emits `created` with the new TeamView. */
const props = defineProps({
  tournament: { type: Object as PropType<TournamentDetail>, required: true },
})
const emit = defineEmits<{ created: [team: TeamView | null] }>()

const { t } = useI18n()
const auth = useAuthStore()
const form = reactive({ name: '', tag: '', description: '', rank: null as number | null, badgeCount: 0 })
const fieldErrors = ref<Record<string, string>>({})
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
    fieldErrors.value = { name: t('team.create.nameRequired') }
    return
  }
  if (name.length > 80) {
    fieldErrors.value = { name: t('team.create.nameMax') }
    return
  }
  if (form.tag.trim().length > 12) {
    fieldErrors.value = { tag: t('team.create.tagMax') }
    return
  }
  if (form.description.length > 500) {
    fieldErrors.value = { description: t('team.create.descriptionMax') }
    return
  }
  const body = {
    name,
    tag: form.tag.trim() || null,
    description: form.description.trim() || null,
    rank: form.rank !== null && Number.isInteger(form.rank) && form.rank > 0 ? form.rank : null,
    badgeCount: Number.isInteger(form.badgeCount) ? form.badgeCount : 0,
  }
  saving.value = true
  try {
    const team = await teamsApi.create(props.tournament.id, body)
    ElMessage.success(t('team.create.createdToast'))
    form.name = ''
    form.tag = ''
    form.description = ''
    emit('created', team)
  } catch (e) {
    const err = toApiError(e)
    fieldErrors.value = err.fieldErrors || {}
    error.value = errorMessage(err, t('team.create.failed'))
    if (err.status === 409) emit('created', null)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <section class="tc panel panel--pad">
    <p class="tm-eyebrow">{{ t('team.create.eyebrow') }}</p>
    <p class="tm-sm tm-secondary tc__lead">
      {{ t('team.create.lead', { size: sizeText }) }}
    </p>
    <el-form label-position="top" @submit.prevent="submit">
      <div class="tc__grid">
        <el-form-item :label="t('team.create.name')" required :error="fieldErrors.name" class="tc__wide">
          <el-input v-model="form.name" maxlength="80" show-word-limit :placeholder="t('team.create.namePlaceholder')" />
        </el-form-item>
        <el-form-item :label="t('team.create.tag')" :error="fieldErrors.tag">
          <el-input v-model="form.tag" maxlength="12" show-word-limit :placeholder="t('team.create.tagPlaceholder')" />
        </el-form-item>
        <el-form-item :label="t('team.create.rank')" :error="fieldErrors.rank">
          <el-input-number v-model="form.rank" :min="1" :step="1" step-strictly :controls="false" :placeholder="t('team.create.rankPlaceholder')" style="width: 100%" />
        </el-form-item>
        <el-form-item :label="t('team.create.badges')" :error="fieldErrors.badgeCount">
          <el-input-number v-model="form.badgeCount" :min="0" :max="20" :step="1" step-strictly style="width: 100%" />
        </el-form-item>
        <div class="tc__bws">
          <span class="tm-eyebrow">{{ t('team.create.bwsPreview') }}</span>
          <span class="tm-num tc__bwsv">{{ bws != null ? formatDecimal(bws) : '—' }}</span>
        </div>
        <el-form-item :label="t('team.create.description')" :error="fieldErrors.description" class="tc__wide">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit :placeholder="t('team.create.descriptionPlaceholder')" />
        </el-form-item>
      </div>
      <el-alert v-if="error" type="error" :title="error" :closable="false" show-icon class="tc__err" />
      <TmButton type="submit" variant="primary" size="lg" icon-left="plus" :loading="saving">{{ t('team.create.submitBtn') }}</TmButton>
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
