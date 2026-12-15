# 次元放映室

Spring Boot 2.7 + Vue 3 的番剧评测与 ACGN 同好社群平台。

## 端口约定

本项目不使用常见默认端口：

| 服务 | 当前端口 | 避开默认端口 |
| --- | --- | --- |
| MySQL | `3307` | `3306` |
| MySQL X Protocol | `33070` | `33060` |
| Spring Boot 后端 | `8081` | `8080` |
| Vite 前端（主站） | `5174` | `5173` |
| Vite 管理端（独立后台） | `5175` | `5174` |

## 启动数据库并初始化

以管理员身份打开 PowerShell。先查看并重启 MySQL 服务：

```powershell
Get-Service *mysql*
Restart-Service -Name 'MySQL2610'
```

如果服务名不是 `MySQL2610`，用 `Get-Service *mysql*` 查到的名称替换。确认端口：

```powershell
Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -eq 3307 }
```

MySQL 账号密码均为 `root`。**导入 SQL 时必须用字节流方式，否则脚本里的中文会在传输中被转成 `?`**（PowerShell 管道默认按 `us-ascii` 编码传给原生程序，会把中文全部变成问号）。

推荐用 Git Bash 原生重定向（字节直传，不经过编码转换）：

```bash
"/c/Program Files/MySQL/MySQL Server 26.10/bin/mysql.exe" -u root -proot -P 3307 --protocol=TCP --default-character-set=utf8mb4 < database/acgn_screenroom.sql
```

如果只能用 PowerShell，务必先把输出编码设为 UTF-8，再用管道导入：

```powershell
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8
$mysql = 'C:\Program Files\MySQL\MySQL Server 26.10\bin\mysql.exe'
Get-Content -Raw -Encoding UTF8 .\database\acgn_screenroom.sql | & $mysql -u root -proot -P 3307 --protocol=TCP --default-character-set=utf8mb4
```

导入后可校验中文是否正常：`SELECT LEFT(summary,20) FROM anime LIMIT 1;`，若返回一串 `?` 说明编码仍有问题，请改用上面的 Git Bash 方式重新导入。

**如果曾经用错误编码导入过**：脚本里评论按 `user_id + anime_id + content` 去重。乱码 content（`???`）和正常中文 content 不相等，直接用正确编码重导不会覆盖乱码记录，反而会新增一遍正常评论，导致每条评论出现"一条乱码 + 一条正常"两条。此时先清理乱码再重导：

```bash
"$MYSQL" -u root -proot -P 3307 --protocol=TCP --default-character-set=utf8mb4 -D acgn_screenroom \
  -e "DELETE FROM comments WHERE LOCATE('?????', content) > 0;"
"$MYSQL" -u root -proot -P 3307 --protocol=TCP --default-character-set=utf8mb4 < database/acgn_screenroom.sql
```

其中 `$MYSQL` 为 mysql.exe 路径。校验：`SELECT COUNT(*) FROM comments WHERE LOCATE('?????', content) > 0;` 应为 `0`，评论总数约 1909 条。

`database` 文件夹现在只有一个权威脚本 `database/acgn_screenroom.sql`，文件内按「建库建表 / 旧库升级 / 种子数据 / 评分回算 / 管理查询」分区并附有注释。表结构包含用户、作品、标签、评分、评论、令牌，以及追番片单 `watchlist`、评论点赞 `comment_likes`、长篇漫评 `reviews` / `review_likes`、社群内容 `community_items` / `community_item_members` / `topic_posts`。`auth_tokens` 表带 `scope` 列（`USER` / `ADMIN`），用于隔离普通会话与管理员会话；旧库执行该文件时会幂等补列，已有令牌一律降级为 `USER`，管理端需重新登录一次。

新库和旧库都执行同一个文件即可：表结构用 `CREATE TABLE IF NOT EXISTS` 保证不重复创建，种子数据用唯一约束和 `NOT EXISTS` 去重，末尾会按 `ratings` 表真实记录回算分数。文件末尾还附带了常用管理 SQL，默认注释，不会自动执行。

150 部作品的封面均已放在 `frontend/public/covers/`，统一按 `/covers/{作品ID}.jpg|png` 保存，前端直接读取本地静态资源，不再依赖外部图床。已删除《我的英雄学院》系列与《链锯人：剧场版》《男子高中生的日常 剧场版》等错误条目，并将《你的名字。》《火影忍者 / 火影忍者 疾风传》等重复作品合并；《辉夜大小姐想让我告白》已标注第一季 / 第二季，新增 6 部 Bilibili 运动番与《小马宝莉大电影》，分季与剧场版作品保留独立条目，通过 `sort_order` 在番剧库中相邻展示。

详情页“点击查看预览”弹窗只使用 Bilibili 资源，不再读取本地 MP4。后台的预览地址可填写 Bilibili 视频链接、番剧 `ss...` / `ep...` 链接、BV 号或 av 号；番剧链接会自动解析为可内嵌的首集视频，解析不到资源时会在预览窗口显示不可用提示。

所有展示分数均由 `ratings` 表中的用户评分记录实时聚合，同一用户对同一作品只保留一条评分，修改或撤销评分后分数与人数同步回算。

## 增强功能

- **追番片单**：详情页可标记「想看 / 在看 / 看过」，`/watchlist` 页面集中管理，状态带更新时间；全部 48 个演示账号都拥有片单记录，方便在个人中心对照不同用户的观看轨迹与补番偏好。
- **评论点赞**：登录用户可点赞 / 取消点赞，后端 `comment_likes` 表防重复，评论数同步更新；作品详情页的长评式短评、社群最新评论与点赞状态都由真实账号产生，不再是一组静态占位文字。
- **漫评长评**：关联作品、作者评分、标签、写作榜、发布与点赞全部持久化；48 个演示账号各贡献一篇较长漫评，覆盖叙事、角色、视听、节奏、重看价值等不同角度，并可按最新、最多共鸣、最高打分切换浏览。
- **真实社群动态**：话题、回复、小组、放映会、全站最新评论与热议作品均来自数据库；加入、报名、回复与点赞会写入 `community_items`、`community_item_members`、`topic_posts` 等表，66 条话题回复由全部演示账号共同维护，刷新或换账号后状态仍然保留。
- **搜索排序**：番剧库默认按系列顺序展示，分季 / 剧场版作品相邻；也可切换最高评分、最多评分人数、最新收录、作品名称四种排序，配合扩充后的剧情简介更容易判断一部作品是否合口味。
- **数据洞察**：管理员后台新增分类分布、评分分布、追番状态、近 7 天活跃与高分作品看板，所有图表都从评分、评论、片单和互动记录实时汇总。
- **独立管理端**：后台从主站分离为独立 Vue 工程，运行在 `5175` 端口，通过专用 `/api/admin/login` 登录并签发 `ADMIN` 作用域令牌；主站 5174 不再包含任何后台入口。管理端提供数据概览 / 数据洞察 / 评论审核 / 漫评管理 / 社群管理 / 标签管理 / 作品与图片 / 用户管理 8 个模块。
- **明暗主题**：右上角可切换深色 / 浅色主题，偏好保存在浏览器本地；漫评卡片、社群侧栏、弹窗与趋势标签都同步适配两种阅读环境。
- **全局轻提示与快捷键**：操作反馈统一使用右上角 Toast，发布长评、回复话题、点赞、加入小组和报名放映会都会给出即时结果；`Ctrl/⌘ + K` 可快速聚焦搜索框。

## 启动后端

在项目根目录打开 PowerShell：

```powershell
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-11.0.33.101-hotspot'
$env:SERVER_PORT = '8081'
$env:DB_HOST = 'localhost'
$env:DB_PORT = '3307'
$env:DB_USERNAME = 'root'
$env:DB_PASSWORD = 'root'
Set-Location .\backend
& 'D:\glimhan\finl\.tools\apache-maven-3.9.11\bin\mvn.cmd' spring-boot:run
```

后端端口为 `8081`，数据库连接到 `localhost:3307`。`SERVER_PORT`、`DB_HOST`、`DB_PORT`、`DB_USERNAME`、`DB_PASSWORD` 都可通过 PowerShell 环境变量覆盖；不设置时使用 `application.yml` 中的非默认端口。

## 启动前端

在项目根目录打开 PowerShell：

```powershell
$env:VITE_PORT = '5174'
$env:VITE_BACKEND_PORT = '8081'
Set-Location .\frontend
npm.cmd install
npm.cmd run dev
```

访问 **http://localhost:5174/#/**。前端 `/api` 请求会自动代理到 `http://localhost:8081`。Vite 已启用 `strictPort`，不会回退到默认 `5173`。

## 启动管理端（独立后台）

管理端是独立工程，运行在 `5175`，与主站 5174 分开。先在另一个 PowerShell 窗口执行：

```powershell
$env:VITE_PORT = '5175'
$env:VITE_BACKEND_PORT = '8081'
Set-Location .\admin
npm.cmd install
npm.cmd run dev
```

访问 **http://localhost:5175/**，使用管理员账号登录。管理端 `/api` 请求同样代理到 `http://localhost:8081`，登录态保存在浏览器独立的 `screenroom-admin-user` 键中，与主站互不干扰。Vite 已启用 `strictPort`；`server.fs.allow` 放行主站样式目录，后台与主站共用同一套视觉样式。

## 账号与权限

数据库共 48 个演示用户，评论会显示用户昵称；每个账号都有固定的注册时间，个人中心会同步展示该账号的评分、评论与追番片单。全部 48 个账号都参与了评分、作品评论、长篇漫评、漫评点赞、话题回复、小组 / 放映会参与和片单记录；每部作品均保证至少 11 条评分和 11 条评论。演示库账号密码保存在 `users.password` 字段中，按需求使用明文，不做哈希或加盐；登录、注册、评分、评论与片单功能均按明文密码工作；登录逻辑仅对旧库可能残留的 `salt$hash` 值保留兼容校验。此配置仅用于本地演示。

- 普通用户演示账号：`screenroom / 123456`
- 管理员账号：`admin / admin123`
- 其他演示用户：`moon / moon123`、`summer / summer123`、`film / film123`、`reviewer / review123`
- 批量演示用户：`sakura`、`kaze`、`yuki`、`aoi`、`rin` 等，密码统一为 `demo123`
- 新增演示用户：`kaito`、`mio`、`ren`、`yui`、`kuro`、`shiro`、`toma`、`nana`，密码统一为 `demo123`；每个新账号都已预置评分、评论、追番片单、长篇漫评、话题回复、点赞与社群参与记录

统一脚本会写入 150 部作品（87 部番剧、63 部电影）、1666 条评分、1908 条评论、60 条追番片单记录，以及 48 篇漫评、67 条漫评点赞、6 个话题、5 个小组、1 场放映会、66 条话题回复和 49 条社群参与记录；全部作品剧情简介均已扩充为更完整的观看导引；《咒术回战 0》《青春猪头少年不会梦到怀梦美少女》《利兹与青鸟》已从电影列表移至番剧列表，《链锯人：剧场版》《男子高中生的日常 剧场版》已删除，并新增 6 部运动番与《小马宝莉大电影》。奇幻、战斗、青春、恋爱、治愈、热血、科幻、悬疑、喜剧、日常、音乐、运动等分类均保留完整覆盖。分数仍由评分记录实时回算，番剧库按展示顺序排列，同系列 / 分季作品保持相邻。

登录后服务端签发 7 天有效的 Bearer Token，前端自动在请求头携带。普通登录 `/api/auth/login` 签发 `USER` 作用域令牌，仅管理员专用登录 `/api/admin/login` 签发 `ADMIN` 作用域令牌；`/api/admin/*` 接口同时校验角色为 `ADMIN` 且令牌作用域为 `ADMIN`，因此管理员账号即使从主站 5174 登录也拿不到后台权限，必须从 5175 管理端登录。未登录时点击评分星级、评论输入框或提交按钮会自动弹出登录框。

## 主打页面：漫评与社群

本站与 Bilibili 的差异化重点放在「看完之后」：

- **漫评**：48 个演示账号各写一篇长评，围绕叙事结构、角色关系、视听语言、情绪余韵、类型融合、重看价值等角度展开；每篇都关联具体作品、作者打分、标签、阅读时长、写作榜与点赞状态，并支持全文展开、关键词搜索及最新 / 热门 / 高分三种排序。数据来自 `reviews` 与 `review_likes`，不再使用前端硬编码假数据。
- **社群**：话题广场、话题详情与长回复、兴趣小组加入 / 退出、放映会报名 / 取消、全站最新评论点赞、热议作品、活跃创作者与趋势标签。话题、小组、放映会、成员关系和回复分别落在 `community_items`、`community_item_members`、`topic_posts`；66 条话题回复与 49 条加入 / 报名记录覆盖全部 48 个账号，刷新或换账号后状态仍然保留。
- 首页导航给「漫评」「社群」增加“主打”标记，并新增两张专属入口卡片；底部横幅也直接导向这两个页面。

管理员在 **http://localhost:5175/** 登录后，可以：

- 查看真实注册用户、作品、评分和评论统计
- 审核并删除全站评论、删除全站漫评
- 管理社群话题 / 小组 / 放映会及其回复
- 新增 / 改名 / 删除标签（被作品引用的标签禁止删除）
- 修改作品资料、封面图片 URL、预览地址（Bilibili 视频 / 番剧链接 / BV、av 号）与标签
- 发布新动漫 / 电影，发布后首页轮播、番剧库与搜索立即可见
- 查看分类 / 评分 / 追番 / 活跃 / 高分作品看板

## 页面

在 **http://localhost:5174/** 下使用 hash 路由：`/#/` 首页（含漫评 / 社群主打入口）、`/#/anime` 番剧库、`/#/anime?type=movie` 电影库、`/#/detail?id=1` 详情、`/#/reviews` 漫评（长评流 / 发布 / 点赞 / 写作榜）、`/#/community` 社群（话题 / 回复 / 小组 / 放映会 / 评论点赞）、`/#/watchlist` 我的片单、`/#/search?q=关键词` 搜索、`/#/profile` 个人中心。管理员后台已分离至 **http://localhost:5175/**，主站不再提供 `/#/admin`。

## 主要接口

接口默认基地址为 `http://localhost:8081/api`：

- 认证：`POST /api/auth/login`、`POST /api/auth/register`、`POST /api/auth/logout`、`GET /api/auth/me`、`GET /api/auth/profile`、`POST /api/admin/login`（管理员专用，`ADMIN` 作用域）
- 服务与内容：`GET /api`、`GET /api/anime`、`GET /api/anime/{id}`、`GET /api/search`
- 预览：`GET /api/bilibili/resolve?url=...`
- 评分：`GET /api/anime/{id}/rating`、`POST /api/anime/{id}/ratings`、`DELETE /api/anime/{id}/ratings`
- 评论：`GET /api/anime/{id}/comments`、`POST /api/anime/{id}/comments`、`POST /api/comments/{id}/like`
- 片单：`GET /api/watchlist`、`POST /api/watchlist/{animeId}`、`DELETE /api/watchlist/{animeId}`
- 漫评：`GET /api/reviews`、`POST /api/reviews`、`POST /api/reviews/{id}/like`
- 社群：`GET /api/community?limit=12`、`GET /api/community/topics/{id}`、`POST /api/community/topics`、`POST /api/community/topics/{id}/posts`、`POST /api/community/groups/{id}/join`、`POST /api/community/events/{id}/signup`
- 管理员（全部要求 `ADMIN` 作用域令牌）：`GET /api/admin/overview`、`GET /api/admin/analytics`、`GET /api/admin/users`、`DELETE /api/admin/users/{id}`、`GET /api/admin/comments`、`DELETE /api/admin/comments/{id}`、`GET /api/admin/reviews`、`DELETE /api/admin/reviews/{id}`、`GET /api/admin/community`、`DELETE /api/admin/community/{id}`、`DELETE /api/admin/community/posts/{id}`、`GET /api/admin/genres`、`POST /api/admin/genres`、`PUT /api/admin/genres/{id}`、`DELETE /api/admin/genres/{id}`、`POST /api/admin/anime`、`PUT /api/admin/anime/{id}`、`PUT /api/admin/anime/{id}/genres`、`GET /api/admin/anime/page`、`GET /api/admin/community/items/page`、`GET /api/admin/community/posts/page`、`GET /api/admin/genres/page`

### 滚动分页（懒加载）

番剧库、评论、漫评、社群回复以及管理端的大列表不再一次性渲染全部数据，而是首屏只加载 10 条，滚动到列表底部哨兵时再加载下一批，如此循环直到数据加载完；内容不足一屏时会自动续加载直到铺满。前端统一封装在 `frontend/src/useInfiniteList.js` 与 `admin/src/useInfiniteList.js`（基于 `IntersectionObserver`）。原有不分页接口保持不变，供小程序等既有调用方继续使用。

分页接口均接受 `offset`（起始下标，默认 0）与 `limit`（每批条数，默认 10、最大 100），返回 `{ items, total, offset, hasMore }`。新增接口：

- 公开（无需登录）：`GET /api/anime/page`（另支持 `mediaType`、`genre`、`status`、`keyword`、`sortBy` 筛选排序，并返回 `genres` 筛选栏集合）、`GET /api/anime/{id}/comments/page`、`GET /api/reviews/page`（支持 `sort`、`keyword`）、`GET /api/community/comments/page`、`GET /api/community/topics/{id}/posts/page`
- 管理员（要求 `ADMIN` 作用域令牌）：`GET /api/admin/comments/page`、`GET /api/admin/reviews/page`、`GET /api/admin/users/page`、`GET /api/admin/anime/page`、`GET /api/admin/community/items/page`、`GET /api/admin/community/posts/page`、`GET /api/admin/genres/page`

管理端评论审核 / 漫评管理 / 用户管理 / 作品列表，以及主站番剧库 / 漫评 / 社群全站评论 / 话题回复 / 作品详情评论，均已接入上述分页接口。管理端「社群管理」的两列（话题/小组/放映会 与 话题回复）各自使用独立滚动容器与哨兵加载；「标签管理」也改为滚动加载；「作品与图片」改用 `GET /api/admin/anime/page`（`mediaType` 默认 `ALL`），因此番剧与电影都会出现在列表中，而公开的 `GET /api/anime/page` 仍默认只返回番剧，行为不变。数据概览 / 数据洞察是统计聚合，保持一次性加载。

### 用户封禁与禁言

`users` 表新增 `status`（`ACTIVE` / `BANNED`）、`ban_reason`、`muted_until`、`mute_reason` 四列（旧库执行 `database/acgn_screenroom.sql` 时幂等补列）。管理端「用户管理」支持按用户名/昵称/邮箱搜索与按状态筛选，并对每个普通用户执行封号 / 解封、禁言 / 解禁、删除（均带二次确认弹窗，封号/禁言可填原因，禁言时长可选 1 小时 / 1 天 / 7 天 / 永久）。

- 封号：禁止登录（返回 403），并删除该用户全部令牌使已登录会话立即失效；账号状态校验在 `AuthInterceptor`，历史内容保留，与「删除用户」级联清除数据区分开。
- 禁言：仅拦截发言类写操作（作品评论、漫评、社群话题、话题回复，返回 403），不影响登录、浏览、点赞与评分；到期自动失效，无需定时任务。
- 管理员账号一律受保护，封号 / 禁言 / 删除均被后端拒绝。

对应接口（均要求 `ADMIN` 作用域令牌）：`PUT /api/admin/users/{id}/ban`（body 可选 `reason`）、`PUT /api/admin/users/{id}/unban`、`PUT /api/admin/users/{id}/mute`（body `{ hours, reason }`，`hours<=0` 为永久）、`PUT /api/admin/users/{id}/unmute`；`GET /api/admin/users/page` 另支持 `keyword`、`status`（`ALL` / `ACTIVE` / `MUTED` / `BANNED`）筛选。

管理端的封面图由 `admin/vite.config.js` 的 `publicDir` 直接复用 `frontend/public/covers`，因此后台缩略图与主站一致、构建产物也包含封面。
