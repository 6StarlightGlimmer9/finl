<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import {
  Activity, BarChart3, Film, Image as ImageIcon, LogOut, MessageCircle, Pencil, Plus,
  RotateCcw, Save, ShieldCheck, Tags, Trash2, Users, Check, X
} from 'lucide-vue-next'
import { adminJson, clearStoredAdmin, getStoredAdmin, onAuthExpired, setStoredAdmin } from './api'
import { useInfiniteList } from './useInfiniteList'

const admin = ref(getStoredAdmin())
const isAuthed = computed(() => !!admin.value?.token && admin.value?.scope === 'ADMIN')
const activeTab = ref('overview')
const notice = ref('')
const noticeError = ref(false)
const saving = ref(false)

// 登录表单
const username = ref('')
const password = ref('')
const loggingIn = ref(false)
const loginError = ref('')

// 数据
const overview = ref({ users: 0, anime: 0, ratings: 0, comments: 0, averageScore: 0 })
const analytics = ref({ categories: [], statuses: [], topAnime: [], ratingHistogram: new Array(10).fill(0), watchStats: [], activity: [], activeUsers: 0 })
const community = ref({ topics: [], groups: [], events: [], posts: [] })
const genres = ref([])

// 大列表采用滚动分页：首屏仅加载 10 条，滚动到底部再加载下一批
const PAGE_LIMIT = 10
const commentFeed = useInfiniteList({
  limit: PAGE_LIMIT, immediate: false,
  fetcher: (offset, limit) => adminJson(`/api/admin/comments/page?offset=${offset}&limit=${limit}`)
})
const reviewFeed = useInfiniteList({
  limit: PAGE_LIMIT, immediate: false,
  fetcher: (offset, limit) => adminJson(`/api/admin/reviews/page?offset=${offset}&limit=${limit}`)
})
const userFeed = useInfiniteList({
  limit: PAGE_LIMIT, immediate: false,
  fetcher: (offset, limit) => adminJson(`/api/admin/users/page?offset=${offset}&limit=${limit}`)
})
const animeFeed = useInfiniteList({
  limit: PAGE_LIMIT, immediate: false,
  fetcher: (offset, limit) => adminJson(`/api/anime/page?offset=${offset}&limit=${limit}`)
})
const comments = commentFeed.items
const reviews = reviewFeed.items
const users = userFeed.items
const anime = animeFeed.items
// 模板中使用的哨兵与状态（模板只解包顶层 ref）
const commentSentinel = commentFeed.sentinelRef
const commentLoading = commentFeed.loading
const commentHasMore = commentFeed.hasMore
const commentTotal = commentFeed.total
const reviewSentinel = reviewFeed.sentinelRef
const reviewLoading = reviewFeed.loading
const reviewHasMore = reviewFeed.hasMore
const reviewTotal = reviewFeed.total
const userSentinel = userFeed.sentinelRef
const userLoading = userFeed.loading
const userHasMore = userFeed.hasMore
const userTotal = userFeed.total
const animeSentinel = animeFeed.sentinelRef
const animeLoading = animeFeed.loading
const animeHasMore = animeFeed.hasMore
const animeTotal = animeFeed.total

const form = reactive({
  id: null, title: '', originalTitle: '', summary: '', coverUrl: '', pvUrl: '',
  season: '', mediaType: 'ANIME', status: 'UPCOMING', genres: ''
})
const genreName = ref('')

const tabs = [
  { key: 'overview', label: '数据概览', icon: Activity },
  { key: 'analytics', label: '数据洞察', icon: BarChart3 },
  { key: 'comments', label: '评论审核', icon: MessageCircle },
  { key: 'reviews', label: '漫评管理', icon: Pencil },
  { key: 'community', label: '社群管理', icon: Users },
  { key: 'genres', label: '标签管理', icon: Tags },
  { key: 'anime', label: '作品与图片', icon: Film },
  { key: 'users', label: '用户管理', icon: ShieldCheck }
]

let offAuthExpired = null

function show(message, error = false) {
  notice.value = message
  noticeError.value = error
  window.clearTimeout(show._timer)
  show._timer = window.setTimeout(() => { notice.value = '' }, 3200)
}
function formatDate(value) {
  return value ? String(value).replace('T', ' ').slice(0, 19) : '—'
}
function barWidth(value, max) {
  return `${max > 0 ? Math.round(Number(value) / max * 100) : 0}%`
}

async function login() {
  loginError.value = ''
  if (!username.value.trim() || !password.value) {
    loginError.value = '请输入账号和密码'
    return
  }
  loggingIn.value = true
  try {
    const data = await adminJson('/api/admin/login', {
      method: 'POST',
      body: JSON.stringify({ username: username.value.trim(), password: password.value })
    })
    if (data.scope !== 'ADMIN') {
      loginError.value = '该账号不是管理员会话'
      return
    }
    setStoredAdmin(data)
    admin.value = data
    password.value = ''
    await loadAll()
    show(`欢迎回来，${data.nickname || data.username}`)
  } catch (error) {
    loginError.value = error.message
  } finally {
    loggingIn.value = false
  }
}

function logout() {
  adminJson('/api/auth/logout', { method: 'POST' }).catch(() => {})
  clearStoredAdmin()
  admin.value = null
  username.value = ''
  password.value = ''
}

async function loadAll() {
  try {
    // 统计/社群/标签数据量小，仍一次性加载；大列表走滚动分页
    const [overviewData, analyticsData, communityData, genreData] = await Promise.all([
      adminJson('/api/admin/overview'),
      adminJson('/api/admin/analytics'),
      adminJson('/api/admin/community'),
      adminJson('/api/admin/genres')
    ])
    overview.value = overviewData
    analytics.value = analyticsData
    community.value = communityData
    genres.value = genreData
    await Promise.all([
      commentFeed.reload(),
      reviewFeed.reload(),
      userFeed.reload(),
      animeFeed.reload()
    ])
  } catch (error) {
    show(error.message, true)
  }
}

function resetForm() {
  Object.assign(form, {
    id: null, title: '', originalTitle: '', summary: '', coverUrl: '', pvUrl: '',
    season: '', mediaType: 'ANIME', status: 'UPCOMING', genres: ''
  })
}
function editAnime(item) {
  Object.assign(form, {
    id: item.id, title: item.title, originalTitle: item.originalTitle || '', summary: item.summary || '',
    coverUrl: item.coverUrl || '', pvUrl: item.pvUrl || '', season: item.season || '',
    mediaType: item.mediaType, status: item.status, genres: (item.genres || []).join('、')
  })
  activeTab.value = 'anime'
  show(`正在编辑《${item.title}》，修改封面图片 URL 即可更新海报。`)
}
async function saveAnime() {
  if (!form.title.trim()) { show('作品名称不能为空', true); return }
  saving.value = true
  try {
    const body = {
      title: form.title.trim(), originalTitle: form.originalTitle.trim(), summary: form.summary.trim(),
      coverUrl: form.coverUrl.trim(), pvUrl: form.pvUrl.trim(), season: form.season.trim(),
      mediaType: form.mediaType, status: form.status,
      genres: form.genres.split(/[,，、\s]+/).filter(Boolean)
    }
    const result = await adminJson(form.id ? `/api/admin/anime/${form.id}` : '/api/admin/anime', {
      method: form.id ? 'PUT' : 'POST', body: JSON.stringify(body)
    })
    show(form.id ? `《${result.title}》资料已更新` : `《${result.title}》已发布到番剧库`)
    await loadAll()
    resetForm()
  } catch (error) { show(error.message, true) } finally { saving.value = false }
}
async function deleteComment(item) {
  try {
    await adminJson(`/api/admin/comments/${item.id}`, { method: 'DELETE' })
    await commentFeed.reload()
    show('评论已删除')
  } catch (error) { show(error.message, true) }
}
async function deleteReview(item) {
  try {
    await adminJson(`/api/admin/reviews/${item.id}`, { method: 'DELETE' })
    await reviewFeed.reload()
    show('漫评已删除')
  } catch (error) { show(error.message, true) }
}
async function deleteCommunityItem(item) {
  try {
    await adminJson(`/api/admin/community/${item.id}`, { method: 'DELETE' })
    await loadAll()
    show('社群内容及其回复已删除')
  } catch (error) { show(error.message, true) }
}
async function deletePost(item) {
  try {
    await adminJson(`/api/admin/community/posts/${item.id}`, { method: 'DELETE' })
    community.value.posts = community.value.posts.filter(row => row.id !== item.id)
    show('回复已删除')
  } catch (error) { show(error.message, true) }
}
async function createGenre() {
  const name = genreName.value.trim()
  if (!name) { show('标签名不能为空', true); return }
  try {
    await adminJson('/api/admin/genres', { method: 'POST', body: JSON.stringify({ name }) })
    genreName.value = ''
    await loadAll()
    show(`标签「${name}」已创建`)
  } catch (error) { show(error.message, true) }
}
async function renameGenre(item) {
  const name = window.prompt('输入新标签名', item.name)
  if (!name || !name.trim() || name.trim() === item.name) return
  try {
    await adminJson(`/api/admin/genres/${item.id}`, { method: 'PUT', body: JSON.stringify({ name: name.trim() }) })
    await loadAll()
    show('标签已改名')
  } catch (error) { show(error.message, true) }
}
async function deleteGenre(item) {
  if (item.count > 0) { show('该标签仍被作品引用，不能删除', true); return }
  try {
    await adminJson(`/api/admin/genres/${item.id}`, { method: 'DELETE' })
    genres.value = genres.value.filter(row => row.id !== item.id)
    show('标签已删除')
  } catch (error) { show(error.message, true) }
}
async function removeUser(item) {
  if (item.role === 'ADMIN') { show('管理员账号受保护，不能删除', true); return }
  try {
    await adminJson(`/api/admin/users/${item.userId}`, { method: 'DELETE' })
    await userFeed.reload()
    show('用户已删除')
  } catch (error) { show(error.message, true) }
}

onMounted(() => {
  offAuthExpired = onAuthExpired(() => { admin.value = null; show('登录状态已过期，请重新登录', true) })
  if (isAuthed.value) loadAll()
})
onUnmounted(() => { if (offAuthExpired) offAuthExpired() })
</script>

<template>
  <!-- 未登录：独立管理员登录页 -->
  <section v-if="!isAuthed" class="admin-login-wrap">
    <div class="admin-login-card">
      <div class="admin-login-brand"><span class="brand-mark">✿</span><div><h1>次元放映室</h1><p>ADMIN CONTROL ROOM</p></div></div>
      <div class="admin-login-head"><ShieldCheck :size="22" /><h2>管理员登录</h2><p>后台数据管理仅限管理员账号，登录后将签发独立的管理员会话令牌。</p></div>
      <form class="admin-login-form" @submit.prevent="login">
        <label>账号<input v-model="username" autocomplete="username" placeholder="管理员账号" /></label>
        <label>密码<input v-model="password" type="password" autocomplete="current-password" placeholder="管理员密码" /></label>
        <p v-if="loginError" class="admin-login-error">{{ loginError }}</p>
        <button class="primary-button" type="submit" :disabled="loggingIn">{{ loggingIn ? '登录中...' : '登录管理后台' }}</button>
      </form>
      <a class="admin-back-link" href="http://localhost:5174/#/">← 返回主站</a>
    </div>
  </section>

  <!-- 已登录：管理后台 -->
  <section v-else class="page-view wrap admin-page">
    <div class="admin-heading">
      <div><span class="section-kicker">CONTROL ROOM / ADMIN</span><h1>管理员后台</h1><p>当前登录：{{ admin.nickname || admin.username }} · 独立管理员会话，所有操作均由服务端校验权限。</p></div>
      <div class="admin-heading-actions"><span class="admin-badge"><ShieldCheck :size="16" /> 管理员模式</span><a class="admin-back-link" href="http://localhost:5174/#/">返回主站</a><button class="admin-logout" @click="logout"><LogOut :size="15" /> 退出登录</button></div>
    </div>

    <div class="admin-tabs">
      <button v-for="tab in tabs" :key="tab.key" class="admin-tab" :class="{ active: activeTab === tab.key }" @click="activeTab = tab.key">
        <component :is="tab.icon" :size="15" /> {{ tab.label }}
      </button>
      <button class="admin-tab admin-refresh" @click="loadAll"><RotateCcw :size="15" /> 刷新</button>
    </div>

    <!-- 数据概览 -->
    <div v-if="activeTab === 'overview'" class="reveal-up">
      <div class="admin-stat-grid">
        <div><span>注册用户</span><b>{{ overview.users }}</b><small>来自 users 表</small></div>
        <div><span>收录作品</span><b>{{ overview.anime }}</b><small>番剧与电影总数</small></div>
        <div><span>真实评分</span><b>{{ overview.ratings }}</b><small>来自 ratings 表</small></div>
        <div><span>全站均分</span><b>{{ Number(overview.averageScore || 0).toFixed(1) }}</b><small>按评分记录实时计算</small></div>
      </div>
      <div class="admin-grid" style="margin-top:18px">
        <section class="admin-panel"><div class="subheading"><h2><MessageCircle :size="17" /> 最新评论</h2><button @click="activeTab = 'comments'">前往审核 →</button></div><p v-if="!comments.length" class="empty-admin">暂无评论</p><div v-for="item in comments.slice(0, 5)" :key="item.id" class="admin-comment"><span><b>{{ item.nickname || item.username }}</b><small>《{{ item.animeTitle }}》· {{ item.content }}</small></span><small>{{ formatDate(item.createdAt) }}</small></div></section>
        <section class="admin-panel"><div class="subheading"><h2><BarChart3 :size="17" /> 评分说明</h2></div><p class="admin-guide">站内分数来自真实用户评分，同一用户对同一作品仅保留一条，修改或撤销后自动回算均分与人数。</p><button class="primary-button" style="margin-top:14px" @click="activeTab = 'anime'"><Plus :size="15" /> 发布新动漫</button></section>
      </div>
    </div>

    <!-- 数据洞察 -->
    <div v-else-if="activeTab === 'analytics'" class="reveal-up">
      <div class="analytics-grid">
        <section class="admin-panel"><div class="subheading"><h2><BarChart3 :size="17" /> 分类分布</h2><span>共 {{ analytics.categories.length }} 个标签</span></div><div v-for="item in analytics.categories" :key="item.name" class="analytics-row"><span>{{ item.name }}</span><div><i :style="{ width: barWidth(item.count, Math.max(1, ...analytics.categories.map(row => row.count))) }"></i></div><b>{{ item.count }}</b></div></section>
        <section class="admin-panel"><div class="subheading"><h2>评分分布</h2><span>全站 {{ overview.ratings }} 条评分</span></div><div v-for="(count, index) in analytics.ratingHistogram" :key="index" class="analytics-row"><span>{{ index + 1 }} 分</span><div><i :style="{ width: barWidth(count, Math.max(1, ...analytics.ratingHistogram)) }"></i></div><b>{{ count }}</b></div></section>
        <section class="admin-panel"><div class="subheading"><h2>追番状态</h2><span>用户主动标记</span></div><div v-for="item in analytics.watchStats" :key="item.name" class="analytics-row"><span>{{ { WANT: '想看', WATCHING: '在看', WATCHED: '看过' }[item.name] }}</span><div><i :style="{ width: barWidth(item.count, Math.max(1, ...analytics.watchStats.map(row => row.count))) }"></i></div><b>{{ item.count }}</b></div><p class="admin-guide" style="margin-top:14px">参与评分用户 {{ analytics.activeUsers }} 人。</p></section>
        <section class="admin-panel"><div class="subheading"><h2>近期活跃</h2><span>最近 7 天</span></div><div v-for="item in analytics.activity" :key="item.date" class="analytics-row compact"><span>{{ item.date.slice(5) }}</span><div><i class="pink" :style="{ width: barWidth(item.comments, Math.max(1, ...analytics.activity.map(row => row.comments))) }"></i><i class="dark" :style="{ width: barWidth(item.ratings, Math.max(1, ...analytics.activity.map(row => row.ratings))) }"></i></div><b>{{ item.comments }}/{{ item.ratings }}</b></div></section>
      </div>
      <section class="admin-panel" style="margin-top:18px"><div class="subheading"><h2>高分作品</h2><span>按真实评分排序</span></div><div class="analytics-top"><article v-for="item in analytics.topAnime" :key="item.animeId"><img :src="item.coverUrl" :alt="item.title" /><div><b>{{ item.title }}</b><small>{{ Number(item.score).toFixed(1) }} 分 · {{ item.scoreCount }} 人</small></div></article></div></section>
    </div>

    <!-- 评论审核 -->
    <div v-else-if="activeTab === 'comments'" class="admin-grid reveal-up">
      <section class="admin-panel"><div class="subheading"><h2><MessageCircle :size="17" /> 全站评论</h2><button @click="loadAll">刷新</button></div><p v-if="!comments.length && !commentLoading" class="empty-admin">暂无评论。</p><div v-for="item in comments" :key="item.id" class="admin-comment"><span><b>{{ item.nickname || item.username }}</b><small>《{{ item.animeTitle }}》· {{ item.content }}</small></span><span style="display:flex;align-items:center;gap:10px"><small>{{ formatDate(item.createdAt) }}</small><button title="删除评论" @click="deleteComment(item)"><Trash2 :size="15" /></button></span></div><div ref="commentSentinel" class="infinite-sentinel"></div><p v-if="commentLoading" class="load-hint">加载更多评论...</p><p v-else-if="!commentHasMore && comments.length" class="load-hint muted">已加载全部 {{ commentTotal }} 条评论</p></section>
      <aside class="admin-panel"><div class="subheading"><h2>审核规则</h2></div><p class="admin-guide">删除评论会从数据库移除记录，并立即从详情页与全站搜索中消失。请确认内容违规后再执行。</p></aside>
    </div>

    <!-- 漫评管理 -->
    <div v-else-if="activeTab === 'reviews'" class="reveal-up">
      <section class="admin-panel"><div class="subheading"><h2><Pencil :size="17" /> 全站漫评</h2><button @click="loadAll">刷新</button></div><p v-if="!reviews.length && !reviewLoading" class="empty-admin">暂无漫评。</p><div v-for="item in reviews" :key="item.id" class="admin-comment"><span><b>{{ item.nickname || item.username }} · {{ item.title }}</b><small>《{{ item.animeTitle }}》· {{ item.score }} 分 · {{ item.likes }} 赞 · {{ formatDate(item.createdAt) }}</small></span><button title="删除漫评" @click="deleteReview(item)"><Trash2 :size="15" /></button></div><div ref="reviewSentinel" class="infinite-sentinel"></div><p v-if="reviewLoading" class="load-hint">加载更多漫评...</p><p v-else-if="!reviewHasMore && reviews.length" class="load-hint muted">已加载全部 {{ reviewTotal }} 条漫评</p></section>
    </div>

    <!-- 社群管理 -->
    <div v-else-if="activeTab === 'community'" class="reveal-up">
      <div class="admin-grid">
        <section class="admin-panel"><div class="subheading"><h2><Users :size="17" /> 话题 / 小组 / 放映会</h2></div><p v-if="!community.topics.length && !community.groups.length && !community.events.length" class="empty-admin">暂无社群内容。</p><div v-for="item in [...community.topics, ...community.groups, ...community.events]" :key="item.id" class="admin-comment"><span><b>[{{ item.kind }}] {{ item.title }}</b><small>{{ item.author }} · {{ item.postCount }} 回复 · {{ item.memberCount }} 成员</small></span><button title="删除（含其回复）" @click="deleteCommunityItem(item)"><Trash2 :size="15" /></button></div></section>
        <section class="admin-panel"><div class="subheading"><h2><MessageCircle :size="17" /> 话题回复</h2></div><p v-if="!community.posts.length" class="empty-admin">暂无回复。</p><div v-for="item in community.posts" :key="item.id" class="admin-comment"><span><b>{{ item.author }}</b><small>《{{ item.topicTitle }}》· {{ item.content }}</small></span><button title="删除回复" @click="deletePost(item)"><Trash2 :size="15" /></button></div></section>
      </div>
    </div>

    <!-- 标签管理 -->
    <div v-else-if="activeTab === 'genres'" class="reveal-up">
      <section class="admin-panel">
        <div class="subheading"><h2><Tags :size="17" /> 标签维护</h2><span>共 {{ genres.length }} 个</span></div>
        <div class="genre-create"><input v-model="genreName" placeholder="新标签名" @keyup.enter="createGenre" /><button class="primary-button" @click="createGenre"><Plus :size="15" /> 新增标签</button></div>
        <div v-for="item in genres" :key="item.id" class="admin-comment"><span><b>{{ item.name }}</b><small>被 {{ item.count }} 部作品引用</small></span><span style="display:flex;gap:8px"><button title="改名" @click="renameGenre(item)"><Pencil :size="15" /></button><button title="删除（仅未被引用时）" @click="deleteGenre(item)"><Trash2 :size="15" /></button></span></div>
      </section>
    </div>

    <!-- 作品与图片 -->
    <div v-else-if="activeTab === 'anime'" class="admin-grid reveal-up">
      <section class="admin-panel"><div class="subheading"><h2><Pencil :size="17" /> {{ form.id ? '编辑作品' : '发布新动漫' }}</h2><button v-if="form.id" @click="resetForm"><RotateCcw :size="14" /> 取消编辑</button></div>
        <div class="admin-form">
          <label class="full">作品名称<input v-model="form.title" placeholder="例如：胆大党 第三季" /></label>
          <label>原名<input v-model="form.originalTitle" placeholder="选填" /></label>
          <label>季度 / 年份<input v-model="form.season" placeholder="例如：2026 夏" /></label>
          <label>类型<select v-model="form.mediaType"><option value="ANIME">番剧</option><option value="MOVIE">电影</option></select></label>
          <label>状态<select v-model="form.status"><option value="AIRING">连载中</option><option value="FINISHED">已完结</option><option value="UPCOMING">即将上映</option></select></label>
          <label class="full">简介<textarea v-model="form.summary" rows="3" placeholder="一句话介绍这部作品"></textarea></label>
          <label class="full">封面图片 URL<div class="cover-preview"><img v-if="form.coverUrl" :src="form.coverUrl" alt="封面预览" /><span v-else><ImageIcon :size="18" /> 填入图片地址后显示预览</span></div><input v-model="form.coverUrl" placeholder="https://..." /></label>
          <label class="full">预览地址<input v-model="form.pvUrl" placeholder="Bilibili 视频 / 番剧链接或 BV、av 号" /></label>
          <label class="full">标签<input v-model="form.genres" placeholder="使用逗号或顿号分隔，例如：奇幻、战斗、热血" /></label>
          <div class="admin-form-actions"><button class="primary-button" :disabled="saving" @click="saveAnime"><Save :size="15" /> {{ saving ? '保存中...' : (form.id ? '保存修改' : '发布作品') }}</button><button class="ghost-button" @click="resetForm">清空</button></div>
        </div>
      </section>
      <aside class="admin-panel"><div class="subheading"><h2><Film :size="17" /> 作品列表</h2><span>{{ anime.length }} 部</span></div><p v-if="!anime.length" class="empty-admin">暂无作品</p><div class="admin-list"><div v-for="item in anime" :key="item.id" class="admin-list-row"><img :src="item.coverUrl" :alt="item.title" /><div><b>{{ item.title }}</b><small>{{ item.season }} · {{ Number(item.score).toFixed(1) }} 分 / {{ item.scoreCount }} 人</small></div><button title="编辑作品与图片" @click="editAnime(item)"><Pencil :size="15" /></button></div></div><div ref="animeSentinel" class="infinite-sentinel"></div><p v-if="animeLoading" class="load-hint">加载更多作品...</p><p v-else-if="!animeHasMore && anime.length" class="load-hint muted">已加载全部 {{ animeTotal }} 部作品</p></aside>
    </div>

    <!-- 用户管理 -->
    <div v-else-if="activeTab === 'users'" class="reveal-up">
      <section class="admin-panel"><div class="subheading"><h2><Users :size="17" /> 注册用户</h2><button @click="loadAll">刷新</button></div><div class="user-table"><div class="user-row user-head"><span>用户</span><span>邮箱</span><span>角色</span><span>注册时间</span><span>操作</span></div><div v-for="item in users" :key="item.userId" class="user-row"><span><b class="table-avatar">{{ (item.nickname || item.username)[0] }}</b>{{ item.nickname || item.username }} <small>({{ item.username }})</small></span><span>{{ item.email }}</span><span><i :class="{ admin: item.role === 'ADMIN' }">{{ item.role === 'ADMIN' ? '管理员' : '普通用户' }}</i></span><span>{{ formatDate(item.createdAt) }}</span><button v-if="item.role !== 'ADMIN'" title="删除用户" @click="removeUser(item)"><Trash2 :size="15" /></button><span v-else class="protected">受保护</span></div></div><div ref="userSentinel" class="infinite-sentinel"></div><p v-if="userLoading" class="load-hint">加载更多用户...</p><p v-else-if="!userHasMore && users.length" class="load-hint muted">已加载全部 {{ userTotal }} 位用户</p></section>
    </div>

    <p v-if="notice" class="admin-notice" :class="{ error: noticeError }">{{ notice }}</p>
  </section>
</template>
