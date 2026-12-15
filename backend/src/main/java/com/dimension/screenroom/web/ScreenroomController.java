package com.dimension.screenroom.web;

import com.dimension.screenroom.domain.*;
import com.dimension.screenroom.repository.*;
import com.dimension.screenroom.util.PasswordUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.Hibernate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;
import javax.validation.constraints.Email;
import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class ScreenroomController {
    private final UserRepository userRepository;
    private final AnimeRepository animeRepository;
    private final RatingRepository ratingRepository;
    private final CommentRepository commentRepository;
    private final GenreRepository genreRepository;
    private final AuthTokenRepository authTokenRepository;
    private final WatchlistRepository watchlistRepository;
    private final CommentLikeRepository commentLikeRepository;
    private final ReviewRepository reviewRepository;
    private final ReviewLikeRepository reviewLikeRepository;
    private final CommunityItemRepository communityItemRepository;
    private final CommunityItemMemberRepository communityItemMemberRepository;
    private final TopicPostRepository topicPostRepository;
    private static final Pattern BILIBILI_SEASON = Pattern.compile("/bangumi/play/ss(\\d+)");
    private static final Pattern BILIBILI_EPISODE = Pattern.compile("/bangumi/play/ep(\\d+)");

    public ScreenroomController(UserRepository userRepository, AnimeRepository animeRepository,
                                RatingRepository ratingRepository, CommentRepository commentRepository,
                                GenreRepository genreRepository, AuthTokenRepository authTokenRepository,
                                WatchlistRepository watchlistRepository, CommentLikeRepository commentLikeRepository,
                                ReviewRepository reviewRepository, ReviewLikeRepository reviewLikeRepository,
                                CommunityItemRepository communityItemRepository,
                                CommunityItemMemberRepository communityItemMemberRepository,
                                TopicPostRepository topicPostRepository) {
        this.userRepository = userRepository;
        this.animeRepository = animeRepository;
        this.ratingRepository = ratingRepository;
        this.commentRepository = commentRepository;
        this.genreRepository = genreRepository;
        this.authTokenRepository = authTokenRepository;
        this.watchlistRepository = watchlistRepository;
        this.commentLikeRepository = commentLikeRepository;
        this.reviewRepository = reviewRepository;
        this.reviewLikeRepository = reviewLikeRepository;
        this.communityItemRepository = communityItemRepository;
        this.communityItemMemberRepository = communityItemMemberRepository;
        this.topicPostRepository = topicPostRepository;
    }

    @GetMapping("/bilibili/resolve")
    public ResponseEntity<Map<String, Object>> resolveBilibili(@RequestParam String url) {
        String text = url == null ? "" : url.trim();
        String key = null;
        Matcher season = BILIBILI_SEASON.matcher(text);
        if (season.find()) {
            key = "season_id=" + season.group(1);
        } else {
            Matcher episode = BILIBILI_EPISODE.matcher(text);
            if (episode.find()) key = "ep_id=" + episode.group(1);
        }
        if (key == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "仅支持 Bilibili 番剧链接"));
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set("User-Agent", "Mozilla/5.0");
            headers.set("Referer", "https://www.bilibili.com/");
            String body = new RestTemplate().exchange(
                    "https://api.bilibili.com/pgc/view/web/season?" + key,
                    HttpMethod.GET, new HttpEntity<>(headers), String.class).getBody();
            JsonNode root = new ObjectMapper().readTree(body == null ? "{}" : body);
            JsonNode episodes = root.path("result").path("episodes");
            String bvid = episodes.isArray() && episodes.size() > 0
                    ? episodes.get(0).path("bvid").asText("") : "";
            if (bvid.isEmpty()) {
                return ResponseEntity.status(502).body(Map.of("message", "未找到可播放的 Bilibili 视频"));
            }
            Map<String, Object> result = new HashMap<>();
            result.put("bvid", bvid);
            result.put("embed", "https://player.bilibili.com/player.html?bvid=" + bvid + "&page=1&high_quality=1&danmaku=0");
            result.put("web", "https://www.bilibili.com/video/" + bvid);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.status(502).body(Map.of("message", "Bilibili 资源解析失败"));
        }
    }

    @PostMapping("/auth/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
        User user = userRepository.findByUsernameOrEmail(request.username, request.username).orElse(null);
        boolean passwordOk = false;
        if (user != null) {
            passwordOk = request.password.equals(user.password);
            // 仅兼容旧库可能残留的 salt$hash；当前演示库 users.password 为明文
            if (!passwordOk && user.password != null && user.password.indexOf('$') > 0) {
                passwordOk = PasswordUtil.matches(request.password, user.password);
            }
        }
        if (!passwordOk) {
            return ResponseEntity.status(401).body(Map.of("message", "账号或密码错误"));
        }
        if (user.status == UserStatus.BANNED) {
            return ResponseEntity.status(403).body(Map.of("message", "账号已被封禁，请联系管理员"));
        }
        return ResponseEntity.ok(issueToken(user, TokenScope.USER));
    }

    @PostMapping("/admin/login")
    public ResponseEntity<?> adminLogin(@Valid @RequestBody LoginRequest request) {
        User user = userRepository.findByUsernameOrEmail(request.username, request.username).orElse(null);
        boolean passwordOk = false;
        if (user != null) {
            passwordOk = request.password.equals(user.password);
            if (!passwordOk && user.password != null && user.password.indexOf('$') > 0) {
                passwordOk = PasswordUtil.matches(request.password, user.password);
            }
        }
        if (!passwordOk) {
            return ResponseEntity.status(401).body(Map.of("message", "账号或密码错误"));
        }
        if (user.role != Role.ADMIN) {
            return ResponseEntity.status(403).body(Map.of("message", "需要管理员权限"));
        }
        if (user.status == UserStatus.BANNED) {
            return ResponseEntity.status(403).body(Map.of("message", "账号已被封禁，无法登录管理后台"));
        }
        return ResponseEntity.ok(issueToken(user, TokenScope.ADMIN));
    }

    @PostMapping("/auth/register")
    public ResponseEntity<?> register(@Valid @RequestBody RegisterRequest request) {
        if (userRepository.existsByUsername(request.username)) {
            return ResponseEntity.badRequest().body(Map.of("message", "用户名已存在"));
        }
        if (userRepository.existsByEmail(request.email)) {
            return ResponseEntity.badRequest().body(Map.of("message", "邮箱已注册"));
        }
        User user = new User();
        user.username = request.username.trim();
        user.email = request.email.trim();
        user.nickname = request.username.trim();
        user.password = request.password;
        user.role = Role.USER;
        userRepository.save(user);
        return ResponseEntity.ok(issueToken(user, TokenScope.USER));
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<?> logout(HttpServletRequest request) {
        AuthToken token = (AuthToken) request.getAttribute("authToken");
        if (token != null) authTokenRepository.delete(token);
        return ResponseEntity.ok(Map.of("message", "已退出登录"));
    }

    @GetMapping("/auth/me")
    public Map<String, Object> me(HttpServletRequest request) {
        User user = currentUser(request);
        return userView(user);
    }

    @GetMapping("/auth/profile")
    @Transactional(readOnly = true)
    public Map<String, Object> profile(HttpServletRequest request) {
        User user = currentUser(request);
        Map<String, Object> result = new HashMap<>(userView(user));
        List<Map<String, Object>> ratings = ratingRepository.findProfileRatings(user.id).stream()
                .map(item -> {
                    Map<String, Object> row = new HashMap<>();
                    row.put("animeId", item.anime.id);
                    row.put("title", item.anime.title);
                    row.put("coverUrl", item.anime.coverUrl);
                    row.put("score", item.score);
                    row.put("animeScore", item.anime.score.doubleValue());
                    row.put("scoreCount", item.anime.scoreCount);
                    row.put("mediaType", item.anime.mediaType.name());
                    row.put("createdAt", item.createdAt == null ? null : item.createdAt.toString());
                    return row;
                }).collect(Collectors.toList());
        List<CommentResponse> comments = commentRepository.findByUserIdOrderByCreatedAtDesc(user.id).stream()
                .map(item -> toCommentResponse(item, user)).collect(Collectors.toList());
        List<WatchlistResponse> watchlist = watchlistRepository.findByUserIdOrderByUpdatedAtDesc(user.id).stream()
                .map(this::toWatchlistResponse).collect(Collectors.toList());
        result.put("ratingCount", ratings.size());
        result.put("commentCount", comments.size());
        result.put("watchlistCount", watchlist.size());
        result.put("ratings", ratings);
        result.put("comments", comments);
        result.put("watchlist", watchlist);
        return result;
    }

    @GetMapping("/watchlist")
    @Transactional(readOnly = true)
    public List<WatchlistResponse> watchlist(HttpServletRequest request) {
        User user = currentUser(request);
        return watchlistRepository.findByUserIdOrderByUpdatedAtDesc(user.id).stream()
                .map(this::toWatchlistResponse).collect(Collectors.toList());
    }

    @PostMapping("/watchlist/{animeId}")
    @Transactional
    public WatchlistResponse saveWatchlist(@PathVariable Long animeId, @Valid @RequestBody WatchlistRequest request,
                                           HttpServletRequest httpRequest) {
        User user = currentUser(httpRequest);
        Anime anime = findAnime(animeId);
        Watchlist item = watchlistRepository.findByUserIdAndAnimeId(user.id, animeId).orElseGet(Watchlist::new);
        if (item.id == null) {
            item.user = user;
            item.anime = anime;
        }
        item.status = WatchStatus.valueOf(request.status.trim().toUpperCase());
        item.updatedAt = Instant.now();
        watchlistRepository.save(item);
        return toWatchlistResponse(item);
    }

    @DeleteMapping("/watchlist/{animeId}")
    @Transactional
    public Map<String, Object> removeWatchlist(@PathVariable Long animeId, HttpServletRequest request) {
        User user = currentUser(request);
        watchlistRepository.deleteByUserIdAndAnimeId(user.id, animeId);
        return Map.of("message", "已从片单移除");
    }

    @GetMapping
    public Map<String, Object> serviceInfo() {
        return Map.of("name", "次元放映室 API", "status", "running",
                "auth", "Bearer Token", "frontend", "http://localhost:5174");
    }

    @GetMapping("/anime")
    @Transactional(readOnly = true)
    public List<AnimeResponse> listAnime() {
        return animeRepository.findAllByOrderBySortOrderAscScoreDesc().stream().map(this::toAnimeResponse).collect(Collectors.toList());
    }

    @GetMapping("/anime/page")
    @Transactional(readOnly = true)
    public Map<String, Object> animePage(@RequestParam(defaultValue = "ANIME") String mediaType,
                                          @RequestParam(defaultValue = "全部") String genre,
                                          @RequestParam(defaultValue = "全部") String status,
                                          @RequestParam(defaultValue = "") String keyword,
                                          @RequestParam(defaultValue = "default") String sortBy,
                                          @RequestParam(defaultValue = "0") int offset,
                                          @RequestParam(defaultValue = "10") int limit) {
        return buildAnimePage(mediaType, genre, status, keyword, sortBy, offset, limit);
    }

    // 管理端作品列表需要同时展示番剧与电影，mediaType 默认 ALL 时不做类型过滤
    @GetMapping("/admin/anime/page")
    @Transactional(readOnly = true)
    public Map<String, Object> adminAnimePage(@RequestParam(defaultValue = "ALL") String mediaType,
                                              @RequestParam(defaultValue = "全部") String genre,
                                              @RequestParam(defaultValue = "全部") String status,
                                              @RequestParam(defaultValue = "") String keyword,
                                              @RequestParam(defaultValue = "default") String sortBy,
                                              @RequestParam(defaultValue = "0") int offset,
                                              @RequestParam(defaultValue = "10") int limit) {
        return buildAnimePage(mediaType, genre, status, keyword, sortBy, offset, limit);
    }

    private Map<String, Object> buildAnimePage(String mediaType, String genre, String status,
                                               String keyword, String sortBy, int offset, int limit) {
        List<Anime> filtered = animeRepository.findAllByOrderBySortOrderAscScoreDesc().stream()
                .filter(anime -> "ALL".equals(mediaType) || anime.mediaType == null || anime.mediaType.name().equals(mediaType))
                .filter(anime -> "全部".equals(genre) || (anime.genres != null && anime.genres.stream()
                        .anyMatch(item -> item.name.equals(genre))))
                .filter(anime -> "全部".equals(status) || (anime.status != null && anime.status.name().equals(status)))
                .filter(anime -> {
                    String query = keyword == null ? "" : keyword.trim().toLowerCase();
                    if (query.isEmpty()) return true;
                    String haystack = (anime.title == null ? "" : anime.title.toLowerCase()) + " "
                            + (anime.originalTitle == null ? "" : anime.originalTitle.toLowerCase());
                    return haystack.contains(query);
                })
                .collect(Collectors.toList());
        if ("title".equals(sortBy)) {
            filtered.sort((a, b) -> a.title.compareTo(b.title));
        } else if ("count".equals(sortBy)) {
            filtered.sort((a, b) -> Integer.compare(safeCount(b.scoreCount), safeCount(a.scoreCount)));
        } else if ("latest".equals(sortBy)) {
            filtered.sort((a, b) -> {
                Instant ta = a.createdAt == null ? Instant.EPOCH : a.createdAt;
                Instant tb = b.createdAt == null ? Instant.EPOCH : b.createdAt;
                return tb.compareTo(ta);
            });
        } else if ("score".equals(sortBy)) {
            filtered.sort((a, b) -> a.score.compareTo(b.score));
        }
        Map<String, Object> result = paginate(filtered, offset, limit, this::toAnimeResponse);
        // 筛选栏需要完整的标签集合，与当前媒体类型无关地返回全部标签。
        // Anime.genres 是 HashSet，遍历顺序不稳定；按 genres 表 id 排序，保证每次请求返回相同顺序
        Set<String> usedNames = new HashSet<>();
        animeRepository.findAll().forEach(anime -> {
            if (anime.genres != null) anime.genres.forEach(item -> usedNames.add(item.name));
        });
        List<String> allGenres = new ArrayList<>();
        allGenres.add("全部");
        genreRepository.findAll().stream()
                .sorted((left, right) -> Long.compare(left.id, right.id))
                .map(row -> row.name)
                .filter(usedNames::contains)
                .forEach(name -> {
                    if (!allGenres.contains(name)) allGenres.add(name);
                });
        result.put("genres", allGenres);
        return result;
    }

    @GetMapping("/anime/{animeId}")
    @Transactional(readOnly = true)
    public AnimeResponse anime(@PathVariable Long animeId) {
        return toAnimeResponse(findAnime(animeId));
    }

    @GetMapping("/anime/{animeId}/rating")
    @Transactional(readOnly = true)
    public RatingSummary rating(@PathVariable Long animeId, HttpServletRequest request) {
        findAnime(animeId);
        return ratingSummary(animeId, optionalUser(request));
    }

    @PostMapping("/anime/{animeId}/ratings")
    @Transactional
    public RatingSummary rate(@PathVariable Long animeId, @Valid @RequestBody RatingRequest request, HttpServletRequest request2) {
        User user = currentUser(request2);
        Anime anime = findAnime(animeId);
        Rating rating = ratingRepository.findByUserIdAndAnimeId(user.id, animeId).orElseGet(Rating::new);
        if (rating.id == null) {
            rating.user = user;
            rating.anime = anime;
            rating.createdAt = Instant.now();
        }
        rating.score = request.score;
        ratingRepository.save(rating);
        recalculateScore(anime);
        return ratingSummary(animeId, user);
    }

    @DeleteMapping("/anime/{animeId}/ratings")
    @Transactional
    public RatingSummary removeRating(@PathVariable Long animeId, HttpServletRequest request) {
        User user = currentUser(request);
        Anime anime = findAnime(animeId);
        ratingRepository.findByUserIdAndAnimeId(user.id, animeId).ifPresent(ratingRepository::delete);
        recalculateScore(anime);
        return ratingSummary(animeId, user);
    }

    @GetMapping("/anime/{animeId}/comments")
    @Transactional(readOnly = true)
    public List<CommentResponse> listComments(@PathVariable Long animeId, HttpServletRequest request) {
        User viewer = optionalUser(request);
        return commentRepository.findByAnimeIdOrderByCreatedAtDesc(animeId).stream()
                .map(item -> toCommentResponse(item, viewer)).collect(Collectors.toList());
    }

    @GetMapping("/anime/{animeId}/comments/page")
    @Transactional(readOnly = true)
    public Map<String, Object> listCommentsPage(@PathVariable Long animeId,
                                                 @RequestParam(defaultValue = "0") int offset,
                                                 @RequestParam(defaultValue = "10") int limit,
                                                 HttpServletRequest request) {
        User viewer = optionalUser(request);
        return paginate(commentRepository.findByAnimeIdOrderByCreatedAtDesc(animeId), offset, limit,
                item -> toCommentResponse(item, viewer));
    }

    @PostMapping("/anime/{animeId}/comments")
    @Transactional
    public CommentResponse comment(@PathVariable Long animeId, @Valid @RequestBody CommentRequest request,
                                   HttpServletRequest httpRequest) {
        User user = currentUser(httpRequest);
        Comment comment = new Comment();
        comment.user = user;
        comment.anime = findAnime(animeId);
        comment.content = request.content.trim();
        comment.likes = 0;
        comment.createdAt = Instant.now();
        commentRepository.save(comment);
        return toCommentResponse(comment, user);
    }

    @PostMapping("/comments/{commentId}/like")
    @Transactional
    public Map<String, Object> toggleCommentLike(@PathVariable Long commentId, HttpServletRequest request) {
        User user = currentUser(request);
        Comment comment = commentRepository.findById(commentId)
                .orElseThrow(() -> new IllegalArgumentException("评论不存在"));
        Optional<CommentLike> existing = commentLikeRepository.findByUserIdAndCommentId(user.id, commentId);
        boolean liked;
        if (existing.isPresent()) {
            commentLikeRepository.delete(existing.get());
            comment.likes = Math.max(0, (comment.likes == null ? 0 : comment.likes) - 1);
            liked = false;
        } else {
            CommentLike like = new CommentLike();
            like.user = user;
            like.comment = comment;
            commentLikeRepository.save(like);
            comment.likes = (comment.likes == null ? 0 : comment.likes) + 1;
            liked = true;
        }
        commentRepository.save(comment);
        return Map.of("liked", liked, "likes", comment.likes);
    }

    @GetMapping("/search")
    @Transactional(readOnly = true)
    public Map<String, Object> search(@RequestParam(defaultValue = "") String q, HttpServletRequest request) {
        String keyword = q.trim();
        Map<String, Object> result = new HashMap<>();
        if (keyword.isEmpty()) {
            result.put("anime", List.of());
            result.put("comments", List.of());
            return result;
        }
        User viewer = optionalUser(request);
        result.put("anime", animeRepository.search(keyword).stream().map(this::toAnimeResponse).collect(Collectors.toList()));
        result.put("comments", commentRepository.findByContentContainingIgnoreCase(keyword).stream()
                .map(item -> toCommentResponse(item, viewer)).collect(Collectors.toList()));
        return result;
    }

    @GetMapping("/reviews")
    @Transactional(readOnly = true)
    public Map<String, Object> reviews(@RequestParam(defaultValue = "latest") String sort,
                                       @RequestParam(defaultValue = "") String keyword,
                                       @RequestParam(defaultValue = "50") int limit,
                                       HttpServletRequest request) {
        int size = Math.max(1, Math.min(limit, 100));
        User viewer = optionalUser(request);
        String query = keyword == null ? "" : keyword.trim().toLowerCase();
        List<Review> all = reviewRepository.findAll();
        List<Review> sorted = sortReviews(all, sort, query);
        List<ReviewResponse> list = sorted.stream().limit(size)
                .map(item -> toReviewResponse(item, viewer)).collect(Collectors.toList());
        Map<String, Object> stats = new HashMap<>();
        stats.put("total", all.size());
        stats.put("writers", all.stream().map(item -> item.user.id).distinct().count());
        stats.put("likes", all.stream().mapToInt(this::safeLikes).sum());
        stats.put("avgScore", all.isEmpty() ? 0 : roundScore(all.stream().mapToInt(this::safeScore).average().orElse(0)));
        Map<String, Object> result = new HashMap<>();
        result.put("reviews", list);
        result.put("stats", stats);
        result.put("writers", reviewWriters());
        return result;
    }

    @GetMapping("/reviews/page")
    @Transactional(readOnly = true)
    public Map<String, Object> reviewsPage(@RequestParam(defaultValue = "latest") String sort,
                                           @RequestParam(defaultValue = "") String keyword,
                                           @RequestParam(defaultValue = "0") int offset,
                                           @RequestParam(defaultValue = "10") int limit,
                                           HttpServletRequest request) {
        User viewer = optionalUser(request);
        String query = keyword == null ? "" : keyword.trim().toLowerCase();
        List<Review> sorted = sortReviews(reviewRepository.findAll(), sort, query);
        return paginate(sorted, offset, limit, item -> toReviewResponse(item, viewer));
    }

    private List<Review> sortReviews(List<Review> all, String sort, String query) {
        List<Review> filtered = all.stream().filter(item -> matchesReview(item, query)).collect(Collectors.toList());
        List<Review> sorted = new ArrayList<>(filtered);
        if ("score".equals(sort)) {
            sorted.sort((left, right) -> {
                int primary = Integer.compare(safeScore(right), safeScore(left));
                return primary != 0 ? primary : compareCreated(right, left);
            });
        } else if ("hot".equals(sort)) {
            sorted.sort((left, right) -> {
                int primary = Integer.compare(safeLikes(right), safeLikes(left));
                return primary != 0 ? primary : compareCreated(right, left);
            });
        } else {
            sorted.sort((left, right) -> compareCreated(right, left));
        }
        return sorted;
    }

    @PostMapping("/reviews")
    @Transactional
    public ReviewResponse createReview(@Valid @RequestBody ReviewRequest request, HttpServletRequest httpRequest) {
        User user = currentUser(httpRequest);
        Review review = new Review();
        review.user = user;
        review.anime = findAnime(request.animeId);
        review.title = request.title.trim();
        review.content = request.content.trim();
        review.score = request.score;
        review.likes = 0;
        review.createdAt = Instant.now();
        reviewRepository.save(review);
        return toReviewResponse(review, user);
    }

    @PostMapping("/reviews/{reviewId}/like")
    @Transactional
    public Map<String, Object> likeReview(@PathVariable Long reviewId, HttpServletRequest request) {
        User user = currentUser(request);
        Review review = reviewRepository.findById(reviewId).orElseThrow(() -> new IllegalArgumentException("漫评不存在"));
        Optional<ReviewLike> existing = reviewLikeRepository.findByUserIdAndReviewId(user.id, reviewId);
        boolean liked;
        if (existing.isPresent()) {
            reviewLikeRepository.delete(existing.get());
            liked = false;
        } else {
            ReviewLike like = new ReviewLike();
            like.user = user;
            like.review = review;
            like.createdAt = Instant.now();
            reviewLikeRepository.save(like);
            liked = true;
        }
        int likes = Math.max(0, safeLikes(review) + (liked ? 1 : -1));
        review.likes = likes;
        reviewRepository.save(review);
        Map<String, Object> result = new HashMap<>();
        result.put("liked", liked);
        result.put("likes", likes);
        return result;
    }

    @GetMapping("/community/comments/page")
    @Transactional(readOnly = true)
    public Map<String, Object> communityCommentsPage(@RequestParam(defaultValue = "0") int offset,
                                                      @RequestParam(defaultValue = "10") int limit,
                                                      HttpServletRequest request) {
        User viewer = optionalUser(request);
        return paginate(commentRepository.findAllByOrderByCreatedAtDesc(), offset, limit,
                item -> toCommentResponse(item, viewer));
    }

    @GetMapping("/community")
    @Transactional(readOnly = true)
    public Map<String, Object> community(@RequestParam(defaultValue = "12") int limit, HttpServletRequest request) {
        int size = Math.max(1, Math.min(limit, 50));
        User viewer = optionalUser(request);
        List<CommentResponse> latest = commentRepository.findAllByOrderByCreatedAtDesc().stream()
                .limit(size).map(item -> toCommentResponse(item, viewer)).collect(Collectors.toList());
        Map<Long, Long> counts = commentRepository.findAll().stream()
                .collect(Collectors.groupingBy(item -> item.anime.id, Collectors.counting()));
        List<Map<String, Object>> hotAnime = counts.entrySet().stream()
                .sorted((left, right) -> Long.compare(right.getValue(), left.getValue()))
                .limit(5).map(entry -> animeRepository.findById(entry.getKey()).map(anime -> {
                    Map<String, Object> row = new HashMap<>();
                    row.put("animeId", anime.id);
                    row.put("title", anime.title);
                    row.put("coverUrl", anime.coverUrl);
                    row.put("commentCount", entry.getValue());
                    return row;
                }).orElse(null)).filter(Objects::nonNull).collect(Collectors.toList());
        List<CommunityItem> topics = communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.TOPIC);
        List<CommunityItem> groups = communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.GROUP);
        List<CommunityItem> events = communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.EVENT);
        List<Map<String, Object>> topicMaps = topics.stream().map(item -> toCommunityItemMap(item, viewer)).collect(Collectors.toList());
        List<Map<String, Object>> groupMaps = groups.stream().map(item -> toCommunityItemMap(item, viewer)).collect(Collectors.toList());
        List<Map<String, Object>> eventMaps = events.stream().map(item -> toCommunityItemMap(item, viewer)).collect(Collectors.toList());
        Map<String, Object> stats = new HashMap<>();
        stats.put("topicCount", topics.size());
        stats.put("groupCount", groups.size());
        stats.put("eventCount", events.size());
        stats.put("postCount", Math.toIntExact(topicPostRepository.count()));
        stats.put("memberCount", Math.toIntExact(communityItemMemberRepository.count()));
        stats.put("reviewCount", Math.toIntExact(reviewRepository.count()));
        stats.put("writerCount", (int) reviewRepository.findAll().stream().map(item -> item.user.id).distinct().count());
        Map<String, Object> result = new HashMap<>();
        result.put("comments", latest);
        result.put("hotAnime", hotAnime);
        result.put("topics", topicMaps);
        result.put("groups", groupMaps);
        result.put("events", eventMaps);
        result.put("stats", stats);
        result.put("writers", reviewWriters());
        result.put("trendingTags", trendingTags(topics, groups));
        return result;
    }

    @GetMapping("/community/topics/{itemId}")
    @Transactional(readOnly = true)
    public ResponseEntity<?> topicDetail(@PathVariable Long itemId) {
        return communityItemRepository.findById(itemId)
                .filter(item -> item.kind == CommunityItemKind.TOPIC)
                .map(item -> {
                    Map<String, Object> result = new HashMap<>();
                    result.put("topic", toCommunityItemMap(item, null));
                    result.put("posts", topicPostRepository.findByItemIdOrderByCreatedAtAsc(itemId).stream()
                            .map(this::toTopicPostMap).collect(Collectors.toList()));
                    return ResponseEntity.ok(result);
                })
                .orElseGet(() -> ResponseEntity.status(404).body(Map.of("message", "话题不存在")));
    }

    @GetMapping("/community/topics/{itemId}/posts/page")
    @Transactional(readOnly = true)
    public Map<String, Object> topicPostsPage(@PathVariable Long itemId,
                                               @RequestParam(defaultValue = "0") int offset,
                                               @RequestParam(defaultValue = "10") int limit) {
        return paginate(topicPostRepository.findByItemIdOrderByCreatedAtAsc(itemId), offset, limit,
                this::toTopicPostMap);
    }

    @PostMapping("/community/topics")
    @Transactional
    public Map<String, Object> createTopic(@Valid @RequestBody TopicRequest request, HttpServletRequest httpRequest) {
        User user = currentUser(httpRequest);
        CommunityItem item = new CommunityItem();
        item.kind = CommunityItemKind.TOPIC;
        item.title = request.title.trim();
        item.description = trimToNull(request.description);
        item.tag = "新话题";
        item.color = allowedColor(request.color);
        item.baseCount = 0;
        item.user = user;
        item.createdAt = Instant.now();
        communityItemRepository.save(item);
        if (item.description != null) {
            TopicPost post = new TopicPost();
            post.item = item;
            post.user = user;
            post.content = item.description;
            post.createdAt = Instant.now();
            topicPostRepository.save(post);
        }
        return toCommunityItemMap(item, user);
    }

    @PostMapping("/community/topics/{itemId}/posts")
    @Transactional
    public Map<String, Object> createTopicPost(@PathVariable Long itemId, @Valid @RequestBody TopicPostRequest request,
                                               HttpServletRequest httpRequest) {
        User user = currentUser(httpRequest);
        CommunityItem item = communityItemRepository.findById(itemId).orElseThrow(() -> new IllegalArgumentException("话题不存在"));
        if (item.kind != CommunityItemKind.TOPIC) throw new IllegalArgumentException("内容不是话题");
        TopicPost post = new TopicPost();
        post.item = item;
        post.user = user;
        post.content = request.content.trim();
        post.createdAt = Instant.now();
        topicPostRepository.save(post);
        return toTopicPostMap(post);
    }

    @PostMapping("/community/groups/{itemId}/join")
    @Transactional
    public Map<String, Object> toggleGroup(@PathVariable Long itemId, HttpServletRequest request) {
        return toggleMembership(itemId, CommunityItemKind.GROUP, "joined", "memberCount", request);
    }

    @PostMapping("/community/events/{itemId}/signup")
    @Transactional
    public Map<String, Object> toggleEvent(@PathVariable Long itemId, HttpServletRequest request) {
        return toggleMembership(itemId, CommunityItemKind.EVENT, "signedUp", "attendeeCount", request);
    }

    private Map<String, Object> toggleMembership(Long itemId, CommunityItemKind kind, String flagKey,
                                                 String countKey, HttpServletRequest request) {
        User user = currentUser(request);
        CommunityItem item = communityItemRepository.findById(itemId).orElseThrow(() -> new IllegalArgumentException("内容不存在"));
        if (item.kind != kind) throw new IllegalArgumentException("内容类型不匹配");
        Optional<CommunityItemMember> existing = communityItemMemberRepository.findByUserIdAndItemId(user.id, itemId);
        boolean joined;
        if (existing.isPresent()) {
            communityItemMemberRepository.delete(existing.get());
            joined = false;
        } else {
            CommunityItemMember member = new CommunityItemMember();
            member.user = user;
            member.item = item;
            member.createdAt = Instant.now();
            communityItemMemberRepository.save(member);
            joined = true;
        }
        int count = safeCount(item.baseCount) + communityItemMemberRepository.countByItemId(item.id);
        Map<String, Object> result = new HashMap<>();
        result.put(flagKey, joined);
        result.put(countKey, count);
        return result;
    }

    @GetMapping("/admin/overview")
    @Transactional(readOnly = true)
    public Map<String, Object> adminOverview() {
        Map<String, Object> result = new HashMap<>();
        result.put("users", userRepository.count());
        result.put("anime", animeRepository.count());
        result.put("ratings", ratingRepository.count());
        result.put("comments", commentRepository.count());
        double average = ratingRepository.findAll().stream().mapToInt(item -> item.score).average().orElse(0);
        result.put("averageScore", roundScore(average));
        return result;
    }

    @GetMapping("/admin/analytics")
    @Transactional(readOnly = true)
    public Map<String, Object> adminAnalytics() {
        Map<String, Object> result = new HashMap<>();
        List<Anime> animes = animeRepository.findAll();
        List<Map<String, Object>> categories = genreRepository.findAll().stream().map(genre -> {
            long count = animes.stream().filter(anime -> anime.genres != null && anime.genres.contains(genre)).count();
            Map<String, Object> row = new HashMap<>();
            row.put("name", genre.name);
            row.put("count", count);
            return row;
        }).sorted((left, right) -> Long.compare((Long) right.get("count"), (Long) left.get("count"))).collect(Collectors.toList());
        result.put("categories", categories);

        Map<String, Long> statusGroups = animes.stream().collect(Collectors.groupingBy(item -> item.status.name(), Collectors.counting()));
        List<Map<String, Object>> statuses = statusGroups.entrySet().stream().map(entry -> {
            Map<String, Object> row = new HashMap<>();
            row.put("name", entry.getKey());
            row.put("count", entry.getValue());
            return row;
        }).collect(Collectors.toList());
        result.put("statuses", statuses);

        List<Map<String, Object>> topAnime = animeRepository.findAllByOrderByScoreDesc().stream().limit(6).map(anime -> {
            Map<String, Object> row = new HashMap<>();
            row.put("animeId", anime.id);
            row.put("title", anime.title);
            row.put("coverUrl", anime.coverUrl);
            row.put("score", anime.score.doubleValue());
            row.put("scoreCount", anime.scoreCount);
            return row;
        }).collect(Collectors.toList());
        result.put("topAnime", topAnime);

        int[] histogram = new int[10];
        for (Rating rating : ratingRepository.findAll()) {
            if (rating.score >= 1 && rating.score <= 10) histogram[rating.score - 1]++;
        }
        result.put("ratingHistogram", histogram);
        result.put("activeUsers", commentRepository.findAll().stream().map(item -> item.user.id)
                .collect(Collectors.toSet()).size());

        List<Map<String, Object>> watchStats = Arrays.stream(WatchStatus.values()).map(status -> {
            Map<String, Object> row = new HashMap<>();
            row.put("name", status.name());
            row.put("count", watchlistRepository.findAll().stream().filter(item -> item.status == status).count());
            return row;
        }).collect(Collectors.toList());
        result.put("watchStats", watchStats);

        Instant start = Instant.now().minus(6, ChronoUnit.DAYS);
        List<Map<String, Object>> activity = new ArrayList<>();
        for (int offset = 6; offset >= 0; offset--) {
            String date = Instant.now().minus(offset, ChronoUnit.DAYS).toString().substring(0, 10);
            long commentCount = commentRepository.findAll().stream().filter(item -> !item.createdAt.isBefore(start)).count();
            long ratingCount = ratingRepository.findAll().stream().filter(item -> item.createdAt != null && !item.createdAt.isBefore(start)).count();
            Map<String, Object> row = new HashMap<>();
            row.put("date", date);
            row.put("comments", commentCount);
            row.put("ratings", ratingCount);
            activity.add(row);
        }
        result.put("activity", activity);
        return result;
    }

    @GetMapping("/admin/users")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminUsers() {
        return userRepository.findAll().stream().map(user -> {
            Map<String, Object> row = new HashMap<>(userView(user));
            row.put("email", user.email);
            return row;
        }).collect(Collectors.toList());
    }

    @GetMapping("/admin/users/page")
    @Transactional(readOnly = true)
    public Map<String, Object> adminUsersPage(@RequestParam(defaultValue = "0") int offset,
                                               @RequestParam(defaultValue = "10") int limit,
                                               @RequestParam(defaultValue = "") String keyword,
                                               @RequestParam(defaultValue = "ALL") String status) {
        String query = keyword == null ? "" : keyword.trim().toLowerCase();
        Instant now = Instant.now();
        List<User> filtered = userRepository.findAll().stream().filter(user -> {
            String filter = status == null ? "ALL" : status;
            boolean statusMatch;
            if ("BANNED".equals(filter)) statusMatch = user.status == UserStatus.BANNED;
            else if ("ACTIVE".equals(filter)) statusMatch = user.status != UserStatus.BANNED;
            else if ("MUTED".equals(filter)) statusMatch = user.mutedUntil != null && user.mutedUntil.isAfter(now);
            else statusMatch = true;
            if (!statusMatch) return false;
            if (query.isEmpty()) return true;
            return ((user.username == null ? "" : user.username) + " "
                    + (user.nickname == null ? "" : user.nickname) + " "
                    + (user.email == null ? "" : user.email)).toLowerCase().contains(query);
        }).collect(Collectors.toList());
        return paginate(filtered, offset, limit, user -> {
            Map<String, Object> row = new HashMap<>(userView(user));
            row.put("email", user.email);
            return row;
        });
    }

    @DeleteMapping("/admin/users/{userId}")
    @Transactional
    public ResponseEntity<?> deleteUser(@PathVariable Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        if (user.role == Role.ADMIN) return ResponseEntity.badRequest().body(Map.of("message", "管理员账号不能删除"));
        authTokenRepository.deleteByUserId(userId);
        userRepository.delete(user);
        return ResponseEntity.ok(Map.of("message", "用户已删除"));
    }

    // 封号：禁止登录并立即踢掉该用户所有令牌；历史内容保留（与删除用户区分）
    @PutMapping("/admin/users/{userId}/ban")
    @Transactional
    public ResponseEntity<?> banUser(@PathVariable Long userId, @RequestBody(required = false) ModerationRequest request) {
        User user = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        if (user.role == Role.ADMIN) return ResponseEntity.badRequest().body(Map.of("message", "管理员账号不能封禁"));
        user.status = UserStatus.BANNED;
        if (request != null && request.reason != null) user.banReason = request.reason.trim();
        userRepository.save(user);
        authTokenRepository.deleteByUserId(userId);
        return ResponseEntity.ok(Map.of("message", "账号已封禁并强制下线"));
    }

    @PutMapping("/admin/users/{userId}/unban")
    @Transactional
    public ResponseEntity<?> unbanUser(@PathVariable Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        user.status = UserStatus.ACTIVE;
        user.banReason = null;
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("message", "账号已解封"));
    }

    // 禁言：hours <= 0 表示永久（到期时间设为很远的将来），仅拦截发言类写操作
    @PutMapping("/admin/users/{userId}/mute")
    @Transactional
    public ResponseEntity<?> muteUser(@PathVariable Long userId, @RequestBody(required = false) ModerationRequest request) {
        User user = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        if (user.role == Role.ADMIN) return ResponseEntity.badRequest().body(Map.of("message", "管理员账号不能禁言"));
        long hours = request == null || request.hours == null ? 24 : request.hours;
        // TIMESTAMP 上限为 2038 年，永久禁言用一个足够远的哨兵时间（2037 年底）
        user.mutedUntil = hours <= 0 ? Instant.parse("2037-12-31T23:59:59Z") : Instant.now().plus(hours, ChronoUnit.HOURS);
        if (request != null && request.reason != null) user.muteReason = request.reason.trim();
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("message", "账号已禁言"));
    }

    @PutMapping("/admin/users/{userId}/unmute")
    @Transactional
    public ResponseEntity<?> unmuteUser(@PathVariable Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new IllegalArgumentException("用户不存在"));
        user.mutedUntil = null;
        user.muteReason = null;
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("message", "已解除禁言"));
    }

    @GetMapping("/admin/comments")
    @Transactional(readOnly = true)
    public List<CommentResponse> adminComments() {
        return commentRepository.findAllByOrderByCreatedAtDesc().stream().map(item -> toCommentResponse(item, null)).collect(Collectors.toList());
    }

    @GetMapping("/admin/comments/page")
    @Transactional(readOnly = true)
    public Map<String, Object> adminCommentsPage(@RequestParam(defaultValue = "0") int offset,
                                                  @RequestParam(defaultValue = "10") int limit) {
        return paginate(commentRepository.findAllByOrderByCreatedAtDesc(), offset, limit,
                item -> toCommentResponse(item, null));
    }

    @DeleteMapping("/admin/comments/{commentId}")
    @Transactional
    public ResponseEntity<?> deleteComment(@PathVariable Long commentId) {
        if (!commentRepository.existsById(commentId)) return ResponseEntity.status(404).body(Map.of("message", "评论不存在"));
        commentRepository.deleteById(commentId);
        return ResponseEntity.ok(Map.of("message", "评论已删除"));
    }

    @PostMapping("/admin/anime")
    @Transactional
    public AnimeResponse createAnime(@Valid @RequestBody AnimeRequest request) {
        Anime anime = new Anime();
        applyAnimeRequest(anime, request);
        anime.score = BigDecimal.ZERO;
        anime.scoreCount = 0;
        anime.genres = resolveGenres(request.genres);
        animeRepository.save(anime);
        return toAnimeResponse(anime);
    }

    @PutMapping("/admin/anime/{animeId}")
    @Transactional
    public AnimeResponse updateAnime(@PathVariable Long animeId, @Valid @RequestBody AnimeRequest request) {
        Anime anime = findAnime(animeId);
        applyAnimeRequest(anime, request);
        if (request.genres != null) anime.genres = resolveGenres(request.genres);
        animeRepository.save(anime);
        return toAnimeResponse(anime);
    }

    @PutMapping("/admin/anime/{animeId}/genres")
    @Transactional
    public AnimeResponse updateGenres(@PathVariable Long animeId, @Valid @RequestBody GenreRequest request) {
        Anime anime = findAnime(animeId);
        anime.genres = resolveGenres(request.genres);
        animeRepository.save(anime);
        return toAnimeResponse(anime);
    }

    @GetMapping("/admin/reviews")
    @Transactional(readOnly = true)
    public List<ReviewResponse> adminReviews() {
        return reviewRepository.findAll().stream()
                .sorted((left, right) -> compareCreated(right, left))
                .map(item -> toReviewResponse(item, null)).collect(Collectors.toList());
    }

    @GetMapping("/admin/reviews/page")
    @Transactional(readOnly = true)
    public Map<String, Object> adminReviewsPage(@RequestParam(defaultValue = "0") int offset,
                                                 @RequestParam(defaultValue = "10") int limit) {
        return paginate(reviewRepository.findAll().stream()
                .sorted((left, right) -> compareCreated(right, left)).collect(Collectors.toList()),
                offset, limit, item -> toReviewResponse(item, null));
    }

    @DeleteMapping("/admin/reviews/{reviewId}")
    @Transactional
    public ResponseEntity<?> deleteReview(@PathVariable Long reviewId) {
        if (!reviewRepository.existsById(reviewId)) return ResponseEntity.status(404).body(Map.of("message", "漫评不存在"));
        reviewLikeRepository.findAll().stream()
                .filter(like -> like.review != null && like.review.id.equals(reviewId))
                .forEach(reviewLikeRepository::delete);
        reviewRepository.deleteById(reviewId);
        return ResponseEntity.ok(Map.of("message", "漫评已删除"));
    }

    @GetMapping("/admin/community")
    @Transactional(readOnly = true)
    public Map<String, Object> adminCommunity() {
        Map<String, Object> result = new HashMap<>();
        result.put("topics", communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.TOPIC)
                .stream().map(item -> toCommunityItemMap(item, null)).collect(Collectors.toList()));
        result.put("groups", communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.GROUP)
                .stream().map(item -> toCommunityItemMap(item, null)).collect(Collectors.toList()));
        result.put("events", communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.EVENT)
                .stream().map(item -> toCommunityItemMap(item, null)).collect(Collectors.toList()));
        result.put("posts", topicPostRepository.findAll().stream()
                .sorted((left, right) -> {
                    Instant a = left.createdAt == null ? Instant.EPOCH : left.createdAt;
                    Instant b = right.createdAt == null ? Instant.EPOCH : right.createdAt;
                    return b.compareTo(a);
                })
                .map(this::toAdminTopicPostMap).collect(Collectors.toList()));
        return result;
    }

    // 管理端社群内容列表：话题 / 小组 / 放映会合并后按时间倒序分页
    @GetMapping("/admin/community/items/page")
    @Transactional(readOnly = true)
    public Map<String, Object> adminCommunityItemsPage(@RequestParam(defaultValue = "0") int offset,
                                                       @RequestParam(defaultValue = "10") int limit) {
        List<CommunityItem> items = new ArrayList<>();
        items.addAll(communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.TOPIC));
        items.addAll(communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.GROUP));
        items.addAll(communityItemRepository.findByKindOrderByCreatedAtDesc(CommunityItemKind.EVENT));
        items.sort((left, right) -> {
            Instant a = left.createdAt == null ? Instant.EPOCH : left.createdAt;
            Instant b = right.createdAt == null ? Instant.EPOCH : right.createdAt;
            return b.compareTo(a);
        });
        return paginate(items, offset, limit, item -> toCommunityItemMap(item, null));
    }

    // 管理端话题回复列表：按时间倒序分页
    @GetMapping("/admin/community/posts/page")
    @Transactional(readOnly = true)
    public Map<String, Object> adminCommunityPostsPage(@RequestParam(defaultValue = "0") int offset,
                                                       @RequestParam(defaultValue = "10") int limit) {
        List<TopicPost> posts = topicPostRepository.findAll().stream()
                .sorted((left, right) -> {
                    Instant a = left.createdAt == null ? Instant.EPOCH : left.createdAt;
                    Instant b = right.createdAt == null ? Instant.EPOCH : right.createdAt;
                    return b.compareTo(a);
                }).collect(Collectors.toList());
        return paginate(posts, offset, limit, this::toAdminTopicPostMap);
    }

    @DeleteMapping("/admin/community/{itemId}")
    @Transactional
    public ResponseEntity<?> deleteCommunityItem(@PathVariable Long itemId) {
        if (!communityItemRepository.existsById(itemId)) return ResponseEntity.status(404).body(Map.of("message", "社群内容不存在"));
        topicPostRepository.findByItemIdOrderByCreatedAtAsc(itemId).forEach(topicPostRepository::delete);
        communityItemMemberRepository.findAll().stream()
                .filter(member -> member.item != null && member.item.id.equals(itemId))
                .forEach(communityItemMemberRepository::delete);
        communityItemRepository.deleteById(itemId);
        return ResponseEntity.ok(Map.of("message", "社群内容已删除"));
    }

    @DeleteMapping("/admin/community/posts/{postId}")
    @Transactional
    public ResponseEntity<?> deleteTopicPost(@PathVariable Long postId) {
        if (!topicPostRepository.existsById(postId)) return ResponseEntity.status(404).body(Map.of("message", "回复不存在"));
        topicPostRepository.deleteById(postId);
        return ResponseEntity.ok(Map.of("message", "回复已删除"));
    }

    @GetMapping("/admin/genres")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminGenres() {
        return buildAdminGenreRows();
    }

    @GetMapping("/admin/genres/page")
    @Transactional(readOnly = true)
    public Map<String, Object> adminGenresPage(@RequestParam(defaultValue = "0") int offset,
                                               @RequestParam(defaultValue = "10") int limit) {
        return paginate(buildAdminGenreRows(), offset, limit, row -> row);
    }

    private List<Map<String, Object>> buildAdminGenreRows() {
        List<Anime> animes = animeRepository.findAll();
        return genreRepository.findAll().stream().map(genre -> {
            Map<String, Object> row = new HashMap<>();
            row.put("id", genre.id);
            row.put("name", genre.name);
            row.put("count", animes.stream().filter(anime -> anime.genres != null && anime.genres.contains(genre)).count());
            return row;
        }).sorted((left, right) -> Long.compare((Long) right.get("count"), (Long) left.get("count")))
                .collect(Collectors.toList());
    }

    @PostMapping("/admin/genres")
    @Transactional
    public Map<String, Object> createGenre(@Valid @RequestBody GenreNameRequest request) {
        String name = request.name.trim();
        if (genreRepository.findByName(name).isPresent()) throw new IllegalArgumentException("标签已存在");
        Genre genre = new Genre();
        genre.name = name;
        genreRepository.save(genre);
        Map<String, Object> row = new HashMap<>();
        row.put("id", genre.id);
        row.put("name", genre.name);
        row.put("count", 0);
        return row;
    }

    @PutMapping("/admin/genres/{genreId}")
    @Transactional
    public Map<String, Object> renameGenre(@PathVariable Long genreId, @Valid @RequestBody GenreNameRequest request) {
        Genre genre = genreRepository.findById(genreId).orElseThrow(() -> new IllegalArgumentException("标签不存在"));
        String name = request.name.trim();
        genreRepository.findByName(name).filter(other -> !other.id.equals(genreId))
                .ifPresent(other -> { throw new IllegalArgumentException("标签已存在"); });
        genre.name = name;
        genreRepository.save(genre);
        Map<String, Object> row = new HashMap<>();
        row.put("id", genre.id);
        row.put("name", genre.name);
        return row;
    }

    @DeleteMapping("/admin/genres/{genreId}")
    @Transactional
    public ResponseEntity<?> deleteGenre(@PathVariable Long genreId) {
        Genre genre = genreRepository.findById(genreId).orElseThrow(() -> new IllegalArgumentException("标签不存在"));
        boolean referenced = animeRepository.findAll().stream()
                .anyMatch(anime -> anime.genres != null && anime.genres.stream().anyMatch(item -> item.id.equals(genreId)));
        if (referenced) return ResponseEntity.badRequest().body(Map.of("message", "该标签仍被作品引用，不能删除"));
        genreRepository.delete(genre);
        return ResponseEntity.ok(Map.of("message", "标签已删除"));
    }

    private AuthResponse issueToken(User user, TokenScope scope) {
        String rawToken = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
        AuthToken token = new AuthToken();
        token.user = user;
        token.scope = scope;
        token.tokenHash = PasswordUtil.hashToken(rawToken);
        token.expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);
        authTokenRepository.save(token);
        return new AuthResponse(rawToken, user.id, user.username, user.nickname, user.role.name(), scope.name(), token.expiresAt.toString());
    }

    private Map<String, Object> userView(User user) {
        Map<String, Object> result = new HashMap<>();
        result.put("userId", user.id);
        result.put("username", user.username);
        result.put("nickname", user.nickname);
        result.put("email", user.email);
        result.put("role", user.role.name());
        result.put("avatarUrl", user.avatarUrl);
        result.put("bio", user.bio);
        result.put("status", user.status == null ? UserStatus.ACTIVE.name() : user.status.name());
        result.put("banReason", user.banReason);
        boolean muted = user.mutedUntil != null && user.mutedUntil.isAfter(Instant.now());
        result.put("muted", muted);
        result.put("mutedUntil", muted ? user.mutedUntil.toString() : null);
        result.put("muteReason", muted ? user.muteReason : null);
        if (user.createdAt != null) result.put("createdAt", user.createdAt.toString());
        return result;
    }

    private User currentUser(HttpServletRequest request) {
        Object user = request.getAttribute("currentUser");
        if (!(user instanceof User)) throw new IllegalArgumentException("请先登录");
        return (User) user;
    }

    private User optionalUser(HttpServletRequest request) {
        Object current = request.getAttribute("currentUser");
        if (current instanceof User) return (User) current;
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) return null;
        String hash = PasswordUtil.hashToken(header.substring(7).trim());
        AuthToken token = authTokenRepository.findByTokenHash(hash).orElse(null);
        if (token == null || token.expiresAt.isBefore(Instant.now())) return null;
        return token.user;
    }

    private <T, R> Map<String, Object> paginate(List<T> source, int offset, int limit, java.util.function.Function<T, R> mapper) {
        int start = Math.max(0, offset);
        int size = Math.max(1, Math.min(limit, 100));
        long total = source.size();
        boolean hasMore = start + size < total;
        int end = (int) Math.min(start + size, total);
        List<R> items = start >= total ? new ArrayList<>()
                : source.subList(start, end).stream().map(mapper).collect(Collectors.toList());
        Map<String, Object> result = new HashMap<>();
        result.put("items", items);
        result.put("total", total);
        result.put("offset", start);
        result.put("hasMore", hasMore);
        return result;
    }

    private Anime findAnime(Long animeId) {
        return animeRepository.findById(animeId).orElseThrow(() -> new IllegalArgumentException("番剧不存在"));
    }

    private void recalculateScore(Anime anime) {
        long count = ratingRepository.countByAnimeId(anime.id);
        double average = ratingRepository.averageScore(anime.id);
        anime.scoreCount = (int) count;
        anime.score = BigDecimal.valueOf(count == 0 ? 0 : roundScore(average));
    }

    private RatingSummary ratingSummary(Long animeId, User user) {
        int[] distribution = new int[10];
        for (Object[] row : ratingRepository.distribution(animeId)) {
            int score = ((Number) row[0]).intValue();
            if (score >= 1 && score <= 10) distribution[score - 1] = ((Number) row[1]).intValue();
        }
        Integer myRating = null;
        if (user != null) {
            myRating = ratingRepository.findByUserIdAndAnimeId(user.id, animeId).map(item -> item.score).orElse(null);
        }
        long count = ratingRepository.countByAnimeId(animeId);
        double average = ratingRepository.averageScore(animeId);
        return new RatingSummary(count == 0 ? 0 : roundScore(average), (int) count, distribution, myRating);
    }

    private void applyAnimeRequest(Anime anime, AnimeRequest request) {
        anime.title = request.title.trim();
        anime.originalTitle = trimToNull(request.originalTitle);
        anime.summary = trimToNull(request.summary);
        anime.coverUrl = trimToNull(request.coverUrl);
        anime.pvUrl = trimToNull(request.pvUrl);
        anime.season = trimToNull(request.season);
        try {
            anime.mediaType = MediaType.valueOf(request.mediaType.trim().toUpperCase());
            anime.status = AnimeStatus.valueOf(request.status.trim().toUpperCase());
        } catch (Exception exception) {
            throw new IllegalArgumentException("作品类型或播出状态不合法");
        }
    }

    private Set<Genre> resolveGenres(List<String> names) {
        Set<Genre> result = new LinkedHashSet<>();
        if (names == null) return result;
        for (String name : names) {
            if (name == null || name.trim().isEmpty()) continue;
            String normalized = name.trim();
            Genre genre = genreRepository.findByName(normalized).orElseGet(() -> {
                Genre created = new Genre();
                created.name = normalized;
                return genreRepository.save(created);
            });
            result.add(genre);
        }
        return result;
    }

    private AnimeResponse toAnimeResponse(Anime item) {
        List<String> genres = item.genres == null ? List.of()
                : item.genres.stream().map(genre -> genre.name).collect(Collectors.toList());
        return new AnimeResponse(item.id, item.title, item.originalTitle, item.summary, item.coverUrl, item.pvUrl,
                item.season, item.mediaType.name(), item.status.name(), item.score.doubleValue(), item.scoreCount,
                item.createdAt == null ? null : item.createdAt.toString(), genres);
    }

    private WatchlistResponse toWatchlistResponse(Watchlist item) {
        return new WatchlistResponse(item.anime.id, item.anime.title, item.anime.coverUrl, item.anime.score.doubleValue(),
                item.status.name(), item.updatedAt == null ? null : item.updatedAt.toString());
    }

    private CommentResponse toCommentResponse(Comment item, User viewer) {
        Hibernate.initialize(item.user);
        Hibernate.initialize(item.anime);
        String nickname = item.user.nickname == null || item.user.nickname.isEmpty() ? item.user.username : item.user.nickname;
        boolean liked = viewer != null && commentLikeRepository.findByUserIdAndCommentId(viewer.id, item.id).isPresent();
        return new CommentResponse(String.valueOf(item.id), item.user.username, nickname, item.user.id, item.anime.id,
                item.anime.title, item.content, item.likes, liked, item.createdAt == null ? null : item.createdAt.toString());
    }

    private ReviewResponse toReviewResponse(Review item, User viewer) {
        Hibernate.initialize(item.user);
        Hibernate.initialize(item.anime);
        Hibernate.initialize(item.anime.genres);
        boolean liked = viewer != null && reviewLikeRepository.findByUserIdAndReviewId(viewer.id, item.id).isPresent();
        List<String> genres = item.anime.genres == null ? List.of()
                : item.anime.genres.stream().map(genre -> genre.name).collect(Collectors.toList());
        int readMinutes = Math.max(1, (item.content.length() + 250) / 300);
        return new ReviewResponse(item.id, item.title, item.content, safeScore(item), safeLikes(item), liked,
                item.createdAt == null ? null : item.createdAt.toString(), item.user.id, item.user.username,
                nicknameOf(item.user), item.anime.id, item.anime.title, item.anime.coverUrl, genres, readMinutes);
    }

    private Map<String, Object> toCommunityItemMap(CommunityItem item, User viewer) {
        if (item.user != null) Hibernate.initialize(item.user);
        int realMembers = communityItemMemberRepository.countByItemId(item.id);
        int realPosts = topicPostRepository.countByItemId(item.id);
        boolean joined = viewer != null && communityItemMemberRepository.findByUserIdAndItemId(viewer.id, item.id).isPresent();
        Map<String, Object> row = new HashMap<>();
        row.put("id", item.id);
        row.put("kind", item.kind.name());
        row.put("title", item.title);
        row.put("name", item.title);
        row.put("description", item.description);
        row.put("tag", item.tag);
        row.put("color", allowedColor(item.color));
        row.put("baseCount", safeCount(item.baseCount));
        row.put("memberCount", safeCount(item.baseCount) + realMembers);
        row.put("participantCount", safeCount(item.baseCount) + realPosts);
        row.put("postCount", safeCount(item.baseCount) + realPosts);
        row.put("attendeeCount", safeCount(item.baseCount) + realMembers);
        row.put("joined", joined);
        row.put("signedUp", joined);
        row.put("author", nicknameOf(item.user));
        row.put("createdAt", item.createdAt == null ? null : item.createdAt.toString());
        return row;
    }

    private Map<String, Object> toTopicPostMap(TopicPost post) {
        Hibernate.initialize(post.user);
        Map<String, Object> row = new HashMap<>();
        row.put("id", post.id);
        row.put("author", nicknameOf(post.user));
        row.put("content", post.content);
        row.put("createdAt", post.createdAt == null ? null : post.createdAt.toString());
        return row;
    }

    private Map<String, Object> toAdminTopicPostMap(TopicPost post) {
        Map<String, Object> row = toTopicPostMap(post);
        row.put("itemId", post.item == null ? null : post.item.id);
        row.put("topicTitle", post.item == null ? null : post.item.title);
        return row;
    }

    private List<Map<String, Object>> reviewWriters() {
        Map<Long, List<Review>> byUser = reviewRepository.findAll().stream()
                .collect(Collectors.groupingBy(item -> item.user.id));
        return byUser.entrySet().stream().map(entry -> {
            Review first = entry.getValue().get(0);
            Map<String, Object> row = new HashMap<>();
            row.put("nickname", nicknameOf(first.user));
            row.put("count", entry.getValue().size());
            row.put("likes", entry.getValue().stream().mapToInt(this::safeLikes).sum());
            return row;
        }).sorted((left, right) -> {
            int byLikes = Integer.compare((Integer) right.get("likes"), (Integer) left.get("likes"));
            return byLikes != 0 ? byLikes : Integer.compare((Integer) right.get("count"), (Integer) left.get("count"));
        }).limit(5).collect(Collectors.toList());
    }

    private List<Map<String, Object>> trendingTags(List<CommunityItem> topics, List<CommunityItem> groups) {
        Map<String, Integer> counts = new HashMap<>();
        for (CommunityItem item : topics) addTags(counts, item.tag);
        for (CommunityItem item : groups) addTags(counts, item.tag);
        return counts.entrySet().stream()
                .sorted((left, right) -> Integer.compare(right.getValue(), left.getValue()))
                .limit(6).map(entry -> {
                    Map<String, Object> row = new HashMap<>();
                    row.put("name", entry.getKey());
                    row.put("count", entry.getValue());
                    return row;
                }).collect(Collectors.toList());
    }

    private void addTags(Map<String, Integer> counts, String tag) {
        if (tag == null || tag.trim().isEmpty()) return;
        for (String part : tag.split("[/、,，]")) {
            String value = part.trim();
            if (!value.isEmpty()) counts.merge(value, 1, Integer::sum);
        }
    }

    private String allowedColor(String value) {
        if (value == null) return "pink";
        String color = value.trim().toLowerCase();
        return Set.of("pink", "blue", "black").contains(color) ? color : "pink";
    }

    private String nicknameOf(User user) {
        if (user == null) return "放映室";
        return user.nickname == null || user.nickname.isEmpty() ? user.username : user.nickname;
    }

    private int safeCount(Integer value) {
        return value == null ? 0 : value;
    }

    private int safeScore(Review item) {
        return item.score == null ? 0 : item.score;
    }

    private int safeLikes(Review item) {
        return item.likes == null ? 0 : item.likes;
    }

    private int compareCreated(Review left, Review right) {
        Instant a = left.createdAt == null ? Instant.EPOCH : left.createdAt;
        Instant b = right.createdAt == null ? Instant.EPOCH : right.createdAt;
        return a.compareTo(b);
    }

    private boolean matchesReview(Review item, String query) {
        if (query.isEmpty()) return true;
        String haystack = (item.title + " " + item.content + " " + item.anime.title + " "
                + nicknameOf(item.user) + " " + item.user.username).toLowerCase();
        return haystack.contains(query);
    }

    private double roundScore(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private String trimToNull(String value) {
        if (value == null || value.trim().isEmpty()) return null;
        return value.trim();
    }

    public static class LoginRequest {
        @NotBlank public String username;
        @NotBlank public String password;
    }

    public static class RegisterRequest {
        @NotBlank public String username;
        @NotBlank @Email public String email;
        @NotBlank public String password;
    }

    public static class RatingRequest {
        @NotNull @Min(1) @Max(10) public Integer score;
    }

    public static class CommentRequest {
        @NotBlank public String content;
    }

    public static class ReviewRequest {
        @NotNull public Long animeId;
        @NotBlank public String title;
        @NotBlank public String content;
        @NotNull @Min(1) @Max(10) public Integer score;
    }

    public static class TopicRequest {
        @NotBlank public String title;
        public String description;
        public String color;
    }

    public static class TopicPostRequest {
        @NotBlank public String content;
    }

    public static class WatchlistRequest {
        @NotBlank public String status;
    }

    public static class GenreRequest {
        @NotNull public List<String> genres;
    }

    public static class GenreNameRequest {
        @NotBlank public String name;
    }

    public static class ModerationRequest {
        public String reason;
        public Long hours;
    }

    public static class AnimeRequest {
        @NotBlank public String title;
        public String originalTitle;
        public String summary;
        public String coverUrl;
        public String pvUrl;
        public String season;
        @NotBlank public String mediaType;
        @NotBlank public String status;
        public List<String> genres;
    }

    public static class AuthResponse {
        public final String token;
        public final Long userId;
        public final String username;
        public final String nickname;
        public final String role;
        public final String scope;
        public final String expiresAt;

        public AuthResponse(String token, Long userId, String username, String nickname, String role, String scope, String expiresAt) {
            this.token = token;
            this.userId = userId;
            this.username = username;
            this.nickname = nickname;
            this.role = role;
            this.scope = scope;
            this.expiresAt = expiresAt;
        }
    }

    public static class RatingSummary {
        public final double score;
        public final int count;
        public final int[] distribution;
        public final Integer myRating;

        public RatingSummary(double score, int count, int[] distribution, Integer myRating) {
            this.score = score;
            this.count = count;
            this.distribution = distribution;
            this.myRating = myRating;
        }
    }

    public static class AnimeResponse {
        public final Long id;
        public final String title;
        public final String originalTitle;
        public final String summary;
        public final String coverUrl;
        public final String pvUrl;
        public final String season;
        public final String mediaType;
        public final String status;
        public final double score;
        public final int scoreCount;
        public final String createdAt;
        public final List<String> genres;

        public AnimeResponse(Long id, String title, String originalTitle, String summary, String coverUrl, String pvUrl,
                             String season, String mediaType, String status, double score, int scoreCount,
                             String createdAt, List<String> genres) {
            this.id = id;
            this.title = title;
            this.originalTitle = originalTitle;
            this.summary = summary;
            this.coverUrl = coverUrl;
            this.pvUrl = pvUrl;
            this.season = season;
            this.mediaType = mediaType;
            this.status = status;
            this.score = score;
            this.scoreCount = scoreCount;
            this.createdAt = createdAt;
            this.genres = genres;
        }
    }

    public static class CommentResponse {
        public final String id;
        public final String username;
        public final String nickname;
        public final Long userId;
        public final Long animeId;
        public final String animeTitle;
        public final String content;
        public final int likes;
        public final boolean liked;
        public final String createdAt;

        public CommentResponse(String id, String username, String nickname, Long userId, Long animeId, String animeTitle,
                               String content, int likes, boolean liked, String createdAt) {
            this.id = id;
            this.username = username;
            this.nickname = nickname;
            this.userId = userId;
            this.animeId = animeId;
            this.animeTitle = animeTitle;
            this.content = content;
            this.likes = likes;
            this.liked = liked;
            this.createdAt = createdAt;
        }
    }

    public static class ReviewResponse {
        public final Long id;
        public final String title;
        public final String content;
        public final int score;
        public final int likes;
        public final boolean liked;
        public final String createdAt;
        public final Long userId;
        public final String username;
        public final String nickname;
        public final Long animeId;
        public final String animeTitle;
        public final String animeCover;
        public final List<String> genres;
        public final int readMinutes;

        public ReviewResponse(Long id, String title, String content, int score, int likes, boolean liked, String createdAt,
                              Long userId, String username, String nickname, Long animeId, String animeTitle,
                              String animeCover, List<String> genres, int readMinutes) {
            this.id = id;
            this.title = title;
            this.content = content;
            this.score = score;
            this.likes = likes;
            this.liked = liked;
            this.createdAt = createdAt;
            this.userId = userId;
            this.username = username;
            this.nickname = nickname;
            this.animeId = animeId;
            this.animeTitle = animeTitle;
            this.animeCover = animeCover;
            this.genres = genres;
            this.readMinutes = readMinutes;
        }
    }

    public static class WatchlistResponse {
        public final Long animeId;
        public final String title;
        public final String coverUrl;
        public final double score;
        public final String status;
        public final String updatedAt;

        public WatchlistResponse(Long animeId, String title, String coverUrl, double score, String status, String updatedAt) {
            this.animeId = animeId;
            this.title = title;
            this.coverUrl = coverUrl;
            this.score = score;
            this.status = status;
            this.updatedAt = updatedAt;
        }
    }
}
