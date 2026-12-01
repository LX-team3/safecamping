package com.campin.survey;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.campin.common.ApiResponse;

import lombok.RequiredArgsConstructor;

// 1분 진단 결과 저장 API (화면의 "결과 저장" → 다른 기기에서도 내 유형이 보이게)
// 질문은 화면(client/src/utils/webSurvey.js)에 있어서 질문 API 는 없다 (예전 5문항 /api/survey/questions 는 2026-12-01 지움)
// /api/member/** 라서 SecurityConfig 가 로그인을 요구한다 → authentication 은 null 이 아니다
// 로그인 안 한 사람의 답은 브라우저 탭에만 둔다
@RestController  // 이 클래스의 메서드가 돌려준 값을 JSON 으로 응답한다
@RequiredArgsConstructor  // final 필드를 받는 생성자를 롬복이 만들어 준다 (스프링이 service 를 넣어 줌)
public class SurveyController {

    private final SurveyService service;

    // 저장한 적이 없으면 data: null
    @GetMapping("/api/member/survey")
    public ApiResponse<SurveySaved> get(Authentication authentication) {
        return ApiResponse.ok(service.get(authentication.getName()));
    }

    // 본문 { answers, result } → 저장한 값 { answers, result, savedAt }. 이미 있으면 덮어쓴다
    @PutMapping("/api/member/survey")
    public ApiResponse<SurveySaved> save(Authentication authentication, @RequestBody SurveySaved body) {
        return ApiResponse.ok(service.save(authentication.getName(), body));
    }
}
