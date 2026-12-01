package com.campin.survey;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.campin.common.InvalidRequestException;
import com.campin.common.NotFoundException;
import com.campin.member.Member;
import com.campin.member.MemberMapper;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.json.JsonMapper;

// 1분 진단 결과 저장 · 읽기 (회원당 한 줄, survey_answer 테이블)
// 질문 · 유형 계산은 화면(client/src/utils/webSurvey.js)에 있다. 서버는 화면이 보낸 답 · 결과를 검사해 그대로 저장한다
// 화면에서 하는 검사(필수 답 · '혼자'는 단독 · 아이 나이)를 서버에서도 같은 규칙으로 한 번 더 한다
// 보기 값이 바뀌면 webSurvey.js 와 아래 목록을 같이 고친다
@Service
@RequiredArgsConstructor
public class SurveyService {

    // 보기 값 (webSurvey.js 의 PARTS · KID_OPTS 와 같게)
    static final Set<String> WHO = Set.of("solo", "group", "child", "senior");
    static final Set<String> KID = Set.of("baby", "kid", "teen");
    static final Set<String> SITE = Set.of("glamping", "auto", "carcamp");
    static final Set<String> SEASON = Set.of("spring", "summer", "fall", "winter");
    static final Set<String> EXP = Set.of("first", "few", "often");
    static final Set<String> CAR = Set.of("yes", "no");
    static final Set<String> QUIZ = Set.of("a", "b", "c");
    // 결과 값 (webSurvey.js 의 CHARACTERS key · AX)
    static final Set<String> TYPE = Set.of("raccoon", "squirrel", "bear", "turtle", "ducks", "frog");
    static final Set<String> AX = Set.of("일산화탄소", "화재", "물·호우");

    // jsonb 칸 ↔ 자바 객체 (Jackson 3)
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final SurveyMapper surveyMapper;
    private final MemberMapper memberMapper;

    // 저장한 적이 없으면 null
    public SurveySaved get(String loginId) {
        SurveyRow row = surveyMapper.findByMemberId(findMember(loginId).getId());
        if (row == null) {
            return null;
        }
        return new SurveySaved(JSON.readValue(row.getAnswers(), SurveyAnswers.class),
                JSON.readValue(row.getResult(), SurveyResult.class), row.getUpdatedAt());
    }

    // 다시 저장하면 덮어쓴다. 돌려주는 값은 저장한 뒤 다시 읽은 것 (저장 시각 포함)
    @Transactional
    public SurveySaved save(String loginId, SurveySaved body) {
        Member m = findMember(loginId);
        if (body == null || body.answers() == null || body.result() == null) {
            throw new InvalidRequestException("진단 답과 결과를 보내 주세요.");
        }
        checkAnswers(body.answers());
        checkResult(body.result());

        SurveyRow row = new SurveyRow();
        row.setMemberId(m.getId());
        row.setAnswers(JSON.writeValueAsString(body.answers()));
        row.setResult(JSON.writeValueAsString(body.result()));
        surveyMapper.upsert(row);
        return get(loginId);
    }

    static void checkAnswers(SurveyAnswers a) {
        List<String> who = a.who();
        if (who == null || who.isEmpty()) {
            throw new InvalidRequestException("'누구와 가세요?'에 답해 주세요.");
        }
        if (new HashSet<>(who).size() != who.size() || !allIn(who, WHO)) {
            throw new InvalidRequestException("'누구와 가세요?'의 답을 다시 확인해 주세요.");
        }
        if (who.contains("solo") && who.size() > 1) {
            throw new InvalidRequestException("'혼자'는 다른 답과 같이 고를 수 없습니다.");
        }
        // 아이를 골랐으면 나이대가 꼭 있어야 하고, 안 골랐으면 없어야 한다
        if (who.contains("child") ? !in(a.kid(), KID) : a.kid() != null) {
            throw new InvalidRequestException("아이 나이대를 다시 확인해 주세요.");
        }
        one("어디서 주무세요?", a.site(), SITE);
        one("언제 가세요?", a.season(), SEASON);
        one("캠핑 경험은요?", a.exp(), EXP);
        one("위급할 때 차로 이동할 수 있나요?", a.car(), CAR);
        one("텐트 안에서 난로를 켜고 잔다면?", a.q5(), QUIZ);
        one("화로에 불씨가 남았다면?", a.q6(), QUIZ);
        one("계곡물이 갑자기 불어나면?", a.q7(), QUIZ);
    }

    // 결과는 화면이 계산한 값이라 모양만 본다 (캐릭터 · 분야는 아는 값인지, 글자 · 목록은 너무 길지 않은지)
    static void checkResult(SurveyResult r) {
        if (!in(r.type(), TYPE) || !in(r.ax(), AX)
                || blankOrLong(r.nick()) || blankOrLong(r.who()) || blankOrLong(r.siteName())
                || !axList(r.weak()) || !axList(r.rules()) || !shortList(r.keywords())) {
            throw new InvalidRequestException("진단 결과를 다시 확인해 주세요.");
        }
    }

    private static void one(String title, String value, Set<String> allowed) {
        if (value == null) {
            throw new InvalidRequestException("'" + title + "'에 답해 주세요.");
        }
        if (!in(value, allowed)) {
            throw new InvalidRequestException("'" + title + "'의 답을 다시 확인해 주세요.");
        }
    }

    private static boolean blankOrLong(String s) {
        return s == null || s.isBlank() || s.length() > 30;
    }

    // 분야 목록: 1~3개, 아는 분야, 겹치지 않게
    private static boolean axList(List<String> list) {
        return list != null && !list.isEmpty() && list.size() <= AX.size()
                && allIn(list, AX) && new HashSet<>(list).size() == list.size();
    }

    // Set.of(...) 는 null 을 물어보면 예외를 던진다 → 빈 값은 "없는 보기"로 보고 400 으로 돌려보내게 먼저 거른다
    private static boolean in(String value, Set<String> allowed) {
        return value != null && allowed.contains(value);
    }

    private static boolean allIn(List<String> list, Set<String> allowed) {
        return list.stream().allMatch(v -> in(v, allowed));
    }

    // 해시태그: 최대 5개, 하나에 30자까지
    private static boolean shortList(List<String> list) {
        return list != null && list.size() <= 5 && list.stream().noneMatch(SurveyService::blankOrLong);
    }

    private Member findMember(String loginId) {
        Member m = memberMapper.findByLoginId(loginId);
        if (m == null) {
            throw new NotFoundException("회원 정보를 찾을 수 없습니다.");
        }
        return m;
    }
}
