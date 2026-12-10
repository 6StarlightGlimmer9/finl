<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { ArrowUpRight, BookOpen, PenLine, Search, Sparkles, Star, ThumbsUp, X } from 'lucide-vue-next'
import { apiJson, getStoredUser, showToast } from '../api'
import { useInfiniteList } from '../useInfiniteList'

const writers = ref([])
const stats = ref({ total: 0, writers: 0, likes: 0, avgScore: 0 })
const animeOptions = ref([])
const keyword = ref('')
const sortBy = ref('latest')
const expanded = ref([])
const writing = ref(false)
const loading = ref(true)
const notice = ref('')
const draft = ref({ animeId: '', title: '', content: '', score: 9 })

function requireLogin(message) {
  if (getStoredUser()) return true
  window.dispatchEvent(new CustomEvent('screenroom:login-required', { detail: { message } }))
  return false
}
function formatDate(value) { return value ? String(value).replace('T', ' ').slice(0, 16) : '' }
function excerpt(text) {
  const content = String(text || '')
  return content.length > 150 ? `${content.slice(0, 150)}…` : content
}
function resetDraft() { draft.value = { animeId: animeOptions.value[0]?.id || '', title: '', content: '', score: 9 } }

const reviewsList = useInfiniteList({
  limit: 10,
  immediate: false,
  fetcher: (offset, limit) => apiJson(`/api/reviews/page?sort=${sortBy.value}&keyword=${encodeURIComponent(keyword.value.trim())}&offset=${offset}&limit=${limit}`)
})
const reviews = reviewsList.items
const displayReviews = reviews
const reviewSentinel = reviewsList.sentinelRef
const reviewsLoadingMore = reviewsList.loading
const reviewsHasMore = reviewsList.hasMore

const hotGenres = ref([])
let searchTimer = null
function reloadReviews() {
  reviewsList.reload()
}
watch([keyword, sortBy], () => {
  window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(reloadReviews, 250)
})

async function load() {
  loading.value = true
  notice.value = ''
  try {
    const [reviewData, animeList] = await Promise.all([apiJson('/api/reviews?limit=100'), apiJson('/api/anime')])
    stats.value = reviewData.stats || stats.value
    writers.value = reviewData.writers || []
    const counts = {}
    ;(reviewData.reviews || []).forEach(review => (review.genres || []).forEach(name => { counts[name] = (counts[name] || 0) + 1 }))
    hotGenres.value = Object.entries(counts).sort((a, b) => b[1] - a[1]).slice(0, 8).map(([name, count]) => ({ name, count }))
    animeOptions.value = Array.isArray(animeList) ? animeList : []
    resetDraft()
    reviewsList.reload()
  } catch (error) {
    notice.value = error.message
  } finally {
    loading.value = false
  }
}
function openWriting() {
  if (!requireLogin('登录后可发表漫评')) return
  if (!draft.value.animeId && animeOptions.value.length) draft.value.animeId = animeOptions.value[0].id
  writing.value = true
}
async function publishReview() {
  if (!requireLogin('登录后可发布漫评')) return
  if (!draft.value.animeId || !draft.value.title.trim() || !draft.value.content.trim()) {
    showToast('请填写关联作品、标题和正文', 'error')
    return
  }
  try {
    const created = await apiJson('/api/reviews', {
      method: 'POST',
      body: JSON.stringify({
        animeId: Number(draft.value.animeId),
        title: draft.value.title.trim(),
        content: draft.value.content.trim(),
        score: Number(draft.value.score)
      })
    })
    reviews.value.unshift(created)
    stats.value.total = Number(stats.value.total || 0) + 1
    resetDraft()
    writing.value = false
    showToast('漫评已发布')
  } catch (error) {
    showToast(error.message, 'error')
  }
}
async function toggleLike(review) {
  if (!requireLogin('登录后可点赞漫评')) return
  try {
    const result = await apiJson(`/api/reviews/${review.id}/like`, { method: 'POST' })
    review.liked = result.liked
    review.likes = result.likes
  } catch (error) {
    showToast(error.message, 'error')
  }
}
function toggleExpanded(id) {
  expanded.value = expanded.value.includes(id) ? expanded.value.filter(item => item !== id) : [...expanded.value, id]
}
function openAnime(id) { window.location.hash = `/detail?id=${id}` }

onMounted(load)
</script>

<template>
  <section class="page-view wrap social-page reviews-page">
    <div class="page-intro social-intro">
      <div>
        <span class="section-kicker">EDITORIAL / 我们的主打</span>
        <h1>漫评</h1>
        <p>认真写下观看之后，仍然留在心里的那一点感受。这里不比谁写得快，只比谁写得更诚实：关联具体作品、给出自己的分数、带上作品标签，再从一个被留住的镜头、一次沉默或一段配乐出发，把判断的来处写清楚。48 个演示账号共同参与长评、点赞与写作榜，让不同口味、不同观看经验能在这里并排出现。</p>
        <div class="social-stats">
          <span><b>{{ stats.total || 0 }}</b> 篇长评</span>
          <span><b>{{ stats.writers || 0 }}</b> 位作者</span>
          <span><b>{{ stats.likes || 0 }}</b> 次共鸣</span>
          <span><b>{{ Number(stats.avgScore || 0).toFixed(1) }}</b> 平均打分</span>
        </div>
      </div>
      <button class="primary-button" @click="openWriting"><PenLine :size="16" /> 写一篇漫评</button>
    </div>

    <div class="social-banner reviews-banner">
      <div><span class="section-kicker">DIFFERENT FROM BILIBILI</span><h2>把短评沉淀成一篇能被读完的文章</h2><p>这里不按播放量排观点，而是按作品、评分、标签和作者把长评组织起来：你可以顺着一部番找到所有认真写过的角度，也可以从写作榜发现最近持续输出的人。最新、最多共鸣、最高打分三种流线，让快读与慢读都有自己的入口。</p></div>
      <Sparkles :size="52" />
    </div>

    <div class="social-layout">
      <div class="social-main">
        <div class="social-toolbar">
          <label class="social-search"><Search :size="17" /><input v-model="keyword" placeholder="搜索漫评、作品或作者" /></label>
          <select v-model="sortBy"><option value="latest">最新发布</option><option value="hot">最多共鸣</option><option value="score">最高打分</option></select>
        </div>
        <p v-if="loading" class="catalog-state">正在读取漫评...</p>
        <p v-else-if="notice" class="catalog-state error">{{ notice }}</p>
        <p v-else-if="!displayReviews.length" class="catalog-state">没有匹配的漫评，换个关键词试试。</p>
        <article v-for="review in displayReviews" :key="review.id" class="editorial-card">
          <img class="editorial-cover" :src="review.animeCover" :alt="review.animeTitle" @click="openAnime(review.animeId)" />
          <div class="editorial-body">
            <div class="editorial-meta">
              <span class="editorial-avatar">{{ (review.nickname || review.username || '漫').slice(0, 1) }}</span>
              <div><b>{{ review.nickname || review.username }}</b><small>{{ formatDate(review.createdAt) }} · 关联《{{ review.animeTitle }}》</small></div>
              <span class="editorial-score"><Star :size="14" fill="currentColor" /> {{ Number(review.score).toFixed(1) }}</span>
            </div>
            <h2>{{ review.title }}</h2>
            <div class="editorial-tags"><span v-for="genre in review.genres" :key="genre">{{ genre }}</span><span><BookOpen :size="12" /> {{ review.readMinutes }} 分钟阅读</span></div>
            <p class="editorial-text">{{ expanded.includes(review.id) ? review.content : excerpt(review.content) }}</p>
            <div class="editorial-actions">
              <button class="like-button" :class="{ liked: review.liked }" @click="toggleLike(review)"><ThumbsUp :size="14" /> {{ review.likes }}</button>
              <button class="ghost-button" @click="toggleExpanded(review.id)">{{ expanded.includes(review.id) ? '收起' : '阅读全文' }}</button>
              <button class="text-link" @click="openAnime(review.animeId)">查看作品 <ArrowUpRight :size="14" /></button>
            </div>
          </div>
        </article>
        <div ref="reviewSentinel" class="infinite-sentinel"></div>
        <p v-if="reviewsLoadingMore" class="catalog-state">正在加载更多漫评...</p>
        <p v-else-if="reviewsHasMore" class="catalog-state"><button class="load-more-button" @click="reviewsList.loadMore()">加载更多漫评</button></p>
        <p v-else-if="displayReviews.length" class="catalog-state muted">已显示全部 {{ displayReviews.length }} 篇漫评</p>
      </div>

      <aside class="social-side">
        <section class="side-card"><h3>本周写作榜</h3><p class="side-card-intro">按长评数量与累计共鸣排序，持续记录谁最近把观感写成了完整文章。</p><p v-if="!writers.length" class="side-empty">还没有作者数据。</p><div v-for="(writer, index) in writers" :key="writer.nickname" class="writer-row"><b>{{ String(index + 1).padStart(2, '0') }}</b><span>{{ writer.nickname }}</span><small>{{ writer.count }} 篇 · {{ writer.likes }} 赞</small></div></section>
        <section class="side-card"><h3>热门标签</h3><p class="side-card-intro">从已被反复讨论的作品标签进入长评流，快速找到同一类型下的不同观点。</p><div class="tag-cloud"><button v-for="tag in hotGenres" :key="tag.name" @click="keyword = tag.name">{{ tag.name }} <small>{{ tag.count }}</small></button></div></section>
        <section class="side-card side-cta"><BookOpen :size="26" /><h3>写一篇属于你的长评</h3><p>选一部作品，给一个分数，再从一个具体片段写起：哪一幕让你停下来，哪个角色改变了判断，哪些细节值得二刷验证。发布后会立即进入长评流、写作榜与点赞数据。</p><button class="primary-button full" @click="openWriting">开始写作</button></section>
      </aside>
    </div>

    <div v-if="writing" class="modal-backdrop" @click.self="writing = false">
      <div class="write-modal social-modal">
        <button class="close-button" @click="writing = false"><X :size="18" /></button>
        <span class="section-kicker">NEW REVIEW</span><h2>写下你的观感</h2>
        <label>关联作品<select v-model.number="draft.animeId"><option v-for="item in animeOptions" :key="item.id" :value="item.id">{{ item.title }}</option></select></label>
        <label>你的打分<input v-model.number="draft.score" type="number" min="1" max="10" /></label>
        <label>标题<input v-model="draft.title" placeholder="给这篇漫评起个标题" /></label>
        <label>正文<textarea v-model="draft.content" rows="7" placeholder="这次观看，哪一个瞬间留了下来？"></textarea></label>
        <button class="primary-button full" @click="publishReview">发布漫评</button>
      </div>
    </div>
  </section>
</template>
