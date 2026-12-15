<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { Filter, Search, Star } from 'lucide-vue-next'
import { apiJson } from '../api'
import { useInfiniteList } from '../useInfiniteList'

const keyword = ref('')
const genre = ref('全部')
const status = ref('全部')
const sortBy = ref('default')
const filterOpen = ref(false)
const mediaType = ref('ANIME')
const shows = ref([])
const loading = ref(true)
const loadError = ref('')
const category = ref('')

const genres = ref(['全部'])
const categoryTitle = computed(() => {
  if (category.value && !['番剧', '电影'].includes(category.value)) return `${category.value}作品`
  return mediaType.value === 'MOVIE' ? '电影库' : '番剧库'
})

const showsList = useInfiniteList({
  limit: 10,
  immediate: false,
  fetcher: (offset, limit) => apiJson(
    `/api/anime/page?mediaType=${mediaType.value}&genre=${encodeURIComponent(genre.value)}`
    + `&status=${encodeURIComponent(status.value)}&keyword=${encodeURIComponent(keyword.value.trim())}`
    + `&sortBy=${sortBy.value}&offset=${offset}&limit=${limit}`
  ).then(result => {
    // 筛选栏标签只在首次加载时初始化，后续翻页/筛选不再覆盖，避免标签顺序抖动
    if (Array.isArray(result.genres) && genres.value.length <= 1) genres.value = result.genres
    return {
      ...result,
      items: (result.items || []).map(item => ({
        ...item,
        desc: item.summary || [...(item.genres || []), item.season].filter(Boolean).join(' · ') || '番剧作品',
        image: item.coverUrl
      }))
    }
  })
})
const filteredShows = showsList.items
const showSentinel = showsList.sentinelRef
const showsLoadingMore = showsList.loading
const showsHasMore = showsList.hasMore
const showsError = showsList.error
const showsTotal = showsList.total

let filterTimer = null
function reloadShows() {
  showsList.reload()
}
watch([keyword, genre, status, sortBy, mediaType], () => {
  window.clearTimeout(filterTimer)
  filterTimer = window.setTimeout(reloadShows, 200)
})

function statusLabel(value) {
  return value === 'AIRING' ? '连载中' : value === 'FINISHED' ? '已完结' : '即将上映'
}
function resetFilters() {
  keyword.value = ''
  genre.value = '全部'
  status.value = '全部'
  sortBy.value = 'default'
  filterOpen.value = false
}
function syncMediaType() {
  const params = new URLSearchParams(window.location.hash.split('?')[1] || '')
  const categoryParam = params.get('category') || ''
  category.value = categoryParam
  mediaType.value = params.get('type') === 'movie' || categoryParam === '电影' ? 'MOVIE' : 'ANIME'
  genre.value = categoryParam && !['番剧', '电影'].includes(categoryParam) ? categoryParam : '全部'
}
function openDetail(show) { window.location.hash = `/detail?id=${show.id}` }
function loadAnime() {
  loading.value = false
  showsList.reload()
}
onMounted(() => { syncMediaType(); loadAnime(); window.addEventListener('hashchange', syncMediaType) })
onUnmounted(() => window.removeEventListener('hashchange', syncMediaType))
</script>

<template>
  <section class="page-view wrap">
    <div class="page-intro"><div><span class="section-kicker">{{ category && !['番剧','电影'].includes(category) ? `CATEGORY / ${category}` : (mediaType === 'MOVIE' ? 'MOVIE INDEX / 2026' : 'ANIME INDEX / REAL RATINGS') }}</span><h1>{{ categoryTitle }}</h1><p>按真实用户评分整理片单，把值得看的故事慢慢逛完。</p></div><div class="index-stat"><b>{{ showsTotal || '—' }}</b><span>{{ mediaType === 'MOVIE' ? '部电影已收录' : '部番剧已收录' }}</span></div></div>
    <div class="filter-bar"><div class="page-search"><Search :size="17" /><input v-model="keyword" placeholder="搜索作品名称" /></div><div class="genre-filter"><button v-for="item in genres" :key="item" :class="{ selected: genre === item }" @click="genre = item">{{ item }}</button></div><button class="filter-button" @click="filterOpen = !filterOpen"><Filter :size="16" /> 筛选</button></div>
    <div v-if="filterOpen" class="filter-panel"><label>播出状态<select v-model="status"><option>全部</option><option value="AIRING">连载中</option><option value="FINISHED">已完结</option><option value="UPCOMING">即将上映</option></select></label><label>排序方式<select v-model="sortBy"><option value="default">默认（系列相邻）</option><option value="score">最高评分</option><option value="count">最多评分人数</option><option value="latest">最新收录</option><option value="title">作品名称</option></select></label><button @click="resetFilters">重置筛选</button></div>
    <p v-if="showsLoadingMore && !filteredShows.length" class="catalog-state">正在读取片单...</p>
    <p v-else-if="showsError" class="catalog-state error">{{ showsError }}</p>
    <p v-else-if="!filteredShows.length" class="catalog-state">没有找到匹配的作品。</p>
    <template v-else><div class="catalog-grid"><article v-for="(show, index) in filteredShows" :key="show.id" class="catalog-card reveal-up" :class="{ 'delay-1': index % 3 === 1, 'delay-2': index % 3 === 2 }"><img :src="show.image" :alt="show.title" /><div class="catalog-copy"><span>{{ statusLabel(show.status) }}</span><h2>{{ show.title }}</h2><div class="catalog-tags"><span v-for="tag in (show.genres || [])" :key="tag">{{ tag }}</span></div><p>{{ show.desc }}</p><div class="catalog-footer"><strong><Star :size="15" fill="currentColor" /> {{ Number(show.score).toFixed(1) }} <small>{{ Number(show.scoreCount).toLocaleString() }}人</small></strong><button class="catalog-detail-button" @click="openDetail(show)">查看详情 →</button></div></div></article></div>
      <div ref="showSentinel" class="infinite-sentinel"></div>
      <p v-if="showsLoadingMore" class="catalog-state">正在加载更多作品...</p>
      <p v-else-if="showsHasMore" class="catalog-state"><button class="load-more-button" @click="showsList.loadMore()">加载更多作品</button></p>
      <p v-else-if="filteredShows.length" class="catalog-state muted">已显示全部 {{ filteredShows.length }} 部作品</p>
    </template>
  </section>
</template>
