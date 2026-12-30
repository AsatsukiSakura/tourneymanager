<script setup lang="ts">
import type { IcpcTeamRoomView } from '@/api/types'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import { icpc as icpcApi, isApiError } from '@/api'
import { toastError } from '@/components/console/consoleContext'
import { OSU_MATCH_URL } from '@/utils/labels'
import TmButton from '@/components/TmButton.vue'
import TmIcon from '@/components/TmIcon.vue'

const props = defineProps<{
  tournamentId: string
  room: IcpcTeamRoomView
  isCaptain: boolean
}>()

const emit = defineEmits<{
  bound: [room: IcpcTeamRoomView]
}>()

const { t: tr } = useI18n()

/**
 * Isolated draft store keyed by `${tournamentId}:${entrantId}` so background
 * polling never wipes captain edits and switching tournaments never leaks state.
 */
const drafts = reactive(new Map<string, string>())
const editing = ref(false)
const submitting = ref(false)
const fieldError = ref('')

const draftKey = computed(() => `${props.tournamentId}:${props.room.entrantId}`)
const serverLink = computed(() => props.room.mpLink || '')
const isBound = computed(() => !!props.room.mpMatchId || !!serverLink.value)
const showEditor = computed(() => props.isCaptain && (!isBound.value || editing.value))

const inputValue = computed({
  get() {
    const key = draftKey.value
    if (drafts.has(key)) return drafts.get(key) ?? ''
    return serverLink.value
  },
  set(val: string) {
    drafts.set(draftKey.value, val)
    fieldError.value = ''
  },
})

const dirty = computed(() => {
  const key = draftKey.value
  const current = (drafts.has(key) ? drafts.get(key) ?? '' : serverLink.value).trim()
  return current.length > 0 && current !== serverLink.value.trim()
})

const matchHref = computed(() => {
  if (props.room.mpMatchId) return OSU_MATCH_URL(props.room.mpMatchId)
  return OSU_MATCH_URL(props.room.mpLink)
})

// Reset local editor/error flags when switching team or tournament (keep per-key draft map intact).
watch(draftKey, () => {
  editing.value = false
  fieldError.value = ''
})

function startEdit() {
  drafts.set(draftKey.value, serverLink.value)
  fieldError.value = ''
  editing.value = true
}

function cancelEdit() {
  drafts.delete(draftKey.value)
  fieldError.value = ''
  editing.value = false
}

async function copyLink() {
  const text = matchHref.value || serverLink.value
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(tr('common.copied'))
  } catch {
    ElMessage.warning(tr('common.copyFailed'))
  }
}

async function submitBind() {
  if (!props.isCaptain || submitting.value || !dirty.value) return
  const raw = inputValue.value.trim()
  if (!raw) return
  submitting.value = true
  fieldError.value = ''
  try {
    const updated = await icpcApi.bindRoom(props.tournamentId, props.room.entrantId, { mpLink: raw })
    drafts.delete(draftKey.value)
    editing.value = false
    ElMessage.success(tr('icpc.roomBound'))
    emit('bound', updated)
  } catch (e) {
    if (isApiError(e) && (e.code === 'MP_LINK_IN_USE' || e.code === 'INVALID_MP_LINK' || e.code === 'MP_LINK_CHANGED')) {
      const codeKey = `errors.codes.${e.code}`
      const localized = tr(codeKey)
      fieldError.value = localized !== codeKey ? localized : e.message
    }
    toastError(e)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="panel panel--quiet icpc-bind" :aria-label="tr('icpc.myRoomEyebrow')">
    <div class="icpc-bind__left">
      <span class="icpc-bind__icon" aria-hidden="true">
        <TmIcon name="broadcast" :size="18" />
      </span>
      <div class="icpc-bind__id">
        <p class="tm-eyebrow">{{ tr('icpc.myRoomEyebrow') }}</p>
        <p class="icpc-bind__team">
          <span v-if="room.teamTag" class="tm-num tm-muted">[{{ room.teamTag }}]</span>
          <span>{{ room.teamName }}</span>
        </p>
      </div>
    </div>

    <div class="icpc-bind__mid">
      <template v-if="showEditor">
        <form class="icpc-bind__form" @submit.prevent="submitBind">
          <el-input
            v-model="inputValue"
            clearable
            :disabled="submitting"
            placeholder="https://osu.ppy.sh/community/matches/123456"
          />
          <p v-if="fieldError" class="tm-xs icpc-bind__err" role="alert">{{ fieldError }}</p>
          <p v-else class="tm-xs tm-muted">{{ tr('icpc.myRoomHint') }}</p>
        </form>
      </template>

      <template v-else-if="isBound">
        <div class="icpc-bind__bound">
          <span class="tm-num icpc-bind__mpid">
            {{ room.mpMatchId ? `#${room.mpMatchId}` : room.mpLink }}
          </span>
          <div class="cluster">
            <TmButton v-if="matchHref" variant="ghost" size="sm" icon-left="external" :href="matchHref" target="_blank">
              {{ tr('icpc.openMatch') }}
            </TmButton>
            <TmButton variant="ghost" size="sm" icon-left="copy" @click="copyLink">
              {{ tr('common.copy') }}
            </TmButton>
            <TmButton v-if="isCaptain" variant="ghost" size="sm" icon-left="pencil" @click="startEdit">
              {{ tr('icpc.changeRoom') }}
            </TmButton>
          </div>
        </div>
      </template>

      <template v-else>
        <div class="icpc-bind__readonly">
          <span class="tm-sm tm-secondary">{{ tr('icpc.noRoomYet') }}</span>
          <span class="tm-xs tm-muted">{{ tr('icpc.captainOnly') }}</span>
        </div>
      </template>
    </div>

    <div v-if="showEditor" class="icpc-bind__right">
      <TmButton
        v-if="editing"
        variant="ghost"
        size="sm"
        :disabled="submitting"
        @click="cancelEdit"
      >
        {{ tr('common.cancel') }}
      </TmButton>
      <TmButton
        variant="primary"
        size="sm"
        :loading="submitting"
        :disabled="!dirty || submitting"
        class="icpc-bind__submit"
        @click="submitBind"
      >
        {{ tr('icpc.bindRoom') }}
      </TmButton>
    </div>
  </section>
</template>

<style scoped>
.icpc-bind {
  padding: 12px 16px;
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  gap: 12px 16px;
  align-items: center;
}

.icpc-bind__left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.icpc-bind__icon {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: var(--radius-control);
  background: var(--accent-subtle);
  border: 1px solid var(--accent-border);
  color: var(--accent-text);
  flex: none;
}

.icpc-bind__id {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.icpc-bind__team {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 0.875rem;
  font-weight: 600;
  color: var(--text);
}

.icpc-bind__mid {
  min-width: 0;
}

.icpc-bind__form {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.icpc-bind__err {
  color: var(--danger-text);
}

.icpc-bind__bound {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px 12px;
}

.icpc-bind__mpid {
  font-size: 0.875rem;
  font-weight: 700;
  color: var(--text);
}

.icpc-bind__readonly {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.icpc-bind__right {
  display: flex;
  align-items: center;
  gap: 8px;
}

@media (max-width: 767px) {
  .icpc-bind {
    grid-template-columns: 1fr;
    align-items: stretch;
  }

  .icpc-bind__right {
    flex-direction: column-reverse;
    align-items: stretch;
  }

  .icpc-bind__submit {
    width: 100%;
  }
}
</style>
