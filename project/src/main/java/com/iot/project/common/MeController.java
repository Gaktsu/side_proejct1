package com.iot.project.common;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// 화면 로그인 확인용: 아이디·비밀번호가 맞으면 200과 역할, 틀리면 401 (SecurityConfig)
@RestController
public class MeController {

    public record Me(String username, String role) {
    }

    @GetMapping("/api/me")
    public Me me() {
        return new Me(CurrentUser.username(), CurrentUser.isApprover() ? SecurityConfig.APPROVER : SecurityConfig.MEMBER);
    }
}
