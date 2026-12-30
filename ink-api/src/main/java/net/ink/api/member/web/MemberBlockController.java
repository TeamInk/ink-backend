package net.ink.api.member.web;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.ink.api.core.annotation.CurrentUser;
import net.ink.api.core.dto.ApiResult;
import net.ink.api.member.component.MemberBlockMapper;
import net.ink.api.member.dto.MemberBlockDto;
import net.ink.core.member.entity.Member;
import net.ink.core.member.service.MemberBlockService;
import springfox.documentation.annotations.ApiIgnore;

@Api(value = "회원 차단 엔드포인트", tags = "회원 차단 엔드포인트")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/member/block")
public class MemberBlockController {
    private final MemberBlockService memberBlockService;
    private final MemberBlockMapper memberBlockMapper;

    @ApiOperation(value = "차단한 회원 목록 가져오기", notes = "내가 차단한 회원 목록을 최근 차단 순으로 가져옵니다.")
    @GetMapping("")
    public ResponseEntity<ApiResult<List<MemberBlockDto>>> getBlockList(@CurrentUser Member member) {
        return ResponseEntity.ok(ApiResult.ok(
                memberBlockService.getBlockList(member).stream()
                        .map(memberBlockMapper::toDto)
                        .collect(Collectors.toList())
        ));
    }

    @ApiOperation(value = "회원 차단하기", notes = "회원을 차단합니다. 이미 차단한 회원이어도 성공으로 응답합니다.")
    @PostMapping("/{targetId}")
    public ResponseEntity<ApiResult<MemberBlockDto>> block(@CurrentUser Member member, @PathVariable Long targetId) {
        return ResponseEntity.ok(ApiResult.ok(
                memberBlockMapper.toDto(memberBlockService.block(member, targetId))
        ));
    }

    @ApiOperation(value = "회원 차단 해제하기", notes = "회원 차단을 해제합니다. 차단하지 않은 회원이어도 성공으로 응답합니다.")
    @DeleteMapping("/{targetId}")
    public ResponseEntity<ApiResult<DeletedDto>> unblock(@CurrentUser Member member, @PathVariable Long targetId) {
        memberBlockService.unblock(member, targetId);

        return ResponseEntity.ok(ApiResult.ok(new DeletedDto(true)));
    }

    @ApiIgnore
    @AllArgsConstructor
    @Getter
    public static class DeletedDto {
        private final boolean deleted;
    }
}
