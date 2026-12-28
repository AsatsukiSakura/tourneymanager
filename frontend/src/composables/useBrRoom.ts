import { computed, onScopeDispose, ref, watch, type Ref } from 'vue'
import { battleRoyale, type ApiId } from '@/api'
import type { BrRoomDetailView } from '@/api/types'
import { useAsync } from './useAsync'

export function useBrRoom(tid: Readonly<Ref<ApiId>>) {
  const activeRoomId = ref<number | null>(null)
  const roomReq = useAsync((args: { tid: ApiId; roomId: number }, signal: AbortSignal) =>
    battleRoyale.roomDetail(args.tid, args.roomId, { signal }))
  const room = computed(() => {
    const data = roomReq.data.value
    return data?.summary.id === activeRoomId.value ? data : null
  })
  let epoch = 0
  watch([tid, activeRoomId], () => {
    epoch++
    roomReq.reset()
  }, { flush: 'sync' })
  onScopeDispose(() => { epoch++ })
  async function selectRoom(roomId: number) {
    activeRoomId.value = roomId
    await roomReq.run({ tid: tid.value, roomId })
  }
  async function commitRoom(request: Promise<BrRoomDetailView>) {
    const version = ++epoch
    roomReq.invalidate()
    const result = await request
    if (version !== epoch || result.summary.id !== activeRoomId.value) return false
    roomReq.commit(result)
    return true
  }
  return { activeRoomId, roomReq, room, selectRoom, commitRoom }
}
