package com.campin.survey;

import java.time.OffsetDateTime;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// survey_answer 테이블 한 줄. jsonb 두 칸은 글자(JSON) 그대로 주고받는다 (SurveyService 가 객체로 바꾼다)
@Getter
@Setter
@NoArgsConstructor  // MyBatis 가 빈 객체를 만든 뒤 값을 채운다
public class SurveyRow {
    private Long memberId;
    private String answers;
    private String result;
    private OffsetDateTime updatedAt;
}
