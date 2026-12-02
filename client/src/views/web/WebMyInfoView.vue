<script setup>
// 웹 내 정보: 내 계정 · 내 캠핑 유형(1분 진단 저장 결과) · 바로가기 메뉴 · 로그아웃
import { computed, onMounted, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import WebSubPage from '@/components/web/WebSubPage.vue'
import { useAuthStore } from '@/stores/auth'
import { useMyCampingStore } from '@/stores/myCamping'
import { useSurveyStore } from '@/stores/survey'
import { characterOf } from '@/utils/webSurvey'
import { DISASTER_PATH, METAVERSE_PATH } from '@/utils/webLinks'

const auth = useAuthStore()
const survey = useSurveyStore()
const myCamping = useMyCampingStore()
const router = useRouter()

// 서버에 저장한 진단 결과 ("결과 저장" 버튼, GET /api/member/survey). 다른 기기에서 저장한 것도 보인다
onMounted(() => survey.load(auth.isLoggedIn))
const saved = computed(() => survey.saved?.result ?? null)
const char = computed(() => (saved.value ? characterOf(saved.value.type) : null))
const imgFailed = ref(false) // 캐릭터 그림을 못 불러오면 이모지 글자로

// to 가 없으면 아직 웹 화면이 없는 항목
const GROUPS = [
  {
    title: '내 활동',
    rows: [
      { name: '내 캠핑', sub: '저장한 캠핑 일정 · 출발 준비', to: '/web/my-booking' },
      { name: '찜한 캠핑장', sub: '비교하고 한눈에 보기', to: '/web/saved' },
      { name: '내 캠핑 유형', sub: '1분 진단 · 다시 하기', to: '/web/survey' },
      { name: '모임방', sub: '일행과 일정 · 모일 곳 공유', to: '/web/family' },
      { name: '여행 취향', sub: '관광지 추천 순서 바꾸기', to: '/web/tour-preference' },
    ],
  },
  {
    title: '안전',
    rows: [
      { name: '알림', sub: '기상특보 · 재난문자', to: '/web/alerts' },
      { name: '메타버스 안전 탐험', sub: '3D 캠핑장에서 안전 퀴즈', to: METAVERSE_PATH },
      { name: '3D 재난 대피 지도', sub: '재난 위험 지역 보기', to: DISASTER_PATH },
    ],
  },
]

async function logout() {
  await auth.logout()
  survey.reset()
  myCamping.reset()
  router.push('/web')
}
</script>

<template>
  <WebSubPage eyebrow="내 정보" :title="auth.isLoggedIn ? `${auth.member.name}님` : '내 정보'" desc="내 계정과 캠핑 설정을 한곳에서 봅니다" narrow>
    <div v-if="!auth.isLoggedIn" class="card center">
      <p>로그인하면 내 정보와 진단 결과를 볼 수 있어요.</p>
      <div class="btns">
        <RouterLink to="/web/login" class="primary">로그인</RouterLink>
        <RouterLink to="/web/signup" class="ghost">회원가입</RouterLink>
      </div>
    </div>

    <template v-else>
      <section class="card acc">
        <div class="av" aria-hidden="true">{{ auth.member.name.slice(0, 1) }}</div>
        <div class="who">
          <b>{{ auth.member.name }}</b>
          <span>{{ auth.member.loginId }}</span>
        </div>
        <button type="button" class="out" @click="logout">로그아웃</button>
      </section>

      <section class="card type">
        <!-- 저장한 결과: 캐릭터 + 유형 이름 → "내 유형 보기"(저장한 결과 화면, 거기서 다시 진단) -->
        <template v-if="saved">
          <div class="tyrow">
            <span class="tyface" aria-hidden="true">
              <img v-if="char && !imgFailed" :src="char.img" alt="" width="72" height="72" @error="imgFailed = true" />
              <span v-else>{{ char?.emoji }}</span>
            </span>
            <span class="tytext">
              <span class="k">내 캠핑 유형</span>
              <b class="nick">{{ saved.nick }}</b>
              <span class="weak">{{ saved.who }} · {{ saved.siteName }}</span>
              <span class="weak">조심할 것: {{ saved.weak.join(' · ') }}</span>
            </span>
          </div>
          <div class="tybtns">
            <RouterLink to="/web/survey?view=result" class="redo">내 유형 보기</RouterLink>
            <RouterLink to="/web/survey" class="redo ghost">다시 진단하기</RouterLink>
          </div>
        </template>
        <!-- 진단은 했지만 저장 전: 결과 화면에서 "결과 저장"을 누르면 여기 남는다 -->
        <template v-else-if="survey.done">
          <span class="k">저장 전</span>
          <b class="title">진단 결과를 아직<br />저장하지 않았어요</b>
          <span class="weak">결과 화면에서 '결과 저장'을 누르면 다른 기기에서도 볼 수 있어요</span>
          <RouterLink to="/web/survey?view=result" class="redo">결과 보고 저장하기</RouterLink>
        </template>
        <!-- 진단 전: 앱 내 정보(MobileMyInfoView) 카드와 같은 내용 · 모양 (진한 초록 카드 + 번호 목록 + 흰 버튼) -->
        <template v-else>
          <span class="k">8문항 · 약 1분</span>
          <b class="title">아직 내 유형이 없어요<br />1분이면 맞춤으로 바뀌어요</b>
          <ol class="points">
            <li><b>1</b>내 캠핑 유형</li>
            <li><b>2</b>맞춤 안전 수칙</li>
            <li><b>3</b>맞춤 캠핑장 순서</li>
          </ol>
          <RouterLink to="/web/survey" class="redo">1분 진단 시작하기</RouterLink>
        </template>
      </section>
    </template>

    <section v-for="g in GROUPS" :key="g.title" class="card group">
      <h2>{{ g.title }}</h2>
      <ul>
        <li v-for="r in g.rows" :key="r.name">
          <RouterLink v-if="r.to" :to="r.to" class="row"><span class="n">{{ r.name }}<small>{{ r.sub }}</small></span><i class="arrow"></i></RouterLink>
          <a v-else-if="r.href" :href="r.href" class="row"><span class="n">{{ r.name }}<small>{{ r.sub }}</small></span><i class="arrow"></i></a>
          <div v-else class="row off"><span class="n">{{ r.name }}<small>{{ r.sub }}</small></span></div>
        </li>
      </ul>
    </section>
  </WebSubPage>
</template>

<style scoped>
.card {
  background: var(--web-bg);
  border: 1px solid var(--web-border-card);
  border-radius: 16px;
  padding: 26px 28px;
  margin-bottom: 16px;
}
.card.center {
  text-align: center;
  padding: 60px 26px;
}
.btns {
  display: flex;
  gap: 10px;
  justify-content: center;
}
.primary,
.ghost {
  height: 48px;
  padding: 0 30px;
  border-radius: 999px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
}
.primary {
  background: var(--web-green);
  color: var(--web-white);
}
.ghost {
  border: 1px solid var(--web-line-ghost);
}
.acc {
  display: flex;
  align-items: center;
  gap: 16px;
}
.av {
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: var(--web-green);
  color: var(--web-white);
  font-size: 22px;
  font-weight: 800;
  display: flex;
  align-items: center;
  justify-content: center;
}
.who {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.who b {
  font-size: 20px;
}
.who span {
  font-size: 14px;
  color: var(--web-text-sub);
}
.out {
  margin-left: auto;
  height: 40px;
  padding: 0 18px;
  border-radius: 999px;
  border: 1px solid var(--web-line-ghost);
  background: var(--web-bg);
  font-family: inherit;
  font-size: 14px;
  color: var(--web-terracotta);
  cursor: pointer;
}
/* 내 캠핑 유형 카드: 앱 내 정보 진단 카드와 같은 진한 초록 + 흰 글씨 + 흰 버튼 */
.type {
  background: var(--web-green);
  border-color: var(--web-green);
  color: var(--web-white);
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}
.k {
  font-size: 13px;
  font-weight: 700;
  letter-spacing: 0.04em;
  color: var(--web-text-light);
}
.nick {
  font-family: var(--web-font-serif);
  font-size: 24px;
  color: var(--web-white);
}
.title {
  font-size: 24px;
  font-weight: 900;
  line-height: 1.35;
  letter-spacing: -0.5px;
}
.points {
  margin: 10px 0 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 16px;
  font-weight: 700;
}
.points b {
  display: inline-block;
  width: 22px;
  font-size: 14px;
  color: var(--web-accent-light);
}
.weak {
  font-size: 14px;
  color: var(--web-text-light);
}
.redo {
  margin-top: 14px;
  height: 46px;
  padding: 0 26px;
  border-radius: 999px;
  background: var(--web-white);
  color: var(--web-green);
  font-size: 15px;
  font-weight: 800;
  display: inline-flex;
  align-items: center;
}
/* 저장한 유형: 캐릭터 그림 + 글 */
.tyrow {
  display: flex;
  align-items: center;
  gap: 18px;
}
.tyface {
  flex: 0 0 auto;
  width: 72px;
  height: 72px;
  font-size: 52px;
  line-height: 72px;
  text-align: center;
}
.tyface img {
  width: 72px;
  height: 72px;
  display: block;
}
.tytext {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.tybtns {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
/* 보조 버튼: 진한 초록 위 흰 테두리 */
.redo.ghost {
  background: none;
  border: 1.5px solid var(--web-white);
  color: var(--web-white);
}
.group {
  padding: 22px 28px 8px;
}
.group h2 {
  margin: 0 0 6px;
  font-size: 14px;
  font-weight: 700;
  color: var(--web-text-sub);
}
.group ul {
  margin: 0;
  padding: 0;
  list-style: none;
}
.row {
  padding: 16px 0;
  border-top: 1px solid var(--web-line-card);
  display: flex;
  align-items: center;
  justify-content: space-between;
  color: var(--web-text);
}
.group li:first-child .row {
  border-top: 0;
}
.n {
  font-size: 16px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.n small {
  font-size: 13px;
  color: var(--web-text-sub);
}
.row.off {
  color: var(--web-text-mute);
}
.arrow {
  width: 8px;
  height: 8px;
  border-top: 2px solid var(--web-arrow);
  border-right: 2px solid var(--web-arrow);
  transform: rotate(45deg);
}
</style>
