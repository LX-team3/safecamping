<script setup>
// 웹 내 예약 (설계 1-7): 제목 띠 + 탭(다가오는 캠핑 · 지난 캠핑) + 캠핑 한 건마다 카드
// 데이터: 내 캠핑 일정 GET /api/member/camp-plans (캠핑장 상세의 "내 캠핑에 일정 등록"으로 저장),
//         출발 준비 GET /api/member/camp-plans/{id}/checklist (특보 · 예보 · 안전), 캠핑장 GET /api/camps/{id} (사진 · 예약 사이트 · 시설)
//         가족 캠핑 GET /api/family/camp-plans (같은 가족방 사람 일정, 보기만)
//         지난 캠핑 후기 GET /api/member/camp-plans/reviews · 쓰기·수정 POST /api/member/camp-plans/{id}/review (사진은 서버 폴더)
// 설계와 다른 점: 인원 · 동행 · 이동 수단 · 체크인 시각은 일정에 저장되는 칸이 없어서 메모로만 보인다. 후기에 별점은 없다 (팀 결정)
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { api } from '@/utils/api'
import { fromIso, labelWithDay, nightsBetween, todayIso } from '@/utils/date'
import WebConfirmModal from '@/components/web/WebConfirmModal.vue'
import WebReviewModal from '@/components/web/WebReviewModal.vue'
import { useAuthStore } from '@/stores/auth'
import { useMyCampingStore } from '@/stores/myCamping'
import { useReservationReturnStore } from '@/stores/reservationReturn'
import { DISASTER_PATH, METAVERSE_PATH } from '@/utils/webLinks'

const auth = useAuthStore()
const myCamping = useMyCampingStore()
const visit = useReservationReturnStore() // 예약 사이트에서 돌아오면 "예약하셨나요?" → 이 일정 고치기

const tab = ref('up')
const error = ref('')
const loading = ref(true)
const details = ref({}) // 캠핑장 id → 상세
const open = ref({ 0: true }) // 안전 체크 펼침

async function load() {
  error.value = ''
  if (!auth.isLoggedIn) return (loading.value = false)
  try {
    await myCamping.load()
  } catch (e) {
    error.value = e.message
    loading.value = false
    return
  }
  loading.value = false
  loadReviews()
  loadFamilyPlans()
  // 끝나지 않은 일정마다 출발 준비를 받는다. 캠핑장이 있으면 상세(사진 · 시설)도. 못 받아도 카드는 그대로 보인다
  myCamping.plans.forEach((p) => {
    if (p.checkOut >= todayIso()) myCamping.loadChecklist(p.id).catch(() => {})
  })
  myCamping.plans.forEach(async (p) => {
    if (p.campId == null || details.value[p.campId]) return
    try {
      details.value = { ...details.value, [p.campId]: await api(`/api/camps/${p.campId}`) }
    } catch {
      // 사진이 없을 뿐이다
    }
  })
}
onMounted(load)

const GRADE_LABEL = { safe: '안심', caution: '보통', danger: '유의' }
const GRADE_CLASS = { safe: 'safe', caution: 'mid', danger: 'warn' }
const today = () => todayIso()
const cards = computed(() =>
  myCamping.plans.map((p) => {
    const past = p.checkOut < today()
    const diff = nightsBetween(today(), p.checkIn)
    const c = myCamping.checklists[p.id]
    const d = details.value[p.campId]
    const minOf = (type) => d?.facilities?.filter((f) => f.type === type).reduce((m, f) => Math.min(m, f.driveMin), Infinity)
    const fin = (v) => (Number.isFinite(v) ? v : null)
    const day0 = c?.forecast?.available ? c.forecast.days?.find((x) => x.minTemp != null || x.maxTemp != null || x.sky) : null
    return {
      ...p,
      past,
      dday: past ? '종료' : p.checkIn <= today() ? '캠핑 중' : `D-${diff}`,
      left: past ? '지난 캠핑' : p.checkIn <= today() ? '지금 캠핑 중이에요' : `${diff}일 뒤 캠핑`,
      nights: nightsBetween(p.checkIn, p.checkOut),
      inDate: labelWithDay(p.checkIn),
      outDate: labelWithDay(p.checkOut),
      image: d?.imageUrl,
      resv: d?.reservationUrl,
      score: c?.safety?.score ?? d?.safetyScore ?? null,
      grade: c?.safety?.grade ?? d?.grade ?? null,
      weather: day0
        ? `${[day0.sky, day0.precip && day0.precip !== '없음' ? day0.precip : ''].filter(Boolean).join(' · ')} ${day0.minTemp ?? '-'}° / ${day0.maxTemp ?? '-'}°`.trim()
        : c?.near === false && c?.openDate ? `${fromIso(c.openDate).getMonth() + 1}월 ${fromIso(c.openDate).getDate()}일부터 보여요` : c ? '예보 없음' : '',
      risk: !c ? '' : c.warnings?.length ? `${c.warnings[0].category}${c.warnings.length > 1 ? ` 외 ${c.warnings.length - 1}건` : ''}` : c.near ? '발효 중인 특보 없음' : c.warningsAvailable === false ? '특보는 출발 3일 전부터' : '발효 중인 특보 없음',
      warn: !!c?.warnings?.length,
      er: c?.safety?.erDriveMin ?? null,
      erApprox: !!c?.safety?.erApprox,
      fire: fin(minOf('fire')),
      shelterNote: '',
    }
  }),
)
const upcoming = computed(() => cards.value.filter((c) => !c.past))

// ---- 가족 캠핑: 같은 가족방 사람이 등록한 캠핑 (GET /api/family/camp-plans, 보기만) ----
// 가족방이 없으면 서버가 빈 목록을 준다 → 묶음이 안 보인다. 못 받아도 내 예약은 그대로
// 출발 준비 체크리스트는 같은 가족방이면 서버가 보여 준다 (체크 표시는 보는 사람 브라우저에 따로)
const familyPlans = ref([])
const familyError = ref('')
async function loadFamilyPlans() {
  familyError.value = ''
  try {
    familyPlans.value = await api('/api/family/camp-plans')
  } catch (e) {
    familyError.value = `모임방 캠핑을 불러오지 못했어요. ${e.message}`
    return
  }
  // 사진을 보여 주려고 캠핑장 상세를 받는다 (내 일정과 같은 details 를 같이 쓴다)
  familyPlans.value.forEach(async (p) => {
    if (p.campId == null || details.value[p.campId]) return
    try {
      details.value = { ...details.value, [p.campId]: await api(`/api/camps/${p.campId}`) }
    } catch {
      // 사진이 없을 뿐이다
    }
  })
}
// 지난 캠핑은 빼고 다가오는·진행 중인 것만
const familyCards = computed(() =>
  familyPlans.value
    .filter((p) => p.checkOut >= today())
    .map((p) => {
      const d = details.value[p.campId]
      return {
        ...p,
        dday: p.checkIn <= today() ? '캠핑 중' : `D-${nightsBetween(today(), p.checkIn)}`,
        nights: nightsBetween(p.checkIn, p.checkOut),
        inDate: labelWithDay(p.checkIn),
        outDate: labelWithDay(p.checkOut),
        image: d?.imageUrl,
        score: d?.safetyScore ?? null,
        grade: d?.grade ?? null,
      }
    }),
)
const past = computed(() => cards.value.filter((c) => c.past).reverse())
// 일정 삭제 (캠핑장 등록 일정만 지우는 것이고 캠핑장 정보는 그대로다). 서버가 정본이라 지운 뒤 목록에서 바로 빠진다
const target = ref(null) // 삭제할지 묻는 중인 일정
const removing = ref(false)
const remove = (b) => (target.value = b)
async function confirmRemove() {
  removing.value = true
  error.value = ''
  try {
    await myCamping.remove(target.value.id)
    const { [target.value.id]: _, ...rest } = reviews.value // 일정과 함께 후기도 지워졌다 (서버 CASCADE)
    reviews.value = rest
    target.value = null
  } catch (e) {
    error.value = e.message
    target.value = null
  } finally {
    removing.value = false
  }
}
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

const reviewTarget = ref(null) // 후기 팝업을 연 지난 캠핑
const reviewSaving = ref(false)
const reviewSaveError = ref('') // 저장 실패 문구는 팝업 안에 보인다 (쓰던 내용이 날아가지 않게 팝업은 그대로)
function openReview(p) {
  reviewSaveError.value = ''
  reviewTarget.value = p
}
// 팝업이 넘긴 값을 서버 칸 이름 그대로 multipart 로 보낸다 (axios 가 FormData 를 보고 형식을 맞춰 줌)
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
// 숨겨진 탭에서는 높이를 잴 수 없어서, 지난 캠핑 탭을 연 뒤에 잰다
async function showPastTab() {
  tab.value = 'past'
  await nextTick()
  measureAll()
}

// 후기 사진 크게 보기 (아무 데나 누르거나 Esc 로 닫기)
const bigPhoto = ref('')
const onKey = (e) => {
  if (bigPhoto.value && e.key === 'Escape') bigPhoto.value = ''
}
onMounted(() => window.addEventListener('keydown', onKey))
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

const toggle = (i) => (open.value = { ...open.value, [i]: !open.value[i] })
const hasRisk = (c) => c.risk && !c.risk.startsWith('발효 중인') && !c.risk.startsWith('특보는')
</script>

<template>
  <div class="mybook">
    <!-- 제목 띠 -->
    <section class="banner">
      <img src="/web/banner-night.png" alt="" aria-hidden="true" />
      <span class="shade" aria-hidden="true"></span>
      <div class="inner">
        <h1>내 캠핑</h1>
        <div class="tabs" role="tablist" aria-label="예약 구분">
          <button type="button" role="tab" :aria-selected="tab === 'up'" :class="{ on: tab === 'up' }" @click="tab = 'up'">다가오는 캠핑 <span>{{ upcoming.length }}</span></button>
          <button type="button" role="tab" :aria-selected="tab === 'past'" :class="{ on: tab === 'past' }" @click="showPastTab">지난 캠핑 <span>{{ past.length }}</span></button>
        </div>
      </div>
    </section>

    <main class="main">
      <div class="col">
        <!-- 로그인 전 -->
        <div v-if="!auth.isLoggedIn" class="empty">
          <p>내 캠핑은 로그인하면 확인할 수 있어요.</p>
          <RouterLink to="/web/login" class="btn">로그인</RouterLink>
        </div>
        <p v-else-if="error" class="state">{{ error }} <button type="button" class="link" @click="load">다시 시도</button></p>
        <p v-else-if="loading" class="state">불러오는 중...</p>

        <!-- 다가오는 캠핑 -->
        <template v-else-if="tab === 'up'">
          <!-- 가족 모임방. 내 일정이 없어도 늘 보인다 → 초대받은 사람도 여기서 들어간다
               맨 위에 둔다: 맨 아래에 두면 캠핑을 추가할수록 밀려 내려가 찾기 어려워서 -->
          <RouterLink to="/web/family" class="family-btn">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <circle cx="9" cy="8" r="3" />
              <circle cx="17" cy="9" r="2.5" />
              <path d="M3 20c0-3.3 2.7-6 6-6s6 2.7 6 6M15 14.5c.6-.3 1.3-.5 2-.5 2.8 0 4.5 2.2 4.5 5" />
            </svg>
            <span class="ftext">
              <b>모임방</b>
              <small>함께 가는 사람을 초대하면 서로의 캠핑 일정과 안전 점검을 함께 볼 수 있어요</small>
            </span>
            <span class="farrow" aria-hidden="true">›</span>
          </RouterLink>

          <div class="sec">
            <h2>다가오는 캠핑</h2>
            <RouterLink to="/web/explore" class="find">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"><path d="M5 12h14M12 5v14" /></svg>새 캠핑장 찾기
            </RouterLink>
          </div>
          <p v-if="!upcoming.length" class="state">등록한 캠핑이 없습니다. 캠핑장 상세에서 '내 캠핑에 일정 등록'을 눌러 주세요.</p>
          <article v-for="(b, i) in upcoming" :key="b.id" class="card">
            <div class="status">
              <span class="dwrap">
                <span class="dday">{{ b.dday }}</span>
                <span class="dtext"><b>{{ b.left }}</b><span>내 캠핑 일정</span></span>
              </span>
              <span class="acts">
                <RouterLink v-if="b.campId" :to="`/web/booking-check?camp=${b.campId}&plan=${b.id}`" class="edit">예약 정보 확인 ›</RouterLink>
                <button type="button" class="del" :aria-label="`${b.campName} 일정 지우기`" @click="remove(b)">삭제</button>
              </span>
            </div>
            <div class="camp">
              <span class="photo" role="img" :aria-label="`${b.campName} 사진`">
                <img v-if="b.image" :src="b.image" :alt="b.campName" />
                <svg v-else width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="5" width="18" height="14" rx="2" /><circle cx="8.5" cy="10" r="1.5" /><path d="m21 16-5-5-8 8" /></svg>
              </span>
              <span class="cinfo">
                <RouterLink v-if="b.campId" :to="`/web/camps/${b.campId}`" class="cname">{{ b.campName }}</RouterLink>
                <span v-else class="cname">{{ b.campName }}</span>
                <span class="sub">{{ b.place }}</span>
                <span v-if="b.memo" class="sub">{{ b.memo }}</span>
              </span>
              <span v-if="b.score != null" class="badge" :class="GRADE_CLASS[b.grade] || 'safe'"><span>{{ GRADE_LABEL[b.grade] || '점수' }}</span><b>{{ b.score }}<small>점</small></b></span>
            </div>
            <div class="dates">
              <span><span class="k">체크인</span><b>{{ b.inDate }}</b></span>
              <span class="out"><span class="k">체크아웃 · {{ b.nights }}박</span><b>{{ b.outDate }}</b></span>
            </div>
            <div class="btns">
              <RouterLink v-if="b.campId" :to="`/web/camps/${b.campId}`">캠핑장 상세</RouterLink>
              <span v-else class="off">캠핑장 상세</span>
              <RouterLink to="/web/family">모임방 초대</RouterLink>
              <a v-if="b.resv" :href="b.resv" target="_blank" rel="noopener" @click="visit.mark({ campId: b.campId, campName: b.campName, planId: b.id })">예약 사이트 ↗</a>
              <span v-else class="off">예약 사이트 없음</span>
            </div>
            <div class="check">
              <button type="button" class="chead" :aria-expanded="!!open[i]" @click="toggle(i)">
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3 4 6v6c0 4.4 3.4 8.2 8 9 4.6-.8 8-4.6 8-9V6z" /><path d="M9 12l2 2 4-4" /></svg>
                <b>캠핑 전 안전 체크</b>
                <span class="csum">{{ b.risk }}</span>
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" :style="{ transform: open[i] ? 'rotate(180deg)' : 'none' }"><path d="m6 9 6 6 6-6" /></svg>
              </button>
              <div v-if="open[i]" class="cbody">
                <div class="cells">
                  <span><span class="k">캠핑 날 날씨</span><b>{{ b.weather || '확인 중' }}</b></span>
                  <span><span class="k">주의할 위험</span><b :class="{ warn: hasRisk(b) }">{{ b.risk || '확인 중' }}</b></span>
                  <span><span class="k">가까운 응급실</span><b>{{ b.er != null ? `${b.erApprox ? '약 ' : ''}${b.er}분` : '정보 없음' }}</b></span>
                  <span><span class="k">가까운 소방서</span><b>{{ b.fire != null ? `약 ${b.fire}분` : '정보 없음' }}</b></span>
                </div>
                <RouterLink :to="`/web/checklist/${b.id}`" class="listlink">
                  <span class="lt">출발 준비</span><span class="ls">특보 · 날씨 · 준비물 확인하기 ›</span>
                </RouterLink>
                <div class="tools">
                  <RouterLink :to="b.campId ? `/web/nearby?camp=${b.campId}` : '/web/nearby'" class="main-tool"><span aria-hidden="true">📍</span>주변 안전시설 · 길찾기</RouterLink>
                  <RouterLink :to="METAVERSE_PATH" class="sub-tool"><span aria-hidden="true">🐢</span>메타버스 안전 탐험</RouterLink>
                  <RouterLink :to="DISASTER_PATH" class="sub-tool"><span aria-hidden="true">🌊</span>3D 재난 대피 지도</RouterLink>
                </div>
              </div>
            </div>
          </article>

          <!-- 가족 캠핑: 가족방 사람이 등록한 캠핑 (보기만 — 삭제·예약 정보 확인 없음) -->
          <template v-if="familyCards.length || familyError">
            <div class="sec"><h2>모임방 캠핑</h2></div>
            <p v-if="familyError" class="state">{{ familyError }} <button type="button" class="link" @click="loadFamilyPlans">다시 시도</button></p>
            <article v-for="b in familyCards" :key="`f${b.id}`" class="card">
              <div class="status">
                <span class="dwrap">
                  <span class="dday">{{ b.dday }}</span>
                  <span class="dtext"><b>{{ b.ownerName }}님의 캠핑</b><span>모임방에서 공유</span></span>
                </span>
              </div>
              <div class="camp">
                <span class="photo" role="img" :aria-label="`${b.campName} 사진`">
                  <img v-if="b.image" :src="b.image" :alt="b.campName" />
                  <svg v-else width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="5" width="18" height="14" rx="2" /><circle cx="8.5" cy="10" r="1.5" /><path d="m21 16-5-5-8 8" /></svg>
                </span>
                <span class="cinfo">
                  <RouterLink v-if="b.campId" :to="`/web/camps/${b.campId}`" class="cname">{{ b.campName }}</RouterLink>
                  <span v-else class="cname">{{ b.campName }}</span>
                  <span class="sub">{{ b.place }}</span>
                  <span v-if="b.memo" class="sub">{{ b.memo }}</span>
                </span>
                <span v-if="b.score != null" class="badge" :class="GRADE_CLASS[b.grade] || 'safe'"><span>{{ GRADE_LABEL[b.grade] || '점수' }}</span><b>{{ b.score }}<small>점</small></b></span>
              </div>
              <div class="dates">
                <span><span class="k">체크인</span><b>{{ b.inDate }}</b></span>
                <span class="out"><span class="k">체크아웃 · {{ b.nights }}박</span><b>{{ b.outDate }}</b></span>
              </div>
              <!-- 내 카드의 "캠핑 전 안전 체크" 상자와 같은 모양 (펼치기 없이 바로 보임) -->
              <div class="check">
                <div class="cbody fam">
                  <RouterLink :to="`/web/checklist/${b.id}`" class="listlink">
                    <span class="lt">출발 준비</span><span class="ls">특보 · 날씨 · 준비물 같이 보기 ›</span>
                  </RouterLink>
                  <div class="tools">
                    <RouterLink :to="b.campId ? `/web/nearby?camp=${b.campId}` : '/web/nearby'" class="main-tool"><span aria-hidden="true">📍</span>주변 안전시설 · 길찾기</RouterLink>
                    <RouterLink :to="METAVERSE_PATH" class="sub-tool"><span aria-hidden="true">🐢</span>메타버스 안전 탐험</RouterLink>
                    <RouterLink :to="DISASTER_PATH" class="sub-tool"><span aria-hidden="true">🌊</span>3D 재난 대피 지도</RouterLink>
                  </div>
                </div>
              </div>
            </article>
          </template>
        </template>

        <!-- 지난 캠핑 -->
        <template v-else>
          <div class="sec"><h2>지난 캠핑</h2></div>
          <p v-if="!past.length" class="state">지난 캠핑이 아직 없어요.</p>
          <p v-else-if="reviewError" class="state">{{ reviewError }} <button type="button" class="link" @click="loadReviews">다시 시도</button></p>
          <article v-for="p in past" :key="p.id" class="pcard">
            <div class="phead">
              <!-- 사진: 후기 첫 사진 → 캠핑장 사진 순 -->
              <span class="pphoto" role="img" :aria-label="`${p.campName} 사진`">
                <img v-if="reviews[p.id]?.photos[0]?.url || p.image" :src="reviews[p.id]?.photos[0]?.url || p.image" :alt="p.campName" />
              </span>
              <div class="pinfo">
                <RouterLink v-if="p.campId" :to="`/web/camps/${p.campId}`" class="pname">{{ p.campName }}</RouterLink>
                <span v-else class="pname">{{ p.campName }}</span>
                <span class="sub">{{ p.inDate }} – {{ p.outDate }}<template v-if="p.memo"> · {{ p.memo }}</template></span>
              </div>
              <span class="pacts">
                <button type="button" class="review" :class="{ done: reviews[p.id] }" :disabled="!!reviewError" @click="openReview(p)">{{ reviews[p.id] ? '수정하기' : '후기 쓰기' }}</button>
                <button type="button" class="del pdel" :aria-label="`${p.campName} 일정 지우기`" @click="remove(p)">삭제</button>
              </span>
            </div>
            <!-- 작성한 후기: 사진(위) → 글 → 작성 날짜 -->
            <section v-if="reviews[p.id]" class="myreview" :aria-label="`${p.campName} 내 후기`">
              <div v-if="reviews[p.id].photos.length" class="rphotos">
                <button v-for="(ph, k) in reviews[p.id].photos" :key="ph.id" type="button" class="rphoto" :aria-label="`후기 사진 ${k + 1} 크게 보기`" @click="bigPhoto = ph.url">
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
          </article>
        </template>
      </div>
    </main>
    <WebConfirmModal :open="!!target" title="이 일정을 지울까요?" :text="target ? `'${target.campName}' 일정이 내 캠핑에서 사라져요.
실제 예약 사이트의 예약은 취소되지 않아요.` : ''"
      confirm-label="삭제" :busy="removing" @confirm="confirmRemove" @cancel="target = null" />
    <WebReviewModal :open="!!reviewTarget" :camp-name="reviewTarget?.campName || ''"
      :sub="reviewTarget ? `${reviewTarget.inDate} – ${reviewTarget.outDate}` : ''"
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
.banner {
  position: relative;
  background: var(--web-green);
  overflow: hidden;
}
.banner img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center 60%;
}
.shade {
  position: absolute;
  inset: 0;
  background: linear-gradient(90deg, rgba(12, 31, 9, 0.82) 0%, rgba(12, 31, 9, 0.55) 45%, rgba(12, 31, 9, 0.25) 100%);
}
.inner {
  position: relative;
  max-width: 1280px;
  margin: 0 auto;
  padding: 48px 80px 0;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.inner h1 {
  margin: 0;
  color: var(--web-white);
  font-size: 36px;
  font-weight: 800;
  letter-spacing: -0.8px;
}
.tabs {
  margin-top: 22px;
  display: flex;
  gap: 28px;
}
.tabs button {
  height: 52px;
  padding: 0 2px;
  border: 0;
  border-bottom: 4px solid transparent;
  background: none;
  color: rgba(255, 255, 255, 0.75);
  font-family: inherit;
  font-size: 17px;
  font-weight: 500;
  cursor: pointer;
}
.tabs button span {
  margin-left: 4px;
  padding: 1px 8px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.16);
  color: var(--web-white);
  font-size: 13px;
}
.tabs button.on {
  border-bottom-color: var(--web-white);
  color: var(--web-white);
  font-weight: 800;
}
.tabs button.on span {
  background: var(--web-white);
  color: var(--web-green);
  font-weight: 800;
}
.main {
  background: var(--web-bg-booking);
}
.col {
  max-width: 860px;
  margin: 0 auto;
  padding: 40px 20px 80px;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  gap: 20px;
}
.empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 16px;
  padding: 40px 0;
  color: var(--web-text-sub);
}
.btn {
  height: 48px;
  padding: 0 28px;
  border-radius: 12px;
  background: var(--web-green);
  color: var(--web-white);
  font-weight: 700;
  display: flex;
  align-items: center;
}
.state {
  margin: 0;
  font-size: 15px;
  color: var(--web-text-sub);
}
.link {
  border: 0;
  background: none;
  color: var(--web-link-blue);
  font: inherit;
  cursor: pointer;
  text-decoration: underline;
}
.family-btn {
  padding: 18px 22px;
  border: 1px solid var(--web-border-card);
  border-radius: 18px;
  background: var(--web-bg);
  color: var(--web-text);
  display: flex;
  align-items: center;
  gap: 14px;
}
.family-btn .ftext {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.family-btn b {
  font-size: 17px;
}
.family-btn small {
  font-size: 14px;
  color: var(--web-text-sub);
}
.family-btn .farrow {
  font-size: 22px;
  color: var(--web-arrow);
}
.sec {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.sec h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 800;
}
.find {
  height: 44px;
  padding: 0 16px;
  border-radius: 10px;
  border: 1px solid var(--web-line-panel);
  background: var(--web-bg);
  color: var(--web-text);
  font-size: 15px;
  display: flex;
  align-items: center;
  gap: 6px;
}
.find svg {
  color: var(--web-green);
}
.card {
  margin-bottom: 4px;
  padding: 22px 24px 24px;
  background: var(--web-bg);
  border: 1px solid var(--web-border-card);
  border-radius: 18px;
  box-shadow: 0 2px 10px rgba(28, 29, 27, 0.05);
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.status {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}
.dwrap {
  display: flex;
  align-items: center;
  gap: 14px;
}
.dday {
  height: 48px;
  padding: 0 16px;
  border-radius: 14px;
  background: var(--web-green);
  color: var(--web-white);
  font-size: 26px;
  font-weight: 900;
  letter-spacing: -0.5px;
  display: flex;
  align-items: center;
}
.dtext {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.dtext b {
  font-size: 17px;
}
.dtext span {
  font-size: 13px;
  font-weight: 600;
  color: var(--web-grade-safe);
}
.acts {
  display: flex;
  align-items: center;
  gap: 14px;
}
.del {
  padding: 0;
  border: 0;
  background: none;
  font-family: inherit;
  font-size: 14px;
  color: var(--web-text-sub);
  text-decoration: underline;
  text-underline-offset: 3px;
  cursor: pointer;
}
.del:hover {
  color: var(--web-terracotta);
}
.pdel {
  font-size: 14px;
}
.edit {
  font-size: 14px;
  font-weight: 700;
  color: var(--web-green);
  white-space: nowrap;
}
.camp {
  padding-top: 18px;
  border-top: 1px solid var(--web-line-card);
  display: flex;
  align-items: center;
  gap: 16px;
}
.photo {
  flex: 0 0 88px;
  height: 88px;
  border-radius: 12px;
  background: var(--web-photo-empty);
  color: var(--web-text-faint);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.photo img,
.pphoto img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.cinfo {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.cname {
  font-size: 20px;
  font-weight: 800;
  letter-spacing: -0.4px;
  color: var(--web-text);
}
.sub {
  font-size: 14px;
  color: var(--web-text-sub);
}
.badge {
  flex: 0 0 auto;
  width: 68px;
  height: 68px;
  border-radius: 16px;
  color: var(--web-white);
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.25);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 1px;
}
.badge.safe { background: var(--web-grade-safe); }
.badge.mid { background: var(--web-grade-caution); }
.badge.warn { background: var(--web-grade-danger); }
.badge span {
  font-size: 12px;
  font-weight: 700;
}
.badge b {
  font-size: 24px;
  line-height: 1;
  font-weight: 900;
  letter-spacing: -0.8px;
}
.badge small {
  font-size: 12px;
  font-weight: 800;
}
.dates {
  display: grid;
  grid-template-columns: 1fr 1fr;
}
.dates > span {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.dates .out {
  padding-left: 24px;
  border-left: 1px solid var(--web-border-card);
}
.k {
  font-size: 13px;
  color: var(--web-text-faint);
}
.dates b {
  font-size: 17px;
  font-weight: 600;
}
.btns {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}
.btns > * {
  height: 48px;
  border-radius: 12px;
  background: var(--web-bg-chip);
  color: var(--web-text);
  font-size: 15px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}
.btns .off {
  color: var(--web-text-faint);
}
.check {
  border-radius: 14px;
  background: var(--web-bg-check);
  overflow: hidden;
}
.chead {
  width: 100%;
  padding: 16px 18px;
  border: 0;
  background: transparent;
  display: flex;
  align-items: center;
  gap: 10px;
  text-align: left;
  cursor: pointer;
  font-family: inherit;
  color: var(--web-text);
}
.chead svg:first-child {
  color: var(--web-green);
}
.chead b {
  font-size: 15px;
}
.csum {
  margin-left: auto;
  font-size: 13px;
  color: var(--web-text-sub);
}
.cbody {
  padding: 0 18px 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.cbody.fam {
  padding-top: 18px; /* 가족 카드는 위 머리 줄(펼치기 버튼)이 없어서 위 여백을 준다 */
}
.cells {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
}
.cells > span {
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--web-bg);
  display: flex;
  flex-direction: column;
  gap: 3px;
}
.cells .k {
  font-size: 12px;
}
.cells b {
  font-size: 14px;
}
.cells b.warn {
  color: var(--web-grade-danger-fg);
}
.listlink {
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--web-bg);
  color: var(--web-text);
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 14px;
}
.listlink.dis {
  pointer-events: none;
}
.lt {
  font-weight: 700;
}
.ls {
  margin-left: auto;
  color: var(--web-text-sub);
}
.tools {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}
.tools > * {
  height: 46px;
  border-radius: 10px;
  font-size: 14px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}
.tools span[aria-hidden] {
  font-size: 18px;
  line-height: 1;
}
.main-tool {
  background: var(--web-green-deep);
  color: var(--web-white);
}
.sub-tool,
.off-tool {
  background: var(--web-bg);
  border: 1px solid var(--web-border-btn);
  color: var(--web-text);
}
.off-tool {
  color: var(--web-text-faint);
}
.pcard {
  padding: 18px 20px;
  background: var(--web-bg);
  border: 1px solid var(--web-line);
  border-radius: 16px;
}
.phead {
  display: flex;
  align-items: center;
  gap: 18px;
  flex-wrap: wrap;
}
.pacts {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 18px;
}
/* 작성한 후기 (카드 안에 펼쳐짐) */
.myreview {
  margin-top: 18px;
  padding-top: 18px;
  border-top: 1px solid var(--web-line);
}
.rphotos {
  margin-bottom: 14px;
  padding-bottom: 4px;
  display: flex;
  gap: 8px;
  overflow-x: auto;
}
.rphoto {
  flex: 0 0 auto;
  width: 132px;
  height: 100px;
  padding: 0;
  border: 0;
  border-radius: 10px;
  background: var(--web-photo-empty);
  overflow: hidden;
  cursor: zoom-in;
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
  line-height: 1.7;
  color: var(--web-text);
  white-space: pre-wrap;
  word-break: break-word;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
  line-clamp: 3;
  overflow: hidden;
}
.rtext.open {
  display: block;
  -webkit-line-clamp: unset;
  line-clamp: unset;
}
.rfoot {
  margin-top: 8px;
  display: flex;
  align-items: center;
}
.more {
  padding: 0;
  border: 0;
  background: none;
  font-family: inherit;
  font-size: 13px;
  color: var(--web-text-sub);
  text-decoration: underline;
  cursor: pointer;
}
.written {
  margin-left: auto;
  font-size: 12px;
  color: var(--web-text-mute);
}
.lightbox {
  position: fixed;
  inset: 0;
  z-index: 60;
  padding: 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.85);
  cursor: zoom-out;
}
.lightbox img {
  max-width: 100%;
  max-height: 100%;
  border-radius: 8px;
}
.pphoto {
  flex: 0 0 96px;
  height: 72px;
  border-radius: 10px;
  background: var(--web-photo-empty);
  overflow: hidden;
}
.pinfo {
  flex: 999 1 300px;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.pname {
  font-size: 18px;
  font-weight: 800;
  color: var(--web-text);
}
.review {
  height: 44px;
  padding: 0 18px;
  border: 0;
  border-radius: 10px;
  background: var(--web-green);
  color: var(--web-white);
  font-family: inherit;
  font-size: 15px;
  font-weight: 700;
  display: flex;
  align-items: center;
  cursor: pointer;
}
/* 후기를 쓴 뒤에는 테두리 버튼으로 (수정) */
.review.done {
  border: 1px solid var(--web-green);
  background: var(--web-bg);
  color: var(--web-green);
}
/* 후기 목록을 못 받았으면 덮어쓰지 않게 잠근다 */
.review:disabled {
  opacity: 0.4;
  cursor: default;
}
</style>
