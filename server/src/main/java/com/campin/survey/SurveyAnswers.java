package com.campin.survey;

import java.util.List;

// 1분 진단 8문항 답 (화면 client/src/utils/webSurvey.js 의 질문 그대로). 값 검사는 SurveyService
//   who    : 누구와 (여러 개) solo · group · child · senior   ('혼자'는 다른 것과 같이 못 고름)
//   kid    : 아이 나이 (아이를 골랐을 때만) baby · kid · teen
//   site   : 어디서 자나 glamping · auto · carcamp
//   season : 언제 spring · summer · fall · winter
//   exp    : 경험 first · few · often
//   car    : 위급할 때 차로 이동 yes · no
//   q5 · q6 · q7 : 상황 퀴즈 (일산화탄소 · 화재 · 물·호우) a · b · c
public record SurveyAnswers(
        List<String> who,
        String kid,
        String site,
        String season,
        String exp,
        String car,
        String q5,
        String q6,
        String q7
) {
}
