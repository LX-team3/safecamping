package com.campin.survey;

import java.util.List;

// "결과 저장"을 누른 때의 진단 결과 (화면이 webSurvey.js computeResult 로 계산해 보낸다)
// 저장해 두는 이유: 내 정보 "내 유형 보기"에 저장한 그대로 보여 주려고 (계산 규칙이 나중에 바뀌어도 내가 받은 유형은 그대로)
//   type     : 캐릭터 key (raccoon · squirrel · bear · turtle · ducks · frog)
//   nick     : 캐릭터 이름 (예: 불멍 너구리)
//   ax       : 가장 조심할 분야 (일산화탄소 · 화재 · 물·호우)
//   who      : 누구와 (예: 일행과 함께하는)      siteName : 방식 이름 (예: 불을 다루는 캠퍼)
//   weak     : 조심할 분야 상위 2개              rules    : 조심할 것 순서 (분야 이름)
//   keywords : 해시태그 (예: #성인 일행)
public record SurveyResult(
        String type,
        String nick,
        String ax,
        String who,
        String siteName,
        List<String> weak,
        List<String> rules,
        List<String> keywords
) {
}
