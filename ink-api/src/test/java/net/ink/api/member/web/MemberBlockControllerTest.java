package net.ink.api.member.web;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import javax.persistence.EntityManager;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import net.ink.api.annotation.WithMockInkUser;
import net.ink.api.web.AbstractControllerTest;

class MemberBlockControllerTest extends AbstractControllerTest {
    @Autowired
    private EntityManager entityManager;

    @Test
    @WithMockInkUser
    @DisplayName("차단한 회원이 없으면 빈 목록을 돌려준다")
    void 빈_차단_목록() throws Exception {
        mockMvc.perform(get("/api/member/block"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    @WithMockInkUser
    @DisplayName("차단하면 목록에 나오고, 해제하면 목록에서 빠진다")
    void 차단_후_목록_조회_후_해제() throws Exception {
        mockMvc.perform(post("/api/member/block/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.memberId").value(2))
                .andExpect(jsonPath("$.data.nickname").value("테스트유저2"));
        mockMvc.perform(post("/api/member/block/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.image").value("/reply/1621586761110.png"));

        mockMvc.perform(get("/api/member/block"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].memberId", containsInAnyOrder(2, 3)))
                .andExpect(jsonPath("$.data[*].nickname", containsInAnyOrder("테스트유저2", "테스트유저3")));

        mockMvc.perform(delete("/api/member/block/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));

        mockMvc.perform(get("/api/member/block"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].memberId").value(3));
    }

    @Test
    @WithMockInkUser
    @DisplayName("이미 차단한 회원을 다시 차단해도 한 번만 차단된다")
    void 중복_차단() throws Exception {
        mockMvc.perform(post("/api/member/block/2")).andExpect(status().isOk());
        mockMvc.perform(post("/api/member/block/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("테스트유저2"));

        mockMvc.perform(get("/api/member/block"))
                .andExpect(jsonPath("$.data", hasSize(1)));
    }

    @Test
    @WithMockInkUser
    @DisplayName("차단하지 않은 회원을 해제해도 성공한다")
    void 차단하지_않은_회원_해제() throws Exception {
        mockMvc.perform(delete("/api/member/block/2"))
                .andExpect(status().isOk());
    }

    @Test
    @WithMockInkUser
    @DisplayName("자기 자신은 차단할 수 없다")
    void 자기_자신_차단() throws Exception {
        mockMvc.perform(post("/api/member/block/1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockInkUser
    @DisplayName("없는 회원은 차단할 수 없다")
    void 없는_회원_차단() throws Exception {
        mockMvc.perform(post("/api/member/block/9999"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockInkUser
    @DisplayName("차단한 회원의 답변은 답변 목록에서 빠진다")
    void 차단한_회원의_답변_숨김() throws Exception {
        mockMvc.perform(get("/api/reply"))
                .andExpect(jsonPath("$.data[*].author.memberId", hasItem(3)));
        // 실제로는 요청마다 영속성 컨텍스트가 새로 만들어지므로, 앞 요청에서 읽은 엔티티를 비운다
        entityManager.clear();

        mockMvc.perform(post("/api/member/block/3")).andExpect(status().isOk());
        entityManager.clear();

        mockMvc.perform(get("/api/reply"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].author.memberId", not(hasItem(3))))
                .andExpect(jsonPath("$.data[*].author.memberId", hasItem(1)));
    }

    @Test
    @DisplayName("로그인하지 않으면 접근할 수 없다")
    void 비로그인() throws Exception {
        mockMvc.perform(get("/api/member/block"))
                .andExpect(status().isUnauthorized());
    }
}
