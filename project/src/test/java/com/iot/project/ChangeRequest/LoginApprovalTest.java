package com.iot.project.ChangeRequest;

import com.iot.project.QualityCase.ResolveTestData;
import com.iot.project.embedding.EmbeddingClient;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// ADR 0002: 로그인(HTTP Basic, 가상 사용자) · 역할별 인가 · 해결 승인 요청 · 이력의 changed_by
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LoginApprovalTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    // MockMvc 요청도 테스트 트랜잭션 안이라 JPA 변경을 flush해야 JDBC로 보인다
    @Autowired
    EntityManager entityManager;

    // resolve의 토큰 검사만 통과시키면 된다 (실제 모델 없음)
    @MockitoBean
    EmbeddingClient embeddingClient;

    private Long openId;

    private static final String RESOLVE_BODY = """
            {"rootCause": "용접 전류 저하", "correctiveAction": "전류 설정 복구", "resultSummary": "재발 없음"}""";

    @BeforeEach
    void setUp() {
        openId = ResolveTestData.insertOpenCase(jdbcTemplate);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private Map<String, Object> caseRow() {
        entityManager.flush();
        return jdbcTemplate.queryForMap("SELECT status, root_cause FROM quality_case WHERE id = ?", openId);
    }

    // ---- 로그인 ----

    @Test
    void 로그인_없으면_401이고_브라우저_로그인창을_띄우지_않는다() throws Exception {
        mockMvc.perform(get("/api/quality-cases"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("WWW-Authenticate"));
    }

    @Test
    void 가상_사용자로_로그인하면_역할을_알려주고_비밀번호가_틀리면_401() throws Exception {
        mockMvc.perform(get("/api/me").with(httpBasic("member1", "1234")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("member1"))
                .andExpect(jsonPath("$.role").value("MEMBER"));
        mockMvc.perform(get("/api/me").with(httpBasic("approver1", "1234")))
                .andExpect(jsonPath("$.role").value("APPROVER"));
        mockMvc.perform(get("/api/me").with(httpBasic("member1", "wrong")))
                .andExpect(status().isUnauthorized());
    }

    // ---- 역할별 인가 ----

    @Test
    @WithMockUser(username = "member1", roles = "MEMBER")
    void 팀원은_조회와_분석요청은_되지만_확정_지식_변경과_기준정보_변경은_403() throws Exception {
        mockMvc.perform(get("/api/quality-cases/{id}", openId)).andExpect(status().isOk());
        mockMvc.perform(json(post("/api/quality-cases/{id}/resolve", openId), RESOLVE_BODY)).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/quality-cases/{id}", openId)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/quality-cases/{id}/reopen", openId)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/quality-cases/{id}/restore", openId)).andExpect(status().isForbidden());
        mockMvc.perform(json(post("/api/products"), "{\"productCode\":\"TEST-P-X\",\"name\":\"x\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/products")).andExpect(status().isOk());
        assertThat(caseRow()).containsEntry("status", "OPEN");
    }

    @Test
    void 해결된_사례_수정은_팀원은_403_담당자는_되고_이력에_수정자가_남는다() throws Exception {
        Long resolvedId = openId;
        jdbcTemplate.update("UPDATE quality_case SET status = 'RESOLVED', root_cause = '용접 전류 저하', corrective_action = '전류 설정 복구', source_version = 1 WHERE id = ?", resolvedId);
        Map<String, Object> c = jdbcTemplate.queryForMap("SELECT product_id, process_id FROM quality_case WHERE id = ?", resolvedId);
        String body = """
                {"productId": %s, "processId": %s, "lotNo": "LOT-02", "title": "용접부 미세 균열", "problemDescription": "설명",
                 "defectType": "크랙", "productionQuantity": 100, "defectQuantity": 3, "occurredAt": "2026-11-01T09:00:00",
                 "rootCause": "용접 전류 저하", "correctiveAction": "전류 설정 복구"}""".formatted(c.get("product_id"), c.get("process_id"));

        mockMvc.perform(json(put("/api/quality-cases/{id}", resolvedId), body).with(user("member1").roles("MEMBER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(json(put("/api/quality-cases/{id}", resolvedId), body).with(user("approver1").roles("APPROVER")))
                .andExpect(status().isOk());

        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("SELECT changed_by FROM quality_case_revision WHERE quality_case_id = ?",
                String.class, resolvedId)).isEqualTo("approver1");
        mockMvc.perform(get("/api/quality-cases/{id}/revisions", resolvedId).with(user("member1").roles("MEMBER")))
                .andExpect(jsonPath("$[0].changedBy").value("approver1"));
    }

    // ---- 해결 승인 요청 ----

    private Long requestResolveAsMember() throws Exception {
        String res = mockMvc.perform(json(post("/api/quality-cases/{id}/resolve-requests", openId), RESOLVE_BODY)
                        .with(user("member1").roles("MEMBER")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.requestedBy").value("member1"))
                .andReturn().getResponse().getContentAsString();
        return Long.valueOf(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
    }

    @Test
    void 팀원이_해결을_요청하고_담당자가_승인하면_그때_RESOLVED() throws Exception {
        Long requestId = requestResolveAsMember();
        assertThat(caseRow()).containsEntry("status", "OPEN");

        // 대기 중 같은 사례 재요청 409, 팀원은 승인 불가
        mockMvc.perform(json(post("/api/quality-cases/{id}/resolve-requests", openId), RESOLVE_BODY)
                .with(user("member2").roles("MEMBER"))).andExpect(status().isConflict());
        mockMvc.perform(post("/api/change-requests/{id}/approve", requestId).with(user("member1").roles("MEMBER")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/change-requests/{id}/approve", requestId).with(user("approver1").roles("APPROVER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.decidedBy").value("approver1"));

        assertThat(caseRow()).containsEntry("status", "RESOLVED").containsEntry("root_cause", "용접 전류 저하");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM indexing_job WHERE quality_case_id = ?",
                Integer.class, openId)).isEqualTo(1);
        // 이미 처리된 요청은 다시 승인할 수 없다
        mockMvc.perform(post("/api/change-requests/{id}/approve", requestId).with(user("approver1").roles("APPROVER")))
                .andExpect(status().isConflict());
    }

    @Test
    void 담당자가_반려하면_사례는_그대로이고_사유가_남으며_다시_요청할_수_있다() throws Exception {
        Long requestId = requestResolveAsMember();

        mockMvc.perform(json(post("/api/change-requests/{id}/reject", requestId), "{\"reason\":\"원인 근거 부족\"}")
                        .with(user("approver1").roles("APPROVER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectReason").value("원인 근거 부족"));

        assertThat(caseRow()).containsEntry("status", "OPEN");
        mockMvc.perform(get("/api/change-requests").param("qualityCaseId", openId.toString())
                        .with(user("member1").roles("MEMBER")))
                .andExpect(jsonPath("$[0].status").value("REJECTED"));
        requestResolveAsMember();
    }

    @Test
    void 대기중인_요청이_있으면_담당자도_직접_해결할_수_없고_반려하면_된다() throws Exception {
        Long requestId = requestResolveAsMember();

        mockMvc.perform(json(post("/api/quality-cases/{id}/resolve", openId), RESOLVE_BODY)
                .with(user("approver1").roles("APPROVER"))).andExpect(status().isConflict());
        assertThat(caseRow()).containsEntry("status", "OPEN");

        mockMvc.perform(json(post("/api/change-requests/{id}/reject", requestId), "{\"reason\":\"직접 해결\"}")
                .with(user("approver1").roles("APPROVER"))).andExpect(status().isOk());
        mockMvc.perform(json(post("/api/quality-cases/{id}/resolve", openId), RESOLVE_BODY)
                .with(user("approver1").roles("APPROVER"))).andExpect(status().isOk());
        assertThat(caseRow()).containsEntry("status", "RESOLVED");
    }

    @Test
    void 삭제된_사례의_요청은_목록에서_숨긴다() throws Exception {
        requestResolveAsMember();
        jdbcTemplate.update("UPDATE quality_case SET deleted_at = NOW() WHERE id = ?", openId);

        mockMvc.perform(get("/api/change-requests").with(user("approver1").roles("APPROVER")))
                .andExpect(jsonPath("$[?(@.qualityCaseId == " + openId + ")]").isEmpty());
    }

    @Test
    @WithMockUser(username = "member1", roles = "MEMBER")
    void API_키가_없으면_테스트_사례_작성만_503() throws Exception {
        mockMvc.perform(post("/api/quality-cases/sample-draft")).andExpect(status().isServiceUnavailable());
    }
}
