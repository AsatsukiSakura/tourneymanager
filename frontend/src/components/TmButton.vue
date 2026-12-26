<script setup lang="ts">
import type { PropType } from 'vue'
import type { RouteLocationRaw } from 'vue-router'
import { computed } from 'vue'
import { RouterLink } from 'vue-router'
import TmIcon from './TmIcon.vue'

/**
 * Brand button. Renders <RouterLink> with `to`, <a> with `href`, otherwise <button>.
 * variant: primary (cobalt ticket) | signal (volt ticket, single highest-emphasis action)
 *          | secondary | ghost | danger | link
 */
const props = defineProps({
  variant: { type: String, default: 'secondary' },
  size: { type: String, default: 'md' },
  to: { type: [String, Object] as PropType<RouteLocationRaw | null>, default: null },
  href: { type: String as PropType<string | null>, default: '' },
  target: { type: String, default: '' },
  type: { type: String, default: 'button' },
  loading: { type: Boolean, default: false },
  disabled: { type: Boolean, default: false },
  block: { type: Boolean, default: false },
  iconLeft: { type: String, default: '' },
  iconRight: { type: String, default: '' },
  ariaLabel: { type: String, default: undefined },
})

const emit = defineEmits<{ click: [event: MouseEvent] }>()

const tag = computed(() => (props.to ? RouterLink : props.href ? 'a' : 'button'))
const isDisabled = computed(() => props.disabled || props.loading)
const ticket = computed(() => props.variant === 'primary' || props.variant === 'signal')
const iconSize = computed(() => (props.size === 'sm' ? 15 : props.size === 'lg' ? 19 : 17))

const attrs = computed(() => {
  if (props.to) return { to: props.to, 'aria-disabled': isDisabled.value || undefined }
  if (props.href) {
    const external = /^https?:\/\//.test(props.href)
    return {
      href: isDisabled.value ? undefined : props.href,
      target: props.target || (external ? '_blank' : undefined),
      rel: external ? 'noopener noreferrer' : undefined,
      'aria-disabled': isDisabled.value || undefined,
    }
  }
  return { type: props.type, disabled: isDisabled.value }
})

function onClick(event: MouseEvent) {
  if (isDisabled.value) {
    event.preventDefault()
    event.stopPropagation()
    return
  }
  emit('click', event)
}
</script>

<template>
  <component
    :is="tag"
    v-bind="attrs"
    class="tm-btn"
    :class="[
      `tm-btn--${variant}`,
      `tm-btn--${size}`,
      { 'tm-btn--block': block, 'is-loading': loading, 'is-disabled': isDisabled, ticket },
    ]"
    :aria-label="ariaLabel"
    :aria-busy="loading || undefined"
    @click="onClick"
  >
    <span v-if="loading" class="tm-btn__spinner" aria-hidden="true" />
    <TmIcon v-else-if="iconLeft" :name="iconLeft" :size="iconSize" />
    <span v-if="$slots.default" class="tm-btn__label"><slot /></span>
    <TmIcon v-if="iconRight && !loading" :name="iconRight" :size="iconSize" />
  </component>
</template>

<style scoped>
.tm-btn {
  --btn-h: var(--h-control-md);
  --btn-bg: var(--surface);
  --btn-fg: var(--text);
  --btn-line: var(--border-control);
  --btn-bg-hover: var(--surface-2);
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: var(--btn-h);
  padding: 0 16px;
  border: 1px solid var(--btn-line);
  border-radius: var(--radius-control);
  background: var(--btn-bg);
  color: var(--btn-fg);
  font-size: 0.875rem;
  font-weight: 600;
  line-height: 1;
  letter-spacing: 0.01em;
  white-space: nowrap;
  text-decoration: none;
  cursor: pointer;
  user-select: none;
  transition: background-color var(--dur-1) var(--ease-out), border-color var(--dur-1) var(--ease-out),
    color var(--dur-1) var(--ease-out), transform var(--dur-1) var(--ease-out);
}

.tm-btn:hover {
  text-decoration: none;
  background: var(--btn-bg-hover);
}

.tm-btn:active:not(.is-disabled) {
  transform: translateY(1px);
}

.tm-btn.ticket {
  border-radius: 0;
  border-color: transparent;
  padding-right: 20px;
}

.tm-btn.ticket:focus-visible {
  outline: none;
  box-shadow: inset 0 0 0 2px var(--focus-offset), inset 0 0 0 4px var(--focus);
}

.tm-btn--sm {
  --btn-h: var(--h-control-sm);
  padding: 0 12px;
  font-size: 0.8125rem;
}

.tm-btn--lg {
  --btn-h: var(--h-control-lg);
  padding: 0 22px;
  font-size: 0.9375rem;
}

.tm-btn--block {
  display: flex;
  width: 100%;
}

.tm-btn--primary {
  --btn-bg: var(--accent);
  --btn-fg: var(--text-on-accent);
  --btn-bg-hover: var(--accent-hover);
}

.tm-btn--signal {
  --btn-bg: var(--signal);
  --btn-fg: var(--text-on-signal);
  --btn-bg-hover: var(--signal-strong);
}

.tm-btn--secondary {
  --btn-bg: var(--surface);
  --btn-fg: var(--text);
  --btn-line: var(--border-control);
  --btn-bg-hover: var(--surface-2);
}

.tm-btn--ghost {
  --btn-bg: transparent;
  --btn-fg: var(--text);
  --btn-line: transparent;
  --btn-bg-hover: var(--surface-3);
}

.tm-btn--danger {
  --btn-bg: transparent;
  --btn-fg: var(--danger-text);
  --btn-line: var(--danger-border);
  --btn-bg-hover: var(--danger-bg);
}

.tm-btn--link {
  --btn-bg: transparent;
  --btn-fg: var(--accent-text);
  --btn-line: transparent;
  --btn-bg-hover: transparent;
  padding: 0 2px;
  height: auto;
  min-height: 24px;
}

.tm-btn--link:hover {
  text-decoration: underline;
}

.tm-btn.is-disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.tm-btn__label {
  overflow: hidden;
  text-overflow: ellipsis;
}

.tm-btn__spinner {
  width: 15px;
  height: 15px;
  border-radius: 50%;
  border: 2px solid currentColor;
  border-right-color: transparent;
  animation: tm-spin 700ms linear infinite;
}

@media (pointer: coarse) {
  .tm-btn {
    min-height: 44px;
  }
}
</style>
