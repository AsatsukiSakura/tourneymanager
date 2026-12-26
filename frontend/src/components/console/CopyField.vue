<script setup lang="ts">
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import TmIcon from '@/components/TmIcon.vue'
import { copyText } from './consoleContext'

const { t } = useI18n()

/** Mono read-only value + copy button with an aria-live confirmation. */
const props = defineProps({
  value: { type: String, default: '' },
  label: { type: String, default: '' },
})

const copied = ref(false)
let timer: ReturnType<typeof setTimeout> | undefined

async function copy() {
  const ok = await copyText(props.value)
  if (ok) {
    copied.value = true
    clearTimeout(timer)
    timer = setTimeout(() => (copied.value = false), 1600)
  } else {
    ElMessage.warning(t('common.copyFailed'))
  }
}
</script>

<template>
  <div class="cf">
    <span v-if="label" class="tm-eyebrow cf__label">{{ label }}</span>
    <div class="cf__box">
      <code class="cf__value tm-num" :title="value">{{ value }}</code>
      <button type="button" class="cf__btn" :aria-label="`${t('common.copy')} ${label || ''}`" @click="copy">
        <TmIcon :name="copied ? 'check' : 'copy'" :size="15" />
        <span>{{ copied ? t('common.copied') : t('common.copy') }}</span>
      </button>
    </div>
    <span class="sr-only" aria-live="polite">{{ copied ? t('common.copiedAria') : '' }}</span>
  </div>
</template>

<style scoped>
.cf {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}

.cf__box {
  display: flex;
  align-items: stretch;
  min-width: 0;
  border: 1px solid var(--border-control);
  border-radius: var(--radius-control);
  background: var(--surface-2);
  overflow: hidden;
}

.cf__value {
  flex: 1;
  min-width: 0;
  padding: 9px 12px;
  font-size: 0.8125rem;
  white-space: nowrap;
  overflow-x: auto;
  scrollbar-width: thin;
}

.cf__btn {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 0 14px;
  border: 0;
  border-left: 1px solid var(--border-control);
  background: var(--surface);
  color: var(--accent-text);
  font-size: 0.8125rem;
  font-weight: 600;
}

.cf__btn:hover {
  background: var(--accent-subtle);
}
</style>
