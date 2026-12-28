import { computed, onScopeDispose } from 'vue'
import { tournaments } from '@/api'
import { useAsync } from './useAsync'

export function useWorkspaceAccess(id: string, permission: 'match' | 'mappool' | 'qualifier') {
  const req = useAsync((signal: AbortSignal) => tournaments.get(id, { signal }))
  let active = true
  onScopeDispose(() => { active = false })
  const writable = computed(() => {
    const t = req.data.value
    return !req.loading.value && !req.error.value && !!t && String(t.id) === id && t.status !== 'ARCHIVED'
      && !!t.myPermissions?.includes(permission)
  })
  return { access: req, allowed: () => active && writable.value }
}
