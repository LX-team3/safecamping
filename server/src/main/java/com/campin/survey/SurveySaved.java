package com.campin.survey;

import java.time.OffsetDateTime;

// 저장한 진단 (PUT 요청 본문 · GET 응답 공통). 요청에서는 savedAt 을 비워 보내고, 응답에서는 서버가 채운다
public record SurveySaved(SurveyAnswers answers, SurveyResult result, OffsetDateTime savedAt) {
}
