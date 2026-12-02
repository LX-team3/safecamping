import { ref, computed } from 'vue'
import { defineStore } from 'pinia'
import { useAuthStore } from '@/stores/auth'
import { api } from '@/utils/api'
import {
  answerTags, clearLegacySaved, computeResult, isReady, loadLegacySaved, summarizeResult,
} from '@/utils/webSurvey'

// 1분 진단. 질문·결과 계산은 웹과 같은 utils/webSurvey.js 를 쓴다 (웹·앱이 항상 같은 질문)
// 두 가지를 따로 둔다 (2026-12-01 서버 저장으로 바꿈)
//   answers : 지금 쓰는 답 — 진단을 마치면 바로 바뀐다. 지도 "내 유형 점수" · 추천이 읽는다. 이 브라우저 탭(sessionStorage)에 둔다
//   saved   : 서버에 저장한 결과 { answers, result, savedAt } — "결과 저장" 버튼을 눌러야 바뀐다 (GET · PUT /api/member/survey)
//             다른 기기에서도 보인다. 내 정보 "내 유형"이 이것을 보여 준다
// 로그인하면 서버 값을 한 번 받아 오고, 탭에 답이 없으면 저장한 답을 지금 답으로 쓴다
const KEY = 'survey-answers'

function readSession() {
  try {
    return JSON.parse(sessionStorage.getItem(KEY)) ?? null
  } catch {
    return null // 개인 정보 보호 모드 등으로 저장소를 못 쓸 때
  }
}
function writeSession(value) {
  try {
    if (value) sessionStorage.setItem(KEY, JSON.stringify(value))
    else sessionStorage.removeItem(KEY)
  } catch {
    // 저장 못 해도 화면은 그대로 쓸 수 있다
  }
}

// 예전(서버 5문항) 형식의 답이 탭에 남아 있으면 새 질문과 맞지 않으니 버린다
const isCurrent = (a) => !!a && Array.isArray(a.who) && 'site' in a

export const useSurveyStore = defineStore('survey', () => {
  const auth = useAuthStore()
  // { who[], kid, site, season, exp, car, q5, q6, q7 } 또는 null
  const answers = ref(isCurrent(readSession()) ? readSession() : null)
  // 서버에 저장한 결과 또는 null
  const saved = ref(null)
  let loadedFor = null // 서버 값을 받아 온 회원 id (화면마다 다시 부르지 않게)
  let loading = null // 받아 오는 중인 요청 (여러 화면이 동시에 불러도 한 번만)

  const done = computed(() => answers.value !== null)

  // 지도 "내 유형 점수"(응급실 가산점) 켜짐. 진단을 마치면 켜진다 (팀 결정). 화면 사이에서만 기억하고 새로 열면 다시 켜짐
  const bonusOn = ref(true)

  // 로그인했으면 서버에 저장한 결과를 받아 온다 (회원마다 한 번)
  async function load(isLoggedIn) {
    if (!isLoggedIn || !auth.member) return
    const id = auth.member.id
    if (loadedFor === id) return
    if (!loading) loading = fetchSaved(id).finally(() => (loading = null))
    return loading
  }
  async function fetchSaved(id) {
    let got
    try {
      got = (await api('/api/member/survey')) ?? (await moveLegacy(id))
    } catch {
      return // 서버를 못 부르면 지금 답만으로 쓴다 (loadedFor 를 비워 둬서 다음 화면에서 다시 시도)
    }
    if (auth.member?.id !== id) return // 받는 사이 로그아웃 · 다른 계정
    saved.value = got
    loadedFor = id
    if (!answers.value && got?.answers && isCurrent(got.answers)) answers.value = got.answers
  }
  // 서버 저장 전(브라우저 localStorage)에 저장해 둔 결과가 있으면 한 번만 서버로 옮긴다. 실패하면 다음에 다시 시도
  async function moveLegacy(id) {
    const old = loadLegacySaved(id)
    if (!old?.answers || !isCurrent(old.answers) || !isReady(old.answers)) {
      clearLegacySaved(id)
      return null
    }
    try {
      const got = await put(old.answers)
      clearLegacySaved(id)
      return got
    } catch {
      return null
    }
  }
  const put = (A) => api('/api/member/survey', { method: 'put', body: { answers: A, result: summarizeResult(computeResult(A)) } })

  // 진단을 마쳤을 때: 지금 답만 바꾼다 (서버 저장은 "결과 저장" 버튼 → saveResult)
  function save(value) {
    answers.value = value
    bonusOn.value = true // 진단을 마치면 지도 "내 유형 점수"를 켠다
    writeSession(value)
  }

  // "결과 저장" 버튼: 서버에 답 + 결과 유형을 저장한다 (로그인한 사람만, 이미 있으면 덮어씀). 실패하면 서버 문구로 Error
  async function saveResult(value) {
    const got = await put(value)
    saved.value = got
    loadedFor = auth.member?.id ?? null
    return got
  }

  // 로그아웃할 때: 다음 사람에게 이전 사람의 답 · 결과가 보이지 않게 (서버에 저장한 것은 그대로)
  function reset() {
    answers.value = null
    saved.value = null
    loadedFor = null
    writeSession(null)
  }

  // 내 정보 카드에 쓸 요약 (예: 아이 동반 · 어린이 · 오토캠핑 텐트 · 여름 · 첫 캠핑 · 차량 대피)
  const summary = computed(() => (answers.value ? answerTags(answers.value).join(' · ') : ''))

  // AI 브리핑에 보낼 진단 (utils/campBrief.js 의 briefSurveyOf · buildBriefLines 가 { answers, weak } 를 읽는다)
  // 저장한 결과가 먼저, 없으면 지금 답으로 계산
  const briefSource = computed(() => {
    if (saved.value) return { answers: saved.value.answers, weak: saved.value.result.weak }
    if (answers.value && isReady(answers.value)) return { answers: answers.value, weak: computeResult(answers.value).weak }
    return null
  })

  return { answers, saved, done, summary, briefSource, bonusOn, load, save, saveResult, reset }
})
