package com.iot.project.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

// ADR 0002 1단계: 코드에 둔 가상 사용자 + HTTP Basic + 역할 인가
// MEMBER: 조회·등록·OPEN 수정·분석 요청·검사결과·해결 승인 요청 / APPROVER: 전부 + 확정 지식 변경 + 기준 정보 관리 + 승인
// RESOLVED 수정(PUT)은 같은 경로가 OPEN 수정에도 쓰여 여기서 막지 못하므로 QualityCaseService에서 CurrentUser로 확인한다
@Configuration
public class SecurityConfig {

    public static final String MEMBER = "MEMBER";
    public static final String APPROVER = "APPROVER";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // 세션 쿠키 없이 매 요청 Authorization 헤더로 인증 → CSRF 대상이 아님
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(basic -> basic.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                // 401에 WWW-Authenticate를 붙이지 않아야 브라우저가 기본 로그인 창을 띄우지 않는다 (화면이 직접 로그인)
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> auth
                        // 확정 지식 변경 (MEMBER는 해결만 승인 요청으로)
                        .requestMatchers(HttpMethod.POST, "/api/quality-cases/*/resolve", "/api/quality-cases/*/reopen",
                                "/api/quality-cases/*/restore").hasRole(APPROVER)
                        .requestMatchers(HttpMethod.DELETE, "/api/quality-cases/*").hasRole(APPROVER)
                        // 승인 요청 처리
                        .requestMatchers(HttpMethod.POST, "/api/change-requests/*/approve", "/api/change-requests/*/reject")
                        .hasRole(APPROVER)
                        // 기준 정보(제품·공정·설비) 변경
                        .requestMatchers(HttpMethod.GET, "/api/products/**", "/api/processes/**", "/api/equipments/**")
                        .authenticated()
                        .requestMatchers("/api/products/**", "/api/processes/**", "/api/equipments/**").hasRole(APPROVER)
                        .anyRequest().authenticated());
        return http.build();
    }

    // 비밀번호는 환경변수 APP_USERS_PASSWORD로 바꿀 수 있다 (NFR-11). 출시용이 아니라 개발 기본값을 둔다
    @Bean
    UserDetailsService users(@Value("${app.users.password:1234}") String password) {
        PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        String encoded = encoder.encode(password);
        return new InMemoryUserDetailsManager(
                User.withUsername("member1").password(encoded).roles(MEMBER).build(),
                User.withUsername("member2").password(encoded).roles(MEMBER).build(),
                User.withUsername("approver1").password(encoded).roles(APPROVER).build());
    }
}
