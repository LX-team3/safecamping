package com.campin.survey;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

// survey_answer 테이블 SQL. 테이블 정의는 db/schema.sql (2026-12-01 schema_07.sql 로 jsonb 두 칸이 됨)
// jsonb 는 글자로 넣고(CAST … AS jsonb) 글자로 꺼낸다(::text) → 따로 TypeHandler 가 필요 없다
@Mapper
public interface SurveyMapper {

    @Select("""
            SELECT member_id AS memberId, answers::text AS answers, result::text AS result, updated_at AS updatedAt
              FROM survey_answer
             WHERE member_id = #{memberId}
            """)
    SurveyRow findByMemberId(@Param("memberId") Long memberId);

    // 회원당 한 줄: 처음이면 넣고, 이미 있으면(다시 저장) 덮어쓴다 (ON CONFLICT … DO UPDATE)
    @Insert("""
            INSERT INTO survey_answer (member_id, answers, result)
            VALUES (#{memberId}, CAST(#{answers} AS jsonb), CAST(#{result} AS jsonb))
            ON CONFLICT (member_id) DO UPDATE
               SET answers = EXCLUDED.answers, result = EXCLUDED.result, updated_at = now()
            """)
    void upsert(SurveyRow row);
}
