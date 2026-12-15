import { createApp } from 'vue'
import App from './App.vue'

// 复用主前端的共享样式，保持后台与主站视觉一致（路径由 vite.config.js 的 server.fs.allow 放行）
import '../../frontend/src/tokens.css'
import '../../frontend/src/style.css'
import '../../frontend/src/theme.css'
import '../../frontend/src/enhancements.css'
import '../../frontend/src/admin-search.css'
import '../../frontend/src/visual-polish.css'
import './admin.css'

createApp(App).mount('#app')
