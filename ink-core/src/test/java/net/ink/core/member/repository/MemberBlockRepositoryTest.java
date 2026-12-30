package net.ink.core.member.repository;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import com.github.springtestdbunit.annotation.DatabaseSetup;

import net.ink.core.annotation.InkDataTest;
import net.ink.core.member.entity.Member;
import net.ink.core.member.entity.MemberBlock;

@InkDataTest
@DatabaseSetup({
        "classpath:dbunit/entity/member.xml",
        "classpath:dbunit/entity/member_block.xml"})
public class MemberBlockRepositoryTest {

    @Autowired
    MemberBlockRepository memberBlockRepository;

    @Test
    public void 차단_목록은_최근_차단_순으로_조회된다() {
        List<MemberBlock> blocks = memberBlockRepository.findAllByBlockerId(1L);

        assertEquals(Arrays.asList(3L, 2L),
                blocks.stream().map(block -> block.getTarget().getMemberId()).collect(Collectors.toList()));
        assertEquals("Test3", blocks.get(0).getTarget().getNickname());
    }

    @Test
    public void 차단한_회원_아이디_목록_조회_테스트() {
        assertEquals(new HashSet<>(Arrays.asList(2L, 3L)), new HashSet<>(memberBlockRepository.findBlockedTargetIds(1L)));
        assertTrue(memberBlockRepository.findBlockedTargetIds(3L).isEmpty());
    }

    @Test
    public void 차단_단건_조회_테스트() {
        assertTrue(memberBlockRepository.findByBlockerIdAndTargetId(1L, 2L).isPresent());
        assertFalse(memberBlockRepository.findByBlockerIdAndTargetId(2L, 3L).isPresent());
    }

    @Test
    public void 같은_회원을_중복_차단할_수_없다() {
        MemberBlock duplicated = MemberBlock.builder()
                .blocker(Member.builder().memberId(1L).build())
                .target(Member.builder().memberId(2L).build())
                .build();

        assertThrows(DataIntegrityViolationException.class, () -> memberBlockRepository.saveAndFlush(duplicated));
    }
}
