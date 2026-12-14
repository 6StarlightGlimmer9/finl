package com.dimension.screenroom.domain;

import javax.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "users")
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;
    @Column(nullable = false, unique = true) public String username;
    @Column(nullable = false) public String nickname;
    @Column(nullable = false, unique = true) public String email;
    // 本地演示库使用明文密码；PasswordUtil.hash/matches 仅用于旧库兼容
    @Column(name = "password", nullable = false) public String password;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "enum('USER','ADMIN')")
    public Role role = Role.USER;
    @Column(name = "avatar_url") public String avatarUrl;
    public String bio;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "enum('ACTIVE','BANNED')")
    public UserStatus status = UserStatus.ACTIVE;
    @Column(name = "ban_reason") public String banReason;
    @Column(name = "muted_until") public Instant mutedUntil;
    @Column(name = "mute_reason") public String muteReason;
    @Column(name = "created_at", insertable = false, updatable = false) public Instant createdAt;
}
