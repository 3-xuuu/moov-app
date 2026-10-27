package com.moovpark.moovapp.staff.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Refresh token xoay vòng. Mỗi lần dùng sinh token mới cùng family; token cũ không dùng lại được.
 * Token đã dùng mà bị đưa lại sau thời gian ân hạn nghĩa là có bản sao bị lộ: thu hồi cả family.
 */
@Service
class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);

    /**
     * Hai tab cùng refresh một lúc là chuyện bình thường (cookie dùng chung): tab thua nhận 401 nhưng
     * không bị coi là trộm. Quá ngưỡng này mới tính là dùng lại token cũ.
     */
    private static final Duration REUSE_GRACE = Duration.ofSeconds(10);

    private final SecureRandom random = new SecureRandom();
    private final RefreshTokenRepository repository;
    private final StaffAuthProperties properties;

    RefreshTokenService(RefreshTokenRepository repository, StaffAuthProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    record Issued(String rawToken, UUID familyId) {
    }

    record Rotated(UUID staffUserId, String rawToken) {
    }

    /** Phiên mới (đăng nhập): family mới. */
    @Transactional
    Issued issueNewFamily(UUID staffUserId) {
        return issue(staffUserId, UUID.randomUUID());
    }

    /** Đổi token cũ lấy token mới. Rỗng nếu token sai, hết hạn, đã thu hồi hoặc đã dùng. */
    @Transactional
    Optional<Rotated> rotate(String rawToken) {
        String hash = hash(rawToken);
        Instant now = Instant.now();
        if (repository.markUsed(hash, now) == 1) {
            RefreshToken used = repository.findByTokenHash(hash).orElseThrow();
            Issued next = issue(used.getStaffUserId(), used.getFamilyId());
            return Optional.of(new Rotated(used.getStaffUserId(), next.rawToken()));
        }
        repository.findByTokenHash(hash).ifPresent(old -> {
            boolean reused = old.getUsedAt() != null
                    && old.getRevokedAt() == null
                    && old.getUsedAt().isBefore(now.minus(REUSE_GRACE));
            if (reused) {
                // Không ghi token hay email vào log.
                log.warn("Refresh token đã dùng bị đưa lại, thu hồi family {}", old.getFamilyId());
                repository.revokeFamily(old.getFamilyId(), now);
            }
        });
        return Optional.empty();
    }

    /** Đăng xuất: thu hồi cả family của token này. Token lạ thì bỏ qua. */
    @Transactional
    void revokeFamilyOf(String rawToken) {
        repository.findByTokenHash(hash(rawToken))
                .ifPresent(token -> repository.revokeFamily(token.getFamilyId(), Instant.now()));
    }

    private Issued issue(UUID staffUserId, UUID familyId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        repository.save(new RefreshToken(staffUserId, familyId, hash(raw), Instant.now().plus(properties.refreshTtl())));
        return new Issued(raw, familyId);
    }

    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
