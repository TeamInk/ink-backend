package net.ink.api.member.component;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import net.ink.api.member.dto.MemberBlockDto;
import net.ink.core.member.entity.MemberBlock;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface MemberBlockMapper {
    @Mapping(target = "memberId", source = "target.memberId")
    @Mapping(target = "nickname", source = "target.nickname")
    @Mapping(target = "image", source = "target.image")
    MemberBlockDto toDto(MemberBlock memberBlock);
}
