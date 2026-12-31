import { computed, ref, watch, type Ref } from 'vue'
import { icpc } from '@/api'
import { ApiError } from '@/api/client'
import type { IcpcAttemptStatus } from '@/api/types'
import { useAsync } from './useAsync'
import { usePolling } from './usePolling'

export function useIcpcConsole(id: Readonly<Ref<string>>, enabled: Readonly<Ref<boolean>>) {
  const includeFrozen = ref(true)
  const filterEntrantId = ref<number | null>(null)
  const filterProblemId = ref<number | null>(null)
  const filterStatus = ref<IcpcAttemptStatus | ''>('')
  const boardReq = useAsync(async (tid: string, truth: boolean, signal: AbortSignal) => {
    const data = await icpc.console(tid, truth, { signal })
    if (data?.board?.tournamentId !== Number(tid) || !Array.isArray(data.attempts)
        || (!truth && data.board.showingFrozenTruth)) {
      throw new ApiError({ code: 'INVALID_RESPONSE' })
    }
    return data
  })
  const board = computed(() => boardReq.data.value?.board ?? null)
  const allAttempts = computed(() => boardReq.data.value?.attempts ?? [])
  const auditAttempts = computed(() => allAttempts.value.filter(row =>
    (filterEntrantId.value == null || row.entrantId === filterEntrantId.value)
    && (filterProblemId.value == null || row.problemId === filterProblemId.value)
    && (!filterStatus.value || row.status === filterStatus.value)))

  async function load() {
    if (id.value && enabled.value) return boardReq.run(id.value, includeFrozen.value)
  }
  watch([id, enabled], () => {
    filterEntrantId.value = null
    filterProblemId.value = null
    filterStatus.value = ''
  }, { flush: 'sync' })
  watch([id, enabled, includeFrozen], () => {
    boardReq.reset()
    void load()
  }, { immediate: true, flush: 'sync' })

  usePolling(() => {
    const cfg = board.value?.config
    if (!boardReq.loading.value && (cfg?.status === 'LIVE' || cfg?.scoreboardFrozen)) return load()
  }, 10000, { immediate: false })
  return { boardReq, board, allAttempts, auditAttempts, filterEntrantId, filterProblemId,
    filterStatus, includeFrozen, load }
}
