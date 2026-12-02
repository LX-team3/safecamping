package com.campin.survey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.campin.common.InvalidRequestException;
import com.campin.member.Member;
import com.campin.member.MemberMapper;

// DB 없이 1분 진단 결과 저장 규칙만 확인한다 (회원 한 명 + 메모리 한 줄)
class SurveyServiceTest {

    private SurveyRow saved;
    private SurveyService service;

    @BeforeEach
    void setUp() {
        Member member = new Member();
        member.setId(1L);
        member.setLoginId("camper01");

        MemberMapper fakeMembers = new MemberMapper() {
            @Override public Member findByLoginId(String loginId) { return "camper01".equals(loginId) ? member : null; }
            @Override public boolean existsByLoginId(String loginId) { return false; }
            @Override public void insert(Member m) { }
        };
        // DB 처럼: 넣으면 저장 시각을 붙이고, 읽으면 그 줄을 돌려준다
        SurveyMapper fakeSurvey = new SurveyMapper() {
            @Override public SurveyRow findByMemberId(Long id) { return saved; }
            @Override public void upsert(SurveyRow row) { row.setUpdatedAt(OffsetDateTime.now()); saved = row; }
        };
        service = new SurveyService(fakeSurvey, fakeMembers);
    }

    private static SurveyAnswers answers(List<String> who, String kid) {
        return new SurveyAnswers(who, kid, "auto", "fall", "few", "yes", "b", "a", "b");
    }

    private static SurveyResult result(String type) {
        return new SurveyResult(type, "불멍 너구리", "화재", "일행과 함께하는", "불을 다루는 캠퍼",
                List.of("화재", "물·호우"), List.of("화재", "물·호우", "일산화탄소"), List.of("#성인 일행", "#오토캠핑", "#가을"));
    }

    private SurveySaved save(SurveyAnswers a, SurveyResult r) {
        return service.save("camper01", new SurveySaved(a, r, null));
    }

    @Test
    void 저장한_적이_없으면_null() {
        assertNull(service.get("camper01"));
    }

    @Test
    void 저장하면_답과_결과를_그대로_돌려준다() {
        SurveySaved got = save(answers(List.of("group"), null), result("raccoon"));
        assertEquals(List.of("group"), got.answers().who());
        assertEquals("fall", got.answers().season());
        assertEquals("raccoon", got.result().type());
        assertEquals(List.of("화재", "물·호우", "일산화탄소"), got.result().rules());
        assertEquals("#오토캠핑", got.result().keywords().get(1));
        assertEquals(got.savedAt(), service.get("camper01").savedAt());
    }

    @Test
    void 다시_저장하면_덮어쓴다() {
        save(answers(List.of("group"), null), result("raccoon"));
        save(answers(List.of("child", "senior"), "baby"), result("ducks"));
        SurveySaved got = service.get("camper01");
        assertEquals(List.of("child", "senior"), got.answers().who());
        assertEquals("baby", got.answers().kid());
        assertEquals("ducks", got.result().type());
    }

    @Test
    void 혼자는_다른_답과_같이_못_고른다() {
        assertThrows(InvalidRequestException.class, () -> save(answers(List.of("solo", "group"), null), result("raccoon")));
    }

    @Test
    void 아이를_고르면_나이대가_있어야_하고_안_고르면_없어야_한다() {
        assertThrows(InvalidRequestException.class, () -> save(answers(List.of("child"), null), result("raccoon")));
        assertThrows(InvalidRequestException.class, () -> save(answers(List.of("group"), "kid"), result("raccoon")));
    }

    @Test
    void 빠진_답이나_없는_보기는_400() {
        SurveyAnswers noSeason = new SurveyAnswers(List.of("group"), null, "auto", null, "few", "yes", "b", "a", "b");
        SurveyAnswers badQuiz = new SurveyAnswers(List.of("group"), null, "auto", "fall", "few", "yes", "d", "a", "b");
        assertThrows(InvalidRequestException.class, () -> save(noSeason, result("raccoon")));
        assertThrows(InvalidRequestException.class, () -> save(badQuiz, result("raccoon")));
        assertThrows(InvalidRequestException.class, () -> save(answers(List.of(), null), result("raccoon")));
        // 목록 안에 빈 값이 섞여도 500 이 아니라 400 (Set.of 는 null 을 물으면 예외라서)
        assertThrows(InvalidRequestException.class, () -> save(answers(java.util.Arrays.asList("group", null), null), result("raccoon")));
    }

    @Test
    void 모르는_캐릭터나_결과가_없으면_400() {
        assertThrows(InvalidRequestException.class, () -> save(answers(List.of("group"), null), result("tiger")));
        assertThrows(InvalidRequestException.class, () -> save(answers(List.of("group"), null), null));
    }
}
