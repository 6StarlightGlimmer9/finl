import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'

/**
 * 滚动加载列表：先渲染第一批，滚动到底部哨兵时再加载下一批，循环直到 hasMore=false。
 *
 * @param {Object} options
 * @param {(offset:number, limit:number) => Promise<{items:Array, total:number, hasMore:boolean}>} options.fetcher
 *        拉取一页数据的函数，返回 { items, total, hasMore }
 * @param {number} [options.limit=10] 每批条数
 * @param {import('vue').Ref|null} [options.rootRef=null] 滚动容器 ref；null 表示用 window 滚动
 * @param {string} [options.rootMargin='160px'] 提前加载阈值
 * @param {boolean} [options.immediate=true] 挂载后立即加载首批
 */
export function useInfiniteList(options) {
  const {
    fetcher,
    limit = 10,
    rootRef = null,
    rootMargin = '160px',
    immediate = true
  } = options

  const items = ref([])
  const loading = ref(false)
  const initialLoading = ref(true)
  const hasMore = ref(false)
  const total = ref(0)
  const error = ref('')
  const sentinelRef = ref(null)

  let observer = null
  let loadStamp = 0 // 防止并发/重复触发

  async function loadPage(reset = false) {
    if (loading.value || (!reset && !hasMore.value && items.value.length > 0)) return
    const stamp = ++loadStamp
    loading.value = true
    error.value = ''
    try {
      const offset = reset ? 0 : items.value.length
      const result = await fetcher(offset, limit)
      if (stamp !== loadStamp) return
      const batch = Array.isArray(result?.items) ? result.items : []
      if (reset) items.value = batch
      else items.value = items.value.concat(batch)
      total.value = Number(result?.total ?? items.value.length)
      hasMore.value = !!result?.hasMore && batch.length > 0
    } catch (e) {
      if (stamp === loadStamp) {
        error.value = e?.message || '加载失败'
        // 失败即停止分页：否则 hasMore 保持 true，哨兵会被反复观察形成无限重试
        hasMore.value = false
      }
    } finally {
      if (stamp === loadStamp) {
        loading.value = false
        initialLoading.value = false
        // 内容不足一屏时哨兵仍在视口内，重新观察会立即回调，自动续加载直到铺满或加载完
        if (hasMore.value) nextTick(reobserve)
      }
    }
  }

  function reload() {
    items.value = []
    hasMore.value = true
    total.value = 0
    loadStamp = 0
    return loadPage(true)
  }

  function setupObserver() {
    if (observer) observer.disconnect()
    const target = sentinelRef.value
    if (!target) return
    observer = new IntersectionObserver(entries => {
      const entry = entries[0]
      if (!entry.isIntersecting) return
      if (loading.value || !hasMore.value) return
      loadPage(false)
    }, { root: rootRef?.value || null, rootMargin, threshold: 0.01 })
    observer.observe(target)
  }

  function reobserve() {
    const target = sentinelRef.value
    if (!observer || !target) {
      setupObserver()
      return
    }
    observer.unobserve(target)
    observer.observe(target)
  }

  onMounted(() => {
    if (immediate) {
      hasMore.value = true
      loadPage(true)
    }
    nextTick(setupObserver)
  })

  // 管理端按标签页 v-if 渲染，哨兵会在切换标签后才出现，需要 watch 补齐观察
  watch(sentinelRef, () => nextTick(setupObserver))
  // root 容器可能在挂载后才渲染出来，watch 以便补齐
  if (rootRef) {
    watch(rootRef, () => nextTick(setupObserver))
  }

  onBeforeUnmount(() => {
    if (observer) observer.disconnect()
  })

  return {
    items,
    loading,
    initialLoading,
    hasMore,
    total,
    error,
    sentinelRef,
    loadMore: () => loadPage(false),
    reload
  }
}
