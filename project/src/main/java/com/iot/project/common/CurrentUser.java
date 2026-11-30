package com.iot.project.common;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

// 현재 요청의 로그인 사용자. HTTP 요청은 SecurityConfig가 항상 인증을 요구하므로,
// 인증이 없다는 것은 처리기 스레드 같은 내부 호출이라는 뜻 → 이름은 null, 역할 검사는 통과시킨다
public final class CurrentUser {

    private CurrentUser() {
    }

    public static String username() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : auth.getName();
    }

    public static boolean isApprover() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + SecurityConfig.APPROVER));
    }

    // 로그인한 팀원(MEMBER)이면 403. 내부 호출(인증 없음)은 통과
    public static void requireApprover(String action) {
        if (SecurityContextHolder.getContext().getAuthentication() != null && !isApprover()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, action + "은(는) 최종 담당자(APPROVER)만 할 수 있습니다.");
        }
    }
}
