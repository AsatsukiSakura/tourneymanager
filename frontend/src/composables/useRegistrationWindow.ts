import { computed, onScopeDispose, ref, watch, type Ref } from 'vue'
import type { TournamentDetail } from '@/api/types'
import { parseShanghai, registrationWindowState } from '@/utils/format'

export function useRegistrationWindow(tournament: Readonly<Ref<TournamentDetail | null | undefined>>) {
  const now = ref(new Date())
  let timer: ReturnType<typeof setTimeout> | undefined
  function update() {
    clearTimeout(timer)
    now.value = new Date()
    const t = tournament.value
    if (!t) return
    const start = parseShanghai(t.registrationOpensAt)
    const end = parseShanghai(t.registrationClosesAt)
    const time = now.value.getTime()
    const next = [start?.getTime() ?? 0, (end?.getTime() ?? 0) + 1].filter(x => x > time)
    if (next.length) timer = setTimeout(update, Math.min(2147483647, Math.min(...next) - time))
  }
  watch(tournament, update, { immediate: true })
  document.addEventListener('visibilitychange', update)
  onScopeDispose(() => {
    clearTimeout(timer)
    document.removeEventListener('visibilitychange', update)
  })
  return computed(() => registrationWindowState(tournament.value, now.value))
}
