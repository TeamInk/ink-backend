package net.ink.api.member.dto;

import java.time.LocalDateTime;

import io.swagger.annotations.ApiModel;
import io.swagger.annotations.ApiModelProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Builder
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@ApiModel(value="차단 회원 모델", description="내가 차단한 회원을 나타내는 읽기 전용 모델")
public class MemberBlockDto {
    @ApiModelProperty(value = "차단된 회원 고유 아이디", position = 0)
    private Long memberId;

    @ApiModelProperty(value = "차단된 회원 닉네임", position = 1)
    private String nickname;

    @ApiModelProperty(value = "차단된 회원 프로필 이미지 경로", position = 2)
    private String image;

    @ApiModelProperty(value = "차단한 날짜", position = 3)
    private LocalDateTime regDate;
}
