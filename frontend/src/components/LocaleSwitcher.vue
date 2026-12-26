<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useLocaleStore } from '@/stores/locale'
import TmIcon from './TmIcon.vue'

defineProps({
  /** 'dropdown' for desktop header, 'grid' for mobile drawer. */
  mode: { type: String, default: 'dropdown' },
})

const { t } = useI18n()
const localeStore = useLocaleStore()

const current = computed(() => localeStore.currentOption)
const effective = computed(() => localeStore.effectiveLocale)

function select(code: unknown) {
  localeStore.setLocale(code)
}
</script>

<template>
  <el-dropdown
    v-if="mode === 'dropdown'"
    trigger="click"
    placement="bottom-end"
    class="locale-sw"
    @command="select"
  >
    <button
      type="button"
      class="locale-sw__btn"
      :aria-label="`${t('nav.languageSelect')}: ${current.label}`"
      :title="t('nav.languageSelect')"
    >
      <TmIcon name="globe" :size="16" />
      <span class="locale-sw__code">{{ current.short }}</span>
    </button>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item
          v-for="opt in localeStore.options"
          :key="opt.code"
          :command="opt.code"
          :aria-current="opt.code === effective ? 'true' : undefined"
        >
          <span class="locale-sw__opt" :class="{ 'is-active': opt.code === effective }">
            <span>{{ opt.label }}</span>
            <TmIcon v-if="opt.code === effective" name="check" :size="14" />
          </span>
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>

  <div v-else class="locale-grid" role="group" :aria-label="t('nav.languageSelect')">
    <button
      v-for="opt in localeStore.options"
      :key="opt.code"
      type="button"
      class="locale-grid__btn"
      :class="{ 'is-active': opt.code === effective }"
      :aria-pressed="opt.code === effective"
      :aria-current="opt.code === effective ? 'true' : undefined"
      :lang="opt.code"
      @click="select(opt.code)"
    >
      {{ opt.label }}
    </button>
  </div>
</template>

<style scoped>
.locale-sw__btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  min-width: 56px;
  height: 40px;
  padding: 0 10px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text);
  font-size: 0.8125rem;
  font-weight: 600;
  transition: border-color var(--dur-1) var(--ease-out), background-color var(--dur-1) var(--ease-out);
}

.locale-sw__btn:hover {
  border-color: var(--border-control);
  background: var(--surface-2);
}

.locale-sw__code {
  font-family: var(--font-mono);
  line-height: 1;
}

.locale-sw__opt {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-width: 120px;
}

.locale-sw__opt.is-active {
  font-weight: 700;
  color: var(--accent-text);
}

.locale-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.locale-grid__btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-height: 40px;
  padding: 0 10px;
  border-radius: var(--radius-control);
  border: 1px solid var(--border);
  background: var(--surface);
  color: var(--text-secondary);
  font-size: 0.875rem;
  font-weight: 600;
  transition: border-color var(--dur-1) var(--ease-out), background-color var(--dur-1) var(--ease-out);
}

.locale-grid__btn:hover {
  border-color: var(--border-control);
  color: var(--text);
}

.locale-grid__btn.is-active {
  border-color: var(--accent-border);
  background: var(--accent-subtle);
  color: var(--accent-text);
}

@media (pointer: coarse) {
  .locale-sw__btn,
  .locale-grid__btn {
    min-height: 44px;
  }
}
</style>
