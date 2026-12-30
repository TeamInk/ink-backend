package net.ink.core.member.service;

import static net.ink.core.core.message.ErrorMessage.*;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;
import net.ink.core.core.exception.BadRequestException;
import net.ink.core.core.exception.ResourceNotFoundException;
import net.ink.core.member.entity.Member;
import net.ink.core.member.entity.MemberBlock;
import net.ink.core.member.repository.MemberBlockRepository;
import net.ink.core.member.repository.MemberRepository;

@Service
@RequiredArgsConstructor
public class MemberBlockService {
    private final MemberBlockRepository memberBlockRepository;
    private final MemberRepository memberRepository;

    @Transactional(readOnly = true)
    public List<MemberBlock> getBlockList(Member blocker) {
        return memberBlockRepository.findAllByBlockerId(blocker.getMemberId());
    }

    /** 이미 차단한 회원이면 기존 차단을 그대로 돌려준다. */
    @Transactional
    public MemberBlock block(Member blocker, Long targetId) {
        if (blocker.getMemberId().equals(targetId)) {
            throw new BadRequestException(CANNOT_BLOCK_SELF);
        }

        Member target = memberRepository.findById(targetId)
                .orElseThrow(() -> new ResourceNotFoundException(NOT_EXIST_MEMBER));

        return memberBlockRepository.findByBlockerIdAndTargetId(blocker.getMemberId(), targetId)
                .orElseGet(() -> memberBlockRepository.save(
                        MemberBlock.builder().blocker(blocker).target(target).build()));
    }

    /** 차단하지 않은 회원이면 아무 일도 하지 않는다. */
    @Transactional
    public void unblock(Member blocker, Long targetId) {
        memberBlockRepository.findByBlockerIdAndTargetId(blocker.getMemberId(), targetId)
                .ifPresent(memberBlockRepository::delete);
    }
}
