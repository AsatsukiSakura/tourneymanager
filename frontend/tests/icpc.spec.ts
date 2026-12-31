import { afterEach, expect, it, vi } from 'vitest'
import { nextTick, ref } from 'vue'
import { mount, shallowMount, flushPromises, enableAutoUnmount } from '@vue/test-utils'
import { useIcpcConsole } from '@/composables/useIcpcConsole'
import { usePolling } from '@/composables/usePolling'
import { icpc, osu } from '@/api'
import { ApiError } from '@/api/client'
import Lifecycle from '@/components/console/icpc/IcpcLifecyclePanel.vue'
import Entry from '@/components/console/icpc/IcpcAttemptEntry.vue'
import Problem from '@/components/console/icpc/IcpcProblemDrawer.vue'
import { confirmTyped } from '@/components/console/consoleContext'

vi.mock('@/components/console/consoleContext', () => ({
  toastError: vi.fn(), confirmAction: vi.fn(), confirmTyped: vi.fn(),
}))
vi.mock('element-plus', () => ({ ElMessage: { success: vi.fn(), warning: vi.fn() } }))
vi.mock('vue-i18n', async importOriginal => ({
  ...await importOriginal<typeof import('vue-i18n')>(),
  useI18n: () => ({ t: (key: string, vars?: any) => key + (vars?.n ?? '') }),
}))

enableAutoUnmount(afterEach)
afterEach(() => {
  vi.restoreAllMocks()
  vi.clearAllMocks()
  vi.useRealTimers()
})
const board = { tournamentId: 1, rooms: [], problems: [], config: { status: 'LIVE', runNumber: 3 } } as any
const global = { stubs: Object.fromEntries(['ElSwitch', 'ElDialog', 'ElDrawer', 'ElSelect', 'ElInput',
  'ElInputNumber', 'ElOption', 'ElDatePicker', 'ElColorPicker', 'ElCheckbox', 'ElTooltip'].map(k => [k, true])) }

it('invalidates truth synchronously even with filters, 503s and late responses', async () => {
  const id = ref('1')
  const truth = { board, attempts: [{ entrantId: 4, score: 492000 }] } as any
  const masked = { board, attempts: [{ entrantId: 4, score: null, masked: true }] } as any
  const api = vi.spyOn(icpc, 'console').mockResolvedValueOnce(truth)
  let state!: ReturnType<typeof useIcpcConsole>
  mount({ setup() { state = useIcpcConsole(id, ref(true)); return () => null } })
  await flushPromises()
  state.filterEntrantId.value = 4
  expect(state.auditAttempts.value[0].score).toBe(492000)
  const pending = Promise.withResolvers<any>()
  api.mockReturnValueOnce(pending.promise).mockRejectedValueOnce(new ApiError({ status: 503 }))
  void state.load()
  state.includeFrozen.value = false
  expect(state.board.value).toBeNull()
  expect(state.auditAttempts.value).toEqual([])
  await flushPromises()
  expect(state.boardReq.error.value?.status).toBe(503)
  api.mockResolvedValueOnce(masked)
  await state.load()
  pending.resolve(truth)
  await flushPromises()
  expect(state.auditAttempts.value).toEqual(masked.attempts)
  state.filterEntrantId.value = 5
  expect(state.auditAttempts.value).toEqual([])
  expect(api).toHaveBeenCalledTimes(4)
  api.mockResolvedValueOnce(truth).mockResolvedValueOnce(masked)
  state.includeFrozen.value = true
  state.includeFrozen.value = false
  await flushPromises()
  expect(state.allAttempts.value).toEqual(masked.attempts)
  id.value = '2'
  expect(state.board.value).toBeNull()
  expect(state.filterEntrantId.value).toBeNull()
})

it('keeps pre-mount stop, pauses in background and stops on unmount', async () => {
  vi.useFakeTimers()
  const tick = vi.fn()
  const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible')
  let polling!: ReturnType<typeof usePolling>
  const wrapper = mount({ setup() {
    polling = usePolling(tick, 100)
    polling.stop()
    return () => null
  } })
  await vi.advanceTimersByTimeAsync(200)
  expect(tick).not.toHaveBeenCalled()
  polling.restart()
  await vi.advanceTimersByTimeAsync(100)
  visibility.mockReturnValue('hidden')
  await vi.advanceTimersByTimeAsync(300)
  expect(tick).toHaveBeenCalledTimes(1)
  visibility.mockReturnValue('visible')
  document.dispatchEvent(new Event('visibilitychange'))
  wrapper.unmount()
  await vi.advanceTimersByTimeAsync(200)
  expect(tick).toHaveBeenCalledTimes(2)
})

function panel(data = board) {
  return shallowMount(Lifecycle, { global, props: { tournamentId: '1', board: data, includeFrozen: true,
    stale: false, canManage: true, canMatch: true, lastSyncSummary: null } })
}

it('requires a current database count and explicit confirmation, including zero', async () => {
  const preview = { tournamentId: 1, count: 0, revision: 5 }
  const api = vi.spyOn(icpc, 'resetPreview').mockRejectedValueOnce(new Error('503'))
    .mockResolvedValueOnce({ ...preview, count: 300 }).mockResolvedValue(preview)
  const reset = vi.spyOn(icpc, 'reset').mockResolvedValue(board)
  const wrapper = panel()
  const vm = wrapper.vm as any
  await vm.resetContest()
  expect(confirmTyped).not.toHaveBeenCalled()
  vi.mocked(confirmTyped).mockResolvedValueOnce(false).mockResolvedValueOnce(true)
  await vm.resetContest()
  expect(confirmTyped).toHaveBeenCalledWith('console.icpc.resetConfirm300', 'RESET', expect.any(String))
  expect(reset).not.toHaveBeenCalled()
  await vm.resetContest()
  expect(reset).toHaveBeenCalledWith('1', preview)
  await wrapper.setProps({ stale: true })
  await vm.resetContest()
  expect(api).toHaveBeenCalledTimes(3)
})

it('preserves committed progress and stops the queue on an unknown outcome', async () => {
  const api = vi.spyOn(icpc, 'importRoom').mockResolvedValueOnce({ importedValid: 1 } as any)
    .mockRejectedValueOnce(new ApiError({ code: 'TIMEOUT' }))
  const wrapper = panel({ ...board, rooms: [1, 2, 3].map(id => ({ entrantId: id, mpMatchId: id, members: [] })) })
  await (wrapper.vm as any).syncAllRooms()
  expect(api).toHaveBeenCalledTimes(2)
  expect(api).toHaveBeenLastCalledWith('1', 2, { expectedMatchId: 2, expectedRunNumber: 3 })
  expect(wrapper.emitted('syncSummary')?.at(-1)?.[0]).toMatchObject({ roomsAttempted: 2, roomsSucceeded: 1, roomsFailed: 1 })
})

it('clears score drafts on team change and distinguishes missing scores from zero', async () => {
  const vm = shallowMount(Entry, { global, props: { tournamentId: '1', config: board.config,
    rooms: [], problems: [], canMatch: true } }).vm as any
  vm.draft.entrantId = 1
  await nextTick()
  Object.assign(vm.draft, { playerOsuUserId: 7, problemId: 3 })
  expect(vm.isValid).toBe(false)
  vm.draft.score = 0
  expect(vm.isValid).toBe(true)
  vm.draft.entrantId = 2
  await nextTick()
  expect(vm.draft.score).toBeNull()
  expect(vm.draft.playerOsuUserId).toBeNull()
})

it('binds applied metadata to the map ID and ignores late lookups', async () => {
  const late = Promise.withResolvers<any>()
  const info = { id: 123, artist: 'A', title: 'T', status: 'ranked', bpm: 150 } as any
  vi.spyOn(osu, 'beatmap').mockResolvedValueOnce(info).mockReturnValueOnce(late.promise)
  const vm = shallowMount(Problem, { global, props: { tournamentId: '1', modelValue: true,
    problem: null, existingProblems: [], status: 'SETUP' } }).vm as any
  vm.beatmapInput = '123'
  await vm.lookupBeatmap()
  vm.applyLookupResult()
  expect(vm.form).toMatchObject({ title: 'T', mapStatus: 'RANKED', bpm: 150 })
  const request = vm.lookupBeatmap()
  vm.beatmapInput = '456'
  late.resolve(info)
  await request
  vm.applyLookupResult()
  expect(vm.lookupResult).toBeNull()
  expect(vm.form).toMatchObject({ title: '', artist: '', mapStatus: '', bpm: null })
  vm.form.title = 'Manual'
  vm.beatmapInput = '789'
  expect(vm.form.title).toBe('')
})
