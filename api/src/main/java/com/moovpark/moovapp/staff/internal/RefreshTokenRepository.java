package com.moovpark.moovapp.staff.internal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    boolean existsByFamilyIdAndRevokedAtIsNotNull(UUID familyId);

    /**
     * Đánh dấu token đã dùng, chỉ khi còn dùng được. Một câu UPDATE: hai request refresh cùng lúc với cùng
     * một token thì đúng một request thấy 1 dòng bị đổi (AGENTS.md, quy tắc 5).
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            update RefreshToken t set t.usedAt = :now
            where t.tokenHash = :hash and t.usedAt is null and t.revokedAt is null and t.expiresAt > :now""")
    int markUsed(@Param("hash") String hash, @Param("now") Instant now);

    @Modifying(clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :family and t.revokedAt is null")
    int revokeFamily(@Param("family") UUID familyId, @Param("now") Instant now);

    /** Đổi mật khẩu: mọi phiên đăng nhập cũ phải mất hiệu lực. */
    @Modifying(clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.staffUserId = :staff and t.revokedAt is null")
    int revokeAllOf(@Param("staff") UUID staffUserId, @Param("now") Instant now);
}
