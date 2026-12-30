package net.ink.core.member.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import net.ink.core.member.entity.MemberBlock;

public interface MemberBlockRepository extends JpaRepository<MemberBlock, Long> {
    /** 차단한 회원 목록 (최근 차단 순). 차단당한 회원 정보까지 한 번에 가져온다. */
    @Query("select mb from MemberBlock mb join fetch mb.target " +
            "where mb.blocker.memberId = :blockerId order by mb.regDate desc, mb.blockId desc")
    List<MemberBlock> findAllByBlockerId(@Param("blockerId") Long blockerId);

    @Query("select mb from MemberBlock mb " +
            "where mb.blocker.memberId = :blockerId and mb.target.memberId = :targetId")
    Optional<MemberBlock> findByBlockerIdAndTargetId(@Param("blockerId") Long blockerId, @Param("targetId") Long targetId);

    /** 차단한 회원 id 목록 */
    @Query("select mb.target.memberId from MemberBlock mb where mb.blocker.memberId = :blockerId")
    List<Long> findBlockedTargetIds(@Param("blockerId") Long blockerId);
}
