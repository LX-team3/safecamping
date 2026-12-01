<script setup>
// 내 정보 화면 (설계: ForYouNew.dc.html 진단 전 / Me.dc.html 진단 후).
// 진단 후 카드에는 고른 답 요약을 보여 준다. 카드 바탕은 웹 메인 색과 같은 진한 숲 초록 (검정은 앱에서 혼자 튀어서 2026-11-27 바꿈)
// 설계의 "내 유형 안전수칙"·캠핑 기록·안전 체크 카드는 데이터가 없어 아직 뺐다
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useSurveyStore } from '@/stores/survey'
import { useMyCampingStore } from '@/stores/myCamping'
import MobileBottomNav from '@/components/mobile/MobileBottomNav.vue'
import { METAVERSE_PATH } from '@/utils/webLinks'
import { answerTags, characterOf } from '@/utils/webSurvey'

const auth = useAuthStore()
const survey = useSurveyStore()
const myCamping = useMyCampingStore()
const router = useRouter()

onMounted(async () => {
  try {
    await survey.load(auth.isLoggedIn) // 서버에 저장한 진단 결과 (내 유형 카드)
  } catch {
    // 진단 카드를 못 불러와도 나머지 메뉴는 쓸 수 있게 둔다 (진단 전 모양으로 보임)
  }
})

// 서버에 저장한 진단 결과 ("결과 저장" 버튼). 다른 기기(웹)에서 저장한 것도 보인다
const saved = computed(() => survey.saved ?? null)
const char = computed(() => (saved.value ? characterOf(saved.value.result.type) : null))
const savedSummary = computed(() => (saved.value ? answerTags(saved.value.answers).join(' · ') : ''))
const imgFailed = ref(false) // 캐릭터 그림을 못 불러오면 이모지 글자로

// 아직 화면이 없는 메뉴는 누를 수 없게 두고 "준비 중"으로 안내한다 (to 가 있으면 이동)
// 로그인하면 Me.dc.html 의 메뉴 5개, 안 했으면 ForYouNew.dc.html 의 메뉴 (로그인·알림·공지)
const menu = computed(() =>
  auth.isLoggedIn
    ? [
        { name: '여행 취향', to: '/app/tour-preference' },
        { name: '알림', to: '/app/my-info/alerts' },
        { name: '메타버스 안전 탐험', to: METAVERSE_PATH },
        { name: '3D 재난 대피 지도', to: '/app/disaster' }, // 내 캠핑 화면에서도 들어감. 이름은 웹과 같게
      ]
    : [
        { name: '로그인 · 회원가입', to: '/app/login' },
        { name: '알림', to: '/app/my-info/alerts' },
        { name: '메타버스 안전 탐험', to: METAVERSE_PATH },
        { name: '3D 재난 대피 지도', to: '/app/disaster' }, // 내 캠핑 화면에서도 들어감. 이름은 웹과 같게
      ],
)

async function logout() {
  await auth.logout()
  survey.reset() // 다음 사람에게 이전 사람의 진단 결과가 보이지 않게
  myCamping.reset() // 내 캠핑 목록도 같은 이유로 비운다
  router.push({ path: '/app/login', query: { next: '/app/explore' } }) // 로그아웃 뒤 다시 로그인하면 메인으로
}
</script>

<template>
  <div class="page">
    <div class="me">
      <h1>내 정보</h1>

      <!-- 저장한 결과: 캐릭터 + 유형 이름 → "내 유형 보기"(저장한 결과 화면, 거기서 다시 진단) -->
      <div v-if="saved" class="diagnosis">
        <div class="tyrow">
          <span class="tyface" aria-hidden="true">
            <img v-if="char && !imgFailed" :src="char.img" alt="" width="60" height="60" @error="imgFailed = true" />
            <span v-else>{{ char?.emoji }}</span>
          </span>
          <div class="head">
            <span class="step">{{ auth.member.name }}님의 캠핑 유형</span>
            <span class="result">{{ saved.result.nick }}</span>
            <span class="save-hint">{{ savedSummary }}</span>
          </div>
        </div>
        <div class="result-actions">
          <RouterLink to="/app/survey?view=result" class="redo">내 유형 보기</RouterLink>
          <RouterLink to="/app/survey" class="redo ghost">다시 진단하기</RouterLink>
        </div>
      </div>

      <!-- 진단 후 · 저장 전 (Me.dc.html) -->
      <div v-else-if="survey.done && survey.summary" class="diagnosis">
        <div class="head">
          <span class="step">{{ auth.isLoggedIn ? `${auth.member.name}님의 1분 진단` : '내 1분 진단' }}</span>
          <span class="result">{{ survey.summary }}</span>
          <span class="save-hint">{{ auth.isLoggedIn ? "결과 화면에서 '결과 저장'을 누르면 다른 기기에서도 볼 수 있어요." : '로그인하면 진단 결과를 저장할 수 있어요.' }}</span>
        </div>
        <div class="result-actions">
          <RouterLink to="/app/survey?view=result" class="redo">결과 보기</RouterLink>
          <RouterLink to="/app/survey" class="redo ghost">다시 진단하기</RouterLink>
        </div>
      </div>

      <!-- 진단 전 (ForYouNew.dc.html) -->
      <div v-else class="diagnosis">
        <div class="head">
          <span class="step">8문항 · 약 1분</span>
          <span class="title">아직 내 유형이 없어요<br />1분이면 맞춤으로 바뀌어요</span>
        </div>
        <ol class="points">
          <li><b>1</b><span><b>내 캠핑 유형</b></span></li>
          <li><b>2</b><span><b>맞춤 안전 수칙</b></span></li>
          <li><b>3</b><span><b>맞춤 캠핑장 순서</b></span></li>
        </ol>
        <RouterLink to="/app/survey" class="start">1분 진단 시작하기</RouterLink>
      </div>

      <ul class="menu">
        <li v-for="m in menu" :key="m.name">
          <RouterLink v-if="m.to" :to="m.to" class="row">
            <span class="text"><span class="name">{{ m.name }}</span></span>
            <span class="arrow" aria-hidden="true">›</span>
          </RouterLink>
          <div v-else class="row off">
            <span class="text"><span class="name">{{ m.name }}</span></span>
          </div>
        </li>
        <!-- 설계에 로그아웃 자리가 없어 메뉴 맨 아래에 둠 (위치는 확인 필요) -->
        <li v-if="auth.isLoggedIn">
          <button type="button" class="row" @click="logout">
            <span class="text"><span class="name">로그아웃</span></span>
          </button>
        </li>
      </ul>
    </div>
    <MobileBottomNav active="me" />
  </div>
</template>

<style scoped>
/* 화면 전체 틀: 위는 내용(스크롤), 맨 아래는 하단바 (탐색 화면과 같은 방식) */
.page {
  height: 100%;
  display: flex;
  flex-direction: column;
}
.me {
  flex: 1;
  min-height: 0; /* 이게 없으면 내용이 길 때 하단바가 아래로 밀려난다 */
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 18px;
  padding: 24px 20px;
}
h1 {
  margin: 0;
  font-size: 32px;
  font-weight: 900;
  letter-spacing: -0.03em;
}
/* 진단 카드: 진한 숲 초록 (웹 메인 색 --web-green 과 같은 값). 예전 검정은 앱에서 혼자 튀어서 바꿈 */
.diagnosis {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 20px 18px;
  border-radius: 18px;
  background: var(--color-nudge-green);
  color: var(--color-card);
}
.head {
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.step {
  font-size: 12px;
  color: var(--color-text-light);
  letter-spacing: 0.04em;
}
.title {
  font-size: 21px;
  font-weight: 900;
  letter-spacing: -0.02em;
  line-height: 1.35;
}
.points {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.points li {
  display: flex;
  gap: 10px;
  align-items: baseline;
}
.points li > b {
  width: 16px;
  font-size: 13px;
  color: var(--color-accent-light);
}
.points li > span {
  display: flex;
  flex-direction: column;
}
.points li > span > b {
  font-size: 15px;
}
.start {
  height: 50px;
  border-radius: 25px;
  background: var(--color-card);
  color: var(--color-nudge-green);
  font-size: 15px;
  font-weight: 900;
  display: flex;
  align-items: center;
  justify-content: center;
}
/* 진단 후 카드 (Me.dc.html) */
.result {
  font-size: 18px;
  font-weight: 900;
  letter-spacing: -0.02em;
  line-height: 1.4;
}
.save-hint {
  font-size: 13px;
  color: var(--color-text-light);
}
.result-actions {
  display: flex;
  gap: 8px;
}
/* 흰 바탕 + 초록 굵은 글씨 (진단 전 "1분 진단 시작하기"와 같은 모양). 예전 얇은 회색 테두리는 초록 위에서 잘 안 보였다 */
.redo {
  height: 42px;
  padding: 0 18px;
  border-radius: 21px;
  background: var(--color-card);
  color: var(--color-nudge-green);
  font-size: 14px;
  font-weight: 800;
  display: flex;
  align-items: center;
}
/* 저장한 유형: 캐릭터 그림 + 글 */
.tyrow {
  display: flex;
  align-items: center;
  gap: 14px;
}
.tyface {
  flex: none;
  width: 60px;
  height: 60px;
  font-size: 44px;
  line-height: 60px;
  text-align: center;
}
.tyface img {
  width: 60px;
  height: 60px;
  display: block;
}
/* 보조 버튼: 진한 초록 위 흰 테두리 */
.redo.ghost {
  background: none;
  border: 1.5px solid var(--color-card);
  color: var(--color-card);
}
.menu {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
}
.row {
  width: 100%;
  display: flex;
  align-items: center;
  height: 60px;
  padding: 0;
  border: 0;
  border-bottom: 1px solid var(--color-line);
  background: transparent;
  text-align: left;
  font-family: inherit;
  color: var(--color-text);
  cursor: pointer;
}
.row.off {
  cursor: default;
}
.text {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.name {
  font-size: 16px;
  font-weight: 500;
}
.arrow {
  color: var(--color-arrow);
}
</style>
