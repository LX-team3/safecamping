<script setup>
// 내 캠핑 탭 첫 화면. 원래 목적은 예약한 캠핑 정보(일정·날씨·위험 알림·재난지도)를 보여 주는 것
// 지금은 캠핑장 상세에서 "내 캠핑에 일정 등록"한 캠핑을 카드로 보여 준다 (서버 저장, stores/myCamping.js)
// 카드 아래 "출발 준비" 줄: 눌러서 체크리스트(ChecklistView)로. 특보는 출발 3일 전부터 서버가 확인해 알려 준다
// 예보(기온·강수) 값은 아직 없다 — 수치를 지어내지 않기 위해 비워 둔다
// 지난 캠핑 카드: 후기 쓰기·수정 (GET /api/member/camp-plans/reviews · POST /api/member/camp-plans/{id}/review, 웹 내 예약과 같은 서버)
// 예약 전·중 카드: "예약 정보 확인" 으로 예약 확인 화면(MobileBookingCheckView)
// 캠핑 전날(D-1) 카드 · 브리핑 알림으로 들어온 카드: 삭제 옆 초인종 버튼 → 카드 안에 브리핑 3줄이 스르륵 열리고 닫힘 (utils/campBrief.js)
//   앱 브리핑 알림을 누르고 들어오면(?brief=일정id) 그 카드의 브리핑을 바로 펼친다 (utils/localNotify.js)
//   모임방 사람이 등록한 일정의 알림이면 아래 "모임방 캠핑" 카드의 브리핑을 펼친다 (서버 push/BriefPushService)
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { useMyCampingStore } from '@/stores/myCamping'
import { useSurveyStore } from '@/stores/survey'
import { askConfirm } from '@/utils/confirm'
import { api } from '@/utils/api'
import { fromIso, labelWithDay, nightsBetween, todayIso } from '@/utils/date'
import { briefSurveyOf, buildBriefLines, readCheckedIds } from '@/utils/campBrief'
import MobileBottomNav from '@/components/mobile/MobileBottomNav.vue'
import MobileReviewSheet from '@/components/mobile/MobileReviewSheet.vue'
import { METAVERSE_PATH } from '@/utils/webLinks'

// 재난 대피 3D 지도 앱 주소 (router/mobileRoutes.js 의 /disaster 에 /app 이 붙는다). 웹은 /web/disaster
const DISASTER_PATH = '/app/disaster'

const route = useRoute()
const auth = useAuthStore()
// 브리핑의 진단 줄 · AI 요청에 쓰는 진단 (서버에 저장한 결과가 먼저, 없으면 지금 답 — stores/survey.js 의 briefSource)
const survey = useSurveyStore()
const myCamping = useMyCampingStore()

const error = ref('')
const emptyOpen = ref(false) // 빈 카드 펼침 (처음엔 한 줄로 접어 둠)

async function load() {
  error.value = ''
  if (!auth.isLoggedIn) return
  try {
    await myCamping.load()
  } catch (e) {
    error.value = e.message
    return
  }
  // 끝나지 않은 일정마다 출발 준비 요약(특보·안전점수)을 받는다. 못 받아도 카드는 그대로 (줄에 글자만 빠짐)
  myCamping.plans.filter((p) => p.checkOut >= todayIso()).forEach((p) => myCamping.loadChecklist(p.id).catch(() => {}))
  loadReviews()
  openBriefFromQuery(cards.value)
  await loadFamilyPlans()
  openBriefFromQuery(familyCards.value) // 모임방 일정은 목록을 받은 뒤에야 찾을 수 있다
}

// ---- 가족 캠핑: 같은 가족방 사람이 등록한 캠핑 (GET /api/family/camp-plans, 보기만) ----
// 가족방이 없으면 서버가 빈 목록을 준다 → 묶음 자체가 안 보인다. 못 받아도 내 캠핑은 그대로
const familyPlans = ref([])
const familyError = ref('')
async function loadFamilyPlans() {
  familyError.value = ''
  try {
    familyPlans.value = await api('/api/family/camp-plans')
  } catch (e) {
    familyError.value = `모임방 캠핑을 불러오지 못했어요. ${e.message}`
  }
}
// 지난 캠핑은 빼고 다가오는·진행 중인 것만 (D-day 표시는 내 카드와 같은 규칙)
const familyCards = computed(() => {
  const today = todayIso()
  return familyPlans.value
    .filter((p) => p.checkOut >= today)
    .map((p) => {
      const badge = p.checkIn <= today ? '캠핑 중' : `D-${nightsBetween(today, p.checkIn)}`
      return {
        ...p,
        badge,
        range: `${labelWithDay(p.checkIn)} – ${labelWithDay(p.checkOut)} · ${nightsBetween(p.checkIn, p.checkOut)}박`,
        ...briefOf(p, badge, fromNotice(p)), // 모임방 일정은 알림을 눌러 들어왔을 때만 브리핑을 보여 준다
      }
    })
})
onMounted(() => {
  load()
  survey.load(auth.isLoggedIn) // 서버에 저장한 진단 결과 (브리핑에 씀). 못 받아도 브리핑은 기본 줄로 나온다
})

// ---- 캠핑 전날 브리핑 (초인종) ----
const briefOpen = ref({}) // 일정 id → 펼쳤는지
const briefFailed = ref({}) // 일정 id → 출발 준비 응답을 못 받았는지
const briefMore = ref({}) // 일정 id → 대비 줄 "더보기"를 펼쳤는지
function toggleBriefMore(id) {
  briefMore.value = { ...briefMore.value, [id]: !briefMore.value[id] }
}
// 일정 id → AI 대비 행동 { loading, result } (서버 응답 BriefResult). 화면을 연 동안 한 번만 부른다
// 왜 한 번만: 부를 때마다 서버가 Claude 를 불러 비용이 든다. 펼쳤다 접었다 해도 다시 부르지 않는다
const aiBriefs = ref({})
async function loadAiBrief(p) {
  if (aiBriefs.value[p.id]) return
  aiBriefs.value = { ...aiBriefs.value, [p.id]: { loading: true, result: null } }
  let result = null
  try {
    result = await api(`/api/member/camp-plans/${p.id}/brief`, {
      method: 'post',
      body: { survey: briefSurveyOf(survey.briefSource) },
    })
  } catch {
    // 못 받아도 알리지 않는다: 아래 기본 3줄이 그대로 브리핑이 된다
  }
  aiBriefs.value = { ...aiBriefs.value, [p.id]: { loading: false, result } }
}
async function toggleBrief(p) {
  const opening = !briefOpen.value[p.id]
  briefOpen.value = { ...briefOpen.value, [p.id]: opening }
  if (opening) loadAiBrief(p) // 기다리지 않는다: 기본 3줄을 먼저 보여 주고, AI 가 오면 진단 줄 자리가 바뀐다
  // 처음 화면을 열 때 받은 출발 준비가 없으면(실패) 펼칠 때 한 번 더 받아 본다
  if (opening && !myCamping.checklists[p.id]) {
    briefFailed.value = { ...briefFailed.value, [p.id]: false }
    try {
      await myCamping.loadChecklist(p.id)
    } catch {
      briefFailed.value = { ...briefFailed.value, [p.id]: true }
    }
  }
}
// 알림을 눌러 들어온 경우: 그 일정 카드의 브리핑을 펼치고 카드가 보이게 내린다
// list: 찾을 카드 목록 (내 캠핑 cards 또는 모임방 familyCards)
async function openBriefFromQuery(list) {
  const id = Number(route.query.brief)
  const card = list.find((c) => c.id === id)
  if (!card?.briefable) return
  if (!briefOpen.value[id]) await toggleBrief(card)
  await nextTick()
  document.getElementById(`plan-${id}`)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}
// 이미 내 캠핑 화면에 있을 때 알림을 누르면 화면을 새로 만들지 않고 주소만 바뀐다
// (같은 알림을 또 눌러도 반응하도록 알림 쪽에서 누른 시각 t 를 함께 붙인다)
// 방금 PC 에서 등록한 일정은 이 화면의 목록에 아직 없다 → 목록을 다시 받는다 (load 가 끝에 브리핑도 펼친다)
watch(() => [route.query.brief, route.query.t], ([v]) => {
  if (!v) return
  const id = Number(v)
  if (myCamping.plans.some((p) => p.id === id)) openBriefFromQuery(cards.value)
  else if (familyPlans.value.some((p) => p.id === id)) openBriefFromQuery(familyCards.value)
  else load()
})

// ---- 지난 캠핑 후기 ----
// 일정 id → 서버 후기 { planId, content, photos: [{ id, url }], createdAt, updatedAt }
const reviews = ref({})
const reviewError = ref('') // 후기 목록을 못 받았을 때 (카드는 그대로 보인다)
async function loadReviews() {
  reviewError.value = ''
  try {
    const list = await api('/api/member/camp-plans/reviews')
    reviews.value = Object.fromEntries(list.map((r) => [r.planId, r]))
    await nextTick()
    measureAll()
  } catch (e) {
    reviewError.value = `후기를 불러오지 못했어요. ${e.message}`
  }
}

const reviewTarget = ref(null) // 후기 화면을 연 지난 캠핑
const reviewSaving = ref(false)
const reviewSaveError = ref('') // 저장 실패 문구는 후기 화면 안에 보인다 (쓰던 내용이 날아가지 않게 화면은 그대로)
function openReview(p) {
  reviewSaveError.value = ''
  reviewTarget.value = p
}
// 후기 화면이 넘긴 값을 서버 칸 이름 그대로 multipart 로 보낸다 (axios 가 FormData 를 보고 형식을 맞춰 줌)
async function saveReview({ content, keepPhotoIds, files }) {
  const id = reviewTarget.value.id
  const form = new FormData()
  form.append('content', content)
  keepPhotoIds.forEach((pid) => form.append('keepPhotoIds', pid))
  files.forEach((f) => form.append('photos', f))
  reviewSaving.value = true
  reviewSaveError.value = ''
  try {
    const saved = await api(`/api/member/camp-plans/${id}/review`, { method: 'post', body: form })
    reviews.value = { ...reviews.value, [id]: saved }
    expanded.value = { ...expanded.value, [id]: false }
    reviewTarget.value = null
    await nextTick()
    measureAll()
  } catch (e) {
    reviewSaveError.value = e.message
  } finally {
    reviewSaving.value = false
  }
}
// "2026.11.20 작성" (고쳤으면 고친 날짜로 "수정")
function writtenLabel(r) {
  const edited = r.updatedAt && r.createdAt && new Date(r.updatedAt) - new Date(r.createdAt) > 1000
  const d = new Date(edited ? r.updatedAt : r.createdAt)
  if (Number.isNaN(d.getTime())) return ''
  return `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, '0')}.${String(d.getDate()).padStart(2, '0')} ${edited ? '수정' : '작성'}`
}

// 후기 글은 3줄까지만 보이고, 넘치면 "더보기" (실제로 잘렸는지는 화면에 그린 뒤 높이로 확인)
const expanded = ref({}) // 일정 id → 펼침
const clamped = ref({}) // 일정 id → 3줄을 넘어 잘렸는지
const textEls = {} // 일정 id → 후기 글 요소
function setTextEl(id, el) {
  if (el) textEls[id] = el
  else delete textEls[id]
}
function measureAll() {
  const next = { ...clamped.value }
  Object.entries(textEls).forEach(([id, el]) => {
    if (!expanded.value[id]) next[id] = el.scrollHeight > el.clientHeight + 1
  })
  clamped.value = next
}

const bigPhoto = ref('') // 후기 사진 크게 보기 (아무 데나 누르면 닫힘)

// 출발 준비 줄에 보일 작은 글: 특보 > 특보 없음/받지 못함(가까울 때) > 특보가 보이는 날짜 + 안전점수(먼 일정)
// 정보 카드 링크: 등록 캠핑장 → 캠핑장 상세, 차박 자리 → 차박 지도의 그 자리
const campLink = (p) => (p.campId != null ? `/app/camps/${p.campId}` : { path: '/app/chabak', query: { lat: p.lat, lng: p.lng } })

function prepLine(c) {
  if (!c) return { text: '', warn: false } // 아직 못 받음: 줄은 보이되 작은 글자는 비움
  if (c.warnings.length) {
    const more = c.warnings.length > 1 ? ` 외 ${c.warnings.length - 1}건` : ''
    return { text: `${c.warnings[0].category}${more} 발효 중`, warn: true }
  }
  if (c.near) return { text: c.warningsAvailable ? '발효 중인 특보 없음' : '특보 정보를 받지 못했어요', warn: false }
  const d = fromIso(c.openDate)
  const score = c.safety?.score != null ? ` · 안전 ${c.safety.score}` : ''
  return { text: `특보는 ${d.getMonth() + 1}월 ${d.getDate()}일부터${score}`, warn: false }
}

// 내일 출발 = 오늘이 캠핑 전날
const isEve = (p) => p.checkIn > todayIso() && nightsBetween(todayIso(), p.checkIn) === 1
// 브리핑 알림을 눌러 들어온 일정은 전날이 아니어도 브리핑을 보여 준다 (시연용 알림이 아무 날짜에나 오므로). 지난 캠핑은 뺀다
const fromNotice = (p) => p.checkOut >= todayIso() && String(p.id) === route.query.brief
// 카드의 브리핑 칸 (내 캠핑 · 모임방 캠핑이 같이 쓴다)
function briefOf(p, badge, briefable) {
  const checklist = myCamping.checklists[p.id]
  const ai = aiBriefs.value[p.id]
  return {
    briefable,
    briefTitle: isEve(p) ? '내일 캠핑 브리핑' : `캠핑 브리핑 (${badge})`,
    // 브리핑 줄 (출발 준비 응답이 와야 만들 수 있다). 진단은 서버에 저장한 결과, 체크 상태는 이 브라우저, AI 대비 행동은 서버
    brief: briefable && checklist
      ? buildBriefLines(p, checklist, survey.briefSource, readCheckedIds(auth.member?.id, p.id), ai?.result)
      : null,
    aiLoading: !!ai?.loading,
    aiUsed: !!ai?.result?.ai,
  }
}

// 카드에 보일 글: 날짜 범위 · 몇 박, 그리고 D-day
// 순서: 다가오는 · 캠핑 중인 일정이 위(받은 순서 그대로), 지난 캠핑은 무조건 아래(최근에 끝난 것부터)
//   새 일정을 추가해도 지난 캠핑이 위에 끼지 않게
const cards = computed(() => {
  const today = todayIso()
  const now = myCamping.plans.filter((p) => p.checkOut >= today)
  const past = myCamping.plans.filter((p) => p.checkOut < today).sort((a, b) => b.checkOut.localeCompare(a.checkOut))
  return [...now, ...past].map((p) => {
    let badge
    if (p.checkOut < today) badge = '지난 캠핑'
    else if (p.checkIn <= today) badge = '캠핑 중'
    else badge = `D-${nightsBetween(today, p.checkIn)}`
    const nights = nightsBetween(p.checkIn, p.checkOut)
    return {
      ...p,
      badge,
      past: p.checkOut < today,
      prep: p.checkOut < today ? null : prepLine(myCamping.checklists[p.id]), // 지난 캠핑은 줄 없음
      range: `${labelWithDay(p.checkIn)} – ${labelWithDay(p.checkOut)} · ${nights}박`,
      ...briefOf(p, badge, isEve(p) || fromNotice(p)),
    }
  })
})

async function remove(p) {
  if (!(await askConfirm({ title: '캠핑 일정을 지울까요?', message: p.campName, confirmLabel: '지우기' }))) return
  try {
    await myCamping.remove(p.id)
  } catch (e) {
    error.value = e.message
  }
}
</script>

<template>
  <div class="page">
    <div class="mycamp">
      <h1>내 캠핑</h1>

      <div v-if="!auth.isLoggedIn" class="empty">
        <p>내 캠핑은 로그인하면 쓸 수 있어요.</p>
        <RouterLink to="/app/login" class="primary">로그인</RouterLink>
      </div>

      <template v-else>
        <!-- 모임방: 맨 위에 둔다. 맨 아래에 두면 캠핑을 추가할수록 밀려 내려가 찾기 어려워서 (웹 내 캠핑과 같은 자리) -->
        <RouterLink to="/app/my-camping/family" class="family-btn">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
            stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <circle cx="9" cy="8" r="3" />
            <circle cx="17" cy="9" r="2.5" />
            <path d="M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6M15 14.5c.6-.3 1.3-.5 2-.5 2.8 0 4.5 2.2 4.5 5" />
          </svg>
          <span class="text">
            <b>모임방</b>
            <small>일행과 일정 · 모일 곳 공유</small>
          </span>
          <span aria-hidden="true">›</span>
        </RouterLink>

        <!-- 등록한 캠핑 카드. 날씨·위험 알림은 데이터 연결 후 -->
        <p v-if="error" class="placeholder">
          {{ error }} <button type="button" class="retry" @click="load">다시 시도</button>
        </p>
        <ul v-else-if="cards.length" class="plans">
          <li v-for="p in cards" :id="`plan-${p.id}`" :key="p.id" class="plan" :class="{ past: p.past }">
            <div class="plan-head">
              <span class="tags">
                <span class="badge">{{ p.badge }}</span>
                <span v-if="p.campId == null" class="kind">차박지</span>
              </span>
              <span class="actions">
                <!-- 캠핑 전날에만: 브리핑 열기·닫기 -->
                <button v-if="p.briefable" type="button" class="bell" :class="{ on: briefOpen[p.id] }"
                  :aria-expanded="!!briefOpen[p.id]" :aria-controls="`brief-${p.id}`"
                  :aria-label="`${p.campName} 캠핑 브리핑 ${briefOpen[p.id] ? '닫기' : '열기'}`" @click="toggleBrief(p)">
                  <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"
                    stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                    <path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9" />
                    <path d="M10.3 21a1.94 1.94 0 0 0 3.4 0" />
                  </svg>
                </button>
                <!-- 예약 사이트에서 예약한 뒤 날짜·인원을 확인해 저장하는 화면 (캠핑장 일정만, 차박 자리는 없음)
                     아래 버튼들 사이에 글자 링크로 있으면 따로 놀아서, 웹 내 캠핑 카드처럼 삭제 옆에 둔다 -->
                <RouterLink v-if="!p.past && p.campId != null" :to="`/app/booking-check?camp=${p.campId}&plan=${p.id}`" class="check-link">
                  예약 정보 확인 ›
                </RouterLink>
                <button type="button" class="del" :aria-label="`${p.campName} 일정 지우기`" @click="remove(p)">삭제</button>
              </span>
            </div>
            <!-- 등록 캠핑장은 캠핑장 상세로, 차박 자리(campId 없음)는 차박 지도에서 그 자리로 -->
            <!-- 캠핑장 정보: 흰 카드 (회색 일정 카드가 틀, 그 안에 정보 · 출발 준비 · 도구 버튼이 차례로) -->
            <!-- 카드 전체가 링크: 등록 캠핑장은 캠핑장 상세로, 차박 자리(campId 없음)는 차박 지도에서 그 자리로. 오른쪽 › 로 누를 수 있음을 보여 준다 -->
            <RouterLink :to="campLink(p)" class="info-card">
              <span class="info-text">
                <b class="plan-name">{{ p.campName }}</b>
                <span class="plan-place">{{ p.place }}</span>
                <span class="plan-range">{{ p.range }}</span>
                <span v-if="p.memo" class="plan-memo">{{ p.memo }}</span>
              </span>
              <span class="info-arrow" aria-hidden="true">›</span>
            </RouterLink>
            <!-- 캠핑 전날 브리핑: 닫혀 있을 때는 높이 0 (grid 행 0fr → 1fr 로 바뀌며 스르륵 열림) -->
            <div v-if="p.briefable" :id="`brief-${p.id}`" class="brief" :class="{ open: briefOpen[p.id] }" :inert="!briefOpen[p.id]">
              <div class="brief-inner">
                <div class="brief-box">
                  <p class="brief-title"><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9" /><path d="M10.3 21a1.94 1.94 0 0 0 3.4 0" /></svg>{{ p.briefTitle }}</p>
                  <ul v-if="p.brief" class="brief-lines">
                    <li v-for="l in p.brief" :key="l.key">
                      <b :class="{ warn: l.warn }">{{ l.label }}</b>
                      <span>{{ l.text }}
                        <!-- 대비가 여러 줄이면 나머지는 더보기로 (브리핑을 3줄로 짧게 두려고) -->
                        <template v-if="l.more?.length">
                          <span :id="`brief-more-${p.id}`" class="brief-more" :class="{ open: briefMore[p.id] }" :inert="!briefMore[p.id]">
                            <span class="brief-more-inner"><span v-for="(t, i) in l.more" :key="i">{{ t }}</span></span>
                          </span>
                          <button type="button" class="more-btn" :aria-expanded="!!briefMore[p.id]" :aria-controls="`brief-more-${p.id}`"
                            @click="toggleBriefMore(p.id)">{{ briefMore[p.id] ? '접기' : '더보기' }}<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg></button>
                        </template>
                      </span>
                    </li>
                  </ul>
                  <p v-else-if="briefFailed[p.id]" class="brief-msg">브리핑을 불러오지 못했어요. 출발 준비에서 확인해 주세요.</p>
                  <p v-else class="brief-msg">브리핑을 불러오는 중이에요…</p>
                  <!-- AI 대비 행동: 만드는 중 / 썼을 때 AI 가 골랐다는 것을 알린다 (믿을지 판단할 수 있게) -->
                  <p v-if="p.brief && p.aiLoading" class="brief-note">안전자료에서 대비 행동을 찾는 중이에요…</p>
                  <p v-else-if="p.brief && p.aiUsed" class="brief-note">공공기관 안전자료를 바탕으로 AI가 안내합니다.</p>
                </div>
              </div>
            </div>
            <RouterLink v-if="p.prep" :to="`/app/my-camping/${p.id}/checklist`" class="prep">
              <span class="prep-icon" aria-hidden="true"><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"
                stroke-linecap="round" stroke-linejoin="round"><path d="M9 4h6v3H9z" /><path d="M15 5h2a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h2" /><path d="m9 14 2 2 4-4" /></svg></span>
              <span v-if="p.prep.warn" class="warn-dot" aria-label="특보 발효 중" />
              <span class="prep-text">
                <b>출발 준비</b>
                <small v-if="p.prep.text">{{ p.prep.text }}</small>
              </span>
              <span class="arrow" aria-hidden="true">›</span>
            </RouterLink>
            <!-- 웹 내 예약 카드와 같은 바로가기: 메타버스 안전 탐험 · 3D 재난 대피 지도 (지난 캠핑에는 없음) -->
            <div v-if="!p.past" class="tools">
              <RouterLink :to="METAVERSE_PATH" class="tool"><span aria-hidden="true">🐢</span>메타버스 안전 탐험</RouterLink>
              <RouterLink :to="DISASTER_PATH" class="tool"><span aria-hidden="true">🌊</span>3D 재난 대피 지도</RouterLink>
            </div>

            <!-- 지난 캠핑: 후기 쓰기 · 수정, 작성한 후기 (사진 → 글 → 작성 날짜) -->
            <template v-if="p.past">
              <p v-if="reviewError" class="review-err">
                {{ reviewError }} <button type="button" class="retry" @click="loadReviews">다시 시도</button>
              </p>
              <button v-else type="button" class="review-btn" :class="{ done: reviews[p.id] }" @click="openReview(p)">
                {{ reviews[p.id] ? '후기 수정하기' : '후기 쓰기' }}
              </button>
              <section v-if="reviews[p.id]" class="myreview" :aria-label="`${p.campName} 내 후기`">
                <div v-if="reviews[p.id].photos.length" class="rphotos">
                  <button v-for="(ph, k) in reviews[p.id].photos" :key="ph.id" type="button" class="rphoto"
                    :aria-label="`후기 사진 ${k + 1} 크게 보기`" @click="bigPhoto = ph.url">
                    <img :src="ph.url" alt="" loading="lazy" />
                  </button>
                </div>
                <p v-if="reviews[p.id].content" :ref="(el) => setTextEl(p.id, el)" class="rtext" :class="{ open: expanded[p.id] }">{{ reviews[p.id].content }}</p>
                <div class="rfoot">
                  <button v-if="clamped[p.id] || expanded[p.id]" type="button" class="more"
                    @click="expanded = { ...expanded, [p.id]: !expanded[p.id] }">{{ expanded[p.id] ? '접기' : '더보기' }}</button>
                  <span class="written">{{ writtenLabel(reviews[p.id]) }}</span>
                </div>
              </section>
            </template>
          </li>
        </ul>
        <!-- 비었을 때: 접힌 한 줄 카드 → 누르면 안내 · 버튼이 펼쳐진다 (화면 위를 크게 차지하지 않게) -->
        <div v-else class="empty-card" :class="{ open: emptyOpen }">
          <button type="button" class="empty-toggle" :aria-expanded="emptyOpen" aria-controls="empty-more"
            @click="emptyOpen = !emptyOpen">
            <b>등록한 캠핑이 없습니다</b>
            <svg class="chev" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor"
              stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg>
          </button>
          <div v-if="emptyOpen" id="empty-more" class="empty-more">
            <p>캠핑장 상세나 차박 지도에서<br />'내 캠핑에 일정 등록'을 눌러 주세요</p>
            <RouterLink to="/app/explore" class="empty-go">캠핑장 찾기</RouterLink>
          </div>
        </div>

        <!-- 가족 캠핑: 가족방 사람이 등록한 캠핑 (보기만, 삭제·출발 준비 없음) -->
        <section v-if="familyCards.length || familyError" class="family-plans" aria-label="모임방 캠핑">
          <h2>모임방 캠핑</h2>
          <p v-if="familyError" class="placeholder">
            {{ familyError }} <button type="button" class="retry" @click="loadFamilyPlans">다시 시도</button>
          </p>
          <ul v-else class="plans">
            <li v-for="p in familyCards" :id="`plan-${p.id}`" :key="p.id" class="plan">
              <div class="plan-head">
                <span class="tags">
                  <span class="badge">{{ p.badge }}</span>
                  <span v-if="p.campId == null" class="kind">차박지</span>
                </span>
                <span class="actions">
                  <span class="owner">{{ p.ownerName }}님이 등록</span>
                  <!-- 브리핑 알림을 눌러 들어온 일정에만: 내 카드와 같은 초인종 -->
                  <button v-if="p.briefable" type="button" class="bell" :class="{ on: briefOpen[p.id] }"
                    :aria-expanded="!!briefOpen[p.id]" :aria-controls="`brief-${p.id}`"
                    :aria-label="`${p.campName} 캠핑 브리핑 ${briefOpen[p.id] ? '닫기' : '열기'}`" @click="toggleBrief(p)">
                    <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"
                      stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                      <path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9" />
                      <path d="M10.3 21a1.94 1.94 0 0 0 3.4 0" />
                    </svg>
                  </button>
                </span>
              </div>
              <!-- 캠핑장 정보: 흰 카드 (회색 일정 카드가 틀, 그 안에 정보 · 출발 준비 · 도구 버튼이 차례로) -->
              <!-- 카드 전체가 링크: 등록 캠핑장은 캠핑장 상세로, 차박 자리(campId 없음)는 차박 지도에서 그 자리로. 오른쪽 › 로 누를 수 있음을 보여 준다 -->
              <RouterLink :to="campLink(p)" class="info-card">
                <span class="info-text">
                  <b class="plan-name">{{ p.campName }}</b>
                  <span class="plan-place">{{ p.place }}</span>
                  <span class="plan-range">{{ p.range }}</span>
                  <span v-if="p.memo" class="plan-memo">{{ p.memo }}</span>
                </span>
                <span class="info-arrow" aria-hidden="true">›</span>
              </RouterLink>
              <div v-if="p.briefable" :id="`brief-${p.id}`" class="brief" :class="{ open: briefOpen[p.id] }" :inert="!briefOpen[p.id]">
                <div class="brief-inner">
                  <div class="brief-box">
                    <p class="brief-title"><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9" /><path d="M10.3 21a1.94 1.94 0 0 0 3.4 0" /></svg>{{ p.briefTitle }}</p>
                    <ul v-if="p.brief" class="brief-lines">
                      <li v-for="l in p.brief" :key="l.key">
                        <b :class="{ warn: l.warn }">{{ l.label }}</b>
                        <span>{{ l.text }}
                          <template v-if="l.more?.length">
                            <span :id="`brief-more-${p.id}`" class="brief-more" :class="{ open: briefMore[p.id] }" :inert="!briefMore[p.id]">
                              <span class="brief-more-inner"><span v-for="(t, i) in l.more" :key="i">{{ t }}</span></span>
                            </span>
                            <button type="button" class="more-btn" :aria-expanded="!!briefMore[p.id]" :aria-controls="`brief-more-${p.id}`"
                              @click="toggleBriefMore(p.id)">{{ briefMore[p.id] ? '접기' : '더보기' }}<svg width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m6 9 6 6 6-6" /></svg></button>
                          </template>
                        </span>
                      </li>
                    </ul>
                    <p v-else-if="briefFailed[p.id]" class="brief-msg">브리핑을 불러오지 못했어요. 출발 준비에서 확인해 주세요.</p>
                    <p v-else class="brief-msg">브리핑을 불러오는 중이에요…</p>
                    <p v-if="p.brief && p.aiLoading" class="brief-note">안전자료에서 대비 행동을 찾는 중이에요…</p>
                    <p v-else-if="p.brief && p.aiUsed" class="brief-note">공공기관 안전자료를 바탕으로 AI가 안내합니다.</p>
                  </div>
                </div>
              </div>
              <!-- 가족 일정의 출발 준비도 같은 화면으로 (서버가 같은 가족방이면 보여 준다). 체크 표시는 보는 사람 브라우저에 따로 저장 -->
              <RouterLink :to="`/app/my-camping/${p.id}/checklist`" class="prep">
                <span class="prep-icon" aria-hidden="true"><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2"
                  stroke-linecap="round" stroke-linejoin="round"><path d="M9 4h6v3H9z" /><path d="M15 5h2a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h2" /><path d="m9 14 2 2 4-4" /></svg></span>
                <span class="prep-text"><b>출발 준비</b><small>특보 · 날씨 · 준비물 같이 보기</small></span>
                <span class="arrow" aria-hidden="true">›</span>
              </RouterLink>
              <div class="tools">
                <RouterLink :to="METAVERSE_PATH" class="tool"><span aria-hidden="true">🐢</span>메타버스 안전 탐험</RouterLink>
                <RouterLink :to="DISASTER_PATH" class="tool"><span aria-hidden="true">🌊</span>3D 재난 대피 지도</RouterLink>
              </div>
            </li>
          </ul>
        </section>
      </template>
    </div>
    <MobileBottomNav active="mycamp" />

    <MobileReviewSheet :open="!!reviewTarget" :camp-name="reviewTarget?.campName || ''"
      :sub="reviewTarget ? `${labelWithDay(reviewTarget.checkIn)} – ${labelWithDay(reviewTarget.checkOut)}` : ''"
      :review="reviewTarget ? reviews[reviewTarget.id] || null : null"
      :busy="reviewSaving" :error="reviewSaveError"
      @save="saveReview" @cancel="reviewTarget = null" />
    <!-- 후기 사진 크게 보기 -->
    <div v-if="bigPhoto" class="lightbox" role="dialog" aria-modal="true" aria-label="후기 사진 크게 보기" @click="bigPhoto = ''">
      <img :src="bigPhoto" alt="후기 사진" />
    </div>
  </div>
</template>

<style scoped>
/* 화면 전체 틀: 위는 내용(스크롤), 맨 아래는 하단바 (탐색 화면과 같은 방식) */
.page {
  position: relative; /* 후기 화면·사진 크게 보기가 이 화면을 덮는 기준 */
  height: 100%;
  display: flex;
  flex-direction: column;
}
.mycamp {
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
.empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  margin: 48px 0 0;
  font-size: 15px;
  color: var(--color-text-sub);
}
.empty p {
  margin: 0;
}
.primary {
  height: 48px;
  padding: 0 20px;
  border-radius: var(--radius-pill);
  background: var(--color-primary);
  color: var(--color-card);
  display: inline-flex;
  align-items: center;
  font-size: 15px;
  font-weight: 700;
}
.placeholder {
  margin: 0;
  padding: 24px 16px;
  border-radius: 14px;
  background: var(--color-bg-soft);
  text-align: center;
  font-size: 14px;
  color: var(--color-text-sub);
}
.retry {
  padding: 0;
  border: none;
  background: none;
  font: inherit;
  color: var(--color-text);
  text-decoration: underline;
  cursor: pointer;
}
.plans {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.plan {
  padding: 16px;
  border-radius: 14px;
  background: var(--color-bg-soft);
  display: flex;
  flex-direction: column;
  gap: 4px;
}
/* 지난 캠핑은 카드 전체를 흐리게 하면 후기도 흐려져서, 이름·날짜만 연하게 한다 */
.plan.past .plan-name,
.plan.past .plan-range {
  color: var(--color-text-sub);
}
/* 카드 맨 위 삭제 옆: 예약 정보 확인 (삭제보다 진하게 → 누를 수 있는 링크로 보이게) */
.check-link {
  padding: 4px 0 4px 8px;
  font-size: 13px;
  font-weight: 700;
  color: var(--color-text);
  text-decoration: none;
  white-space: nowrap;
}
.family-plans {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.family-plans h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 800;
}
.owner {
  font-size: 12px;
  font-weight: 700;
  color: var(--color-text-sub);
}
.tools {
  margin-top: 10px;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.tool {
  min-height: 44px; /* 손가락으로 누르기 쉬운 높이 */
  padding: 8px 10px;
  border-radius: 12px;
  border: 1.5px solid var(--color-text); /* 검정 테두리: 버튼으로 또렷하게 (예전 연회색 1px 은 흐릿) */
  background: var(--color-card);
  color: var(--color-text);
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 700;
  text-align: center;
}
.review-btn {
  margin-top: 10px;
  height: 44px;
  border: 0;
  border-radius: 22px;
  background: var(--color-primary);
  color: var(--color-card);
  font: inherit;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
}
/* 후기를 쓴 뒤에는 테두리 버튼으로 (수정) */
.review-btn.done {
  border: 1px solid var(--color-border);
  background: var(--color-card);
  color: var(--color-text);
}
.review-err {
  margin: 10px 0 0;
  font-size: 13px;
  color: var(--color-text-sub);
}
/* 작성한 후기 (카드 안에 펼쳐짐) */
.myreview {
  margin-top: 10px;
  padding-top: 12px;
  border-top: 1px dashed var(--color-border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.rphotos {
  display: flex;
  gap: 6px;
  overflow-x: auto;
}
.rphoto {
  flex: none;
  width: 72px;
  height: 72px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  overflow: hidden;
  background: var(--color-photo);
  cursor: pointer;
}
.rphoto img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.rtext {
  margin: 0;
  font-size: 14px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.rtext.open {
  display: block;
  -webkit-line-clamp: unset;
}
.rfoot {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.more {
  padding: 0;
  border: 0;
  background: none;
  font: inherit;
  font-size: 13px;
  font-weight: 700;
  color: var(--color-text);
  cursor: pointer;
}
.written {
  margin-left: auto;
  font-size: 12px;
  color: var(--color-text-sub);
}
.lightbox {
  position: absolute;
  inset: 0;
  z-index: 110;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.88);
}
.lightbox img {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}
.plan-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.tags {
  display: flex;
  align-items: center;
  gap: 6px;
}
/* 캠핑장이 아닌 차박 자리 표시 */
.kind {
  padding: 2px 9px;
  border: 1px solid var(--color-border);
  border-radius: 12px;
  font-size: 12px;
  font-weight: 700;
  color: var(--color-text-sub);
}
.badge {
  padding: 3px 10px;
  border-radius: 12px;
  background: var(--color-primary);
  color: var(--color-card);
  font-size: 12px;
  font-weight: 700;
}
.actions {
  display: flex;
  align-items: center;
  gap: 4px;
}
/* 초인종: 검정 원 안에 흰 종. 펼쳐져 있으면 살짝 흔들린 모양으로 기울인다 */
.bell {
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: var(--color-primary);
  color: var(--color-bg);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.bell svg {
  transition: transform 0.25s ease;
}
.bell.on svg {
  transform: rotate(-15deg);
}
/* 브리핑 접기·펼치기: 높이를 모르는 내용도 부드럽게 열리도록 grid 행 높이(0fr ↔ 1fr)를 바꾼다 */
.brief {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition: grid-template-rows 0.35s ease, opacity 0.35s ease;
}
.brief.open {
  grid-template-rows: 1fr;
  opacity: 1;
}
.brief-inner {
  overflow: hidden;
  min-height: 0;
}
/* 브리핑: 내일 알아야 할 것이라 제목을 주황(주의 색) 띠 + 종 아이콘으로 강조. 테두리도 주황.
   초록(출발 준비)과 색이 달라 둘이 경쟁하지 않는다. 내용은 흰 바탕 그대로 */
.brief-box {
  margin-top: 12px;
  border-radius: 12px;
  background: var(--color-card);
  border: 1.5px solid var(--color-caution);
  overflow: hidden;
}
.brief-title {
  margin: 0;
  padding: 9px 14px;
  background: var(--color-caution);
  color: var(--color-card);
  font-size: 14px;
  font-weight: 800;
  display: flex;
  align-items: center;
  gap: 6px;
}
.brief-box > .brief-lines,
.brief-box > .brief-msg {
  padding: 12px 14px;
}
.brief-lines {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.brief-lines li {
  display: flex;
  gap: 8px;
  font-size: 13px;
  line-height: 1.5;
}
.brief-lines b {
  flex: none;
  width: 58px;
  color: var(--color-text-sub);
}
.brief-lines b.warn {
  color: var(--color-danger);
}
.brief-msg {
  margin: 0;
  font-size: 13px;
  color: var(--color-text-sub);
}
/* 대비 더보기: 브리핑 펼치기와 같은 grid 행 0fr ↔ 1fr 방식으로 나머지 대비 줄을 스르륵 연다 */
.brief-more {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transition: grid-template-rows 0.3s ease, opacity 0.3s ease;
}
.brief-more.open {
  grid-template-rows: 1fr;
  opacity: 1;
}
.brief-more-inner {
  overflow: hidden;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.brief-more-inner > span:first-child {
  padding-top: 6px;
}
/* 더보기 · 접기: 누를 수 있게 보이도록 주의 색 테두리 알약 (브리핑 상자 테두리와 같은 색) */
.more-btn {
  margin-top: 4px;
  display: flex;
  align-items: center;
  gap: 4px;
  width: fit-content;
  padding: 2px 9px;
  border: 1px solid var(--color-caution);
  border-radius: 12px;
  background: var(--color-card);
  color: var(--color-caution);
  font: inherit;
  font-size: 12px;
  font-weight: 700;
  cursor: pointer;
}
.more-btn svg {
  transition: transform 0.25s ease;
}
.more-btn[aria-expanded='true'] svg {
  transform: rotate(180deg);
}
@media (prefers-reduced-motion: reduce) {
  .brief-more,
  .more-btn svg {
    transition: none;
  }
}
/* AI 안내 한 줄: 줄 목록 아래, 구분선 위에 작게 */
.brief-note {
  margin: 0;
  padding: 8px 14px 10px;
  border-top: 1px solid var(--color-line);
  font-size: 11px;
  color: var(--color-text-sub);
}
.del {
  padding: 4px 0 4px 12px;
  border: none;
  background: none;
  font: inherit;
  font-size: 13px;
  color: var(--color-text-sub);
  cursor: pointer;
}
/* 흰 바탕 + 검정 테두리 (아래 메타버스 · 3D 지도 버튼과 같은 선) */
.info-card {
  margin-top: 10px;
  padding: 14px 14px 12px;
  border: 1.5px solid var(--color-text);
  border-radius: 12px;
  background: var(--color-card);
  color: var(--color-text);
  text-decoration: none;
  display: flex;
  align-items: center;
  gap: 10px;
}
.info-text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.info-arrow {
  flex: none;
  font-size: 20px;
  font-weight: 700;
  color: var(--color-text);
}
.plan-name {
  font-size: 19px;
  font-weight: 900;
  color: var(--color-text);
}
.plan-place,
.plan-memo {
  margin: 0;
  font-size: 13px;
  color: var(--color-text-sub);
}
.plan-range {
  margin: 0;
  font-size: 15px;
  font-weight: 700;
}
/* 출발 준비: 카드에서 가장 중요한 할 일이라 흰 바탕 + 올리브 테두리 + 왼쪽 아이콘으로 눈에 띄게
   (예전 연회색 상자는 회색 카드 위에서 바탕과 구분이 안 돼 설명 글처럼 보였다) */
.prep {
  margin-top: 12px;
  padding: 11px 12px;
  border: 1.5px solid var(--color-primary);
  border-radius: 12px;
  background: var(--color-card);
  color: var(--color-text);
  text-decoration: none;
  display: flex;
  align-items: center;
  gap: 10px;
}
.prep-icon {
  flex: none;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: var(--color-primary);
  color: var(--color-card);
  display: flex;
  align-items: center;
  justify-content: center;
}
.prep-text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.prep-text b {
  font-size: 15px;
  font-weight: 800;
}
.prep-text small {
  font-size: 12px;
  color: var(--color-text-sub);
}
.warn-dot {
  flex: none;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--color-danger);
}
.prep .arrow {
  font-size: 20px;
  font-weight: 700;
  color: var(--color-primary);
}
/* 위 빈 카드(.empty-card)와 같은 회색 바탕 · 테두리 · 좌우 여백 → 한 묶음으로 보이게 */
.family-btn {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 52px;
  padding: 12px 16px;
  border-radius: 14px;
  border: 1px solid var(--color-divider);
  background: var(--color-bg-soft);
  color: var(--color-text);
  text-decoration: none;
}
.family-btn .text {
  flex: 1;
  min-width: 0; /* 설명 글이 길면 ... 으로 줄이게 */
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.family-btn b {
  font-size: 15px;
}
.family-btn small {
  font-size: 13px;
  color: var(--color-text-sub);
  white-space: nowrap; /* 한 줄로 (짧게 줄인 문구) */
  overflow: hidden;
  text-overflow: ellipsis;
}
/* 빈 카드 (모임방 빈 카드와 같은 색 · 테두리). 접힘 = 제목 한 줄, 펼침 = 안내 · 버튼 */
.empty-card {
  border: 1px solid var(--color-divider);
  border-radius: 14px;
  background: var(--color-bg-soft);
}
.empty-toggle {
  width: 100%;
  min-height: 52px;
  padding: 0 16px;
  border: 0;
  background: transparent;
  color: var(--color-text);
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-family: inherit;
  cursor: pointer;
}
.empty-toggle b {
  font-size: 15px;
  font-weight: 700;
}
.chev {
  color: var(--color-text-sub);
  transition: transform 0.2s;
}
.empty-card.open .chev {
  transform: rotate(180deg);
}
.empty-more {
  padding: 0 16px 18px;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
}
.empty-card p {
  margin: 0;
  font-size: 13.5px;
  line-height: 1.5;
  color: var(--color-text-sub);
}
.empty-go {
  margin-top: 14px;
  padding: 9px 18px;
  border-radius: 999px;
  background: var(--color-primary);
  color: var(--color-card);
  font-size: 14px;
  font-weight: 700;
  text-decoration: none;
}
</style>
