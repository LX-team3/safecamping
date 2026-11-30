// 차박 판정 화면에서 같이 쓰는 값 (판정 색·문구, 거리 표시)
// 차박 화면(앱 MobileChabakView · MobileChabakMap, 웹 WebCarPanel · WebChabakDetailPanel)의 안내 문구와 기준 숫자는 이 파일 한 곳에서 고친다

// ---- 안내 문구 ----
export const CHABAK_MSG = {
  noGeolocation: '이 브라우저는 위치 찾기를 지원하지 않아요.',
  noLocationPermission: '위치 권한이 없어 내 위치를 찾지 못했어요.',
  verdictFailed: '판정을 불러오지 못했어요.',
  needDates: '체크인·체크아웃 날짜를 골라 주세요.',
  pastDate: '지난 날짜는 고를 수 없습니다.',
  checkoutAfterCheckin: '체크아웃은 체크인 다음 날부터 고를 수 있습니다.',
}
// 판정 범위 (지금 인제군뿐 — 읍·면은 데이터에 없음). 내 캠핑에 등록할 때 장소 이름으로 쓴다
export const CHABAK_PLACE = '강원 인제군'
// 지번 이름을 못 만들 때 쓰는 이름
export const CHABAK_DEFAULT_NAME = '차박지'
// 자리 종류 이름 (웹 차박지 상세)
export const KIND_LABEL = { camp: '등록 야영장', open: '차박 후보지', point: '지도에서 찍은 자리' }

// ---- 안전점수 등급 기준 (서버 CampService.gradeOf 와 같은 값: 안전 70↑ · 주의 40↑ · 그 아래 위험) ----
export const GRADE_MIN = { safe: 70, caution: 40 }
// 웹 차박 화면의 등급 이름 (웹 탐색과 같은 말: 안심 · 보통 · 유의)
export const WEB_GRADE_LABEL = { safe: '안심', caution: '보통', danger: '유의', unknown: '점수 없음' }

// ---- 지도 ----
export const INJE_ZOOM = 10 // 인제군 전체가 보이는 카카오 지도 확대 단계
// 내 위치 받기: 정확하게 · 8초까지 기다림 · 1분 안에 받은 위치는 다시 씀
export const GEO_OPTIONS = { enableHighAccuracy: true, timeout: 8000, maximumAge: 60000 }

// ---- 차로 걸리는 시간 어림 (서버 ChabakService 의 ROAD_DETOUR · CAR_KMH · MIN_DRIVE_MIN 과 같은 값) ----
export const ROAD_DETOUR = 1.4 // 직선거리 → 실제 길 (굽은 길 보정)
export const CAR_KMH = 45 // 평균 차 속도 (시속 km)
export const MIN_DRIVE_MIN = 1 // 아무리 가까워도 1분
const MIN_PER_HOUR = 60
const M_PER_KM = 1000
// 판정 4단계는 서버 GET /api/chabak/verdict 의 verdict 값 그대로 (server/CLAUDE.md)
// 색은 styles/tokens.css 의 --color-verdict-* 변수 (화면은 var(), 카카오 지도는 verdictColor() 로 읽음)
export const VERDICT = {
  불가: { colorVar: '--color-verdict-no', title: '차박 불가' },
  주의: { colorVar: '--color-verdict-caution', title: '확인 필요' },
  '제한 없음': { colorVar: '--color-verdict-open', title: '공공데이터상 제한 없음' },
  '야영 가능': { colorVar: '--color-verdict-camp', title: '등록된 야영장' },
}

// 카카오 지도 다각형은 CSS 변수를 못 읽어서, 변수에 들어 있는 실제 색 값을 꺼내 준다
export function verdictColor(verdict) {
  const name = VERDICT[verdict]?.colorVar ?? '--color-text-sub'
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim()
}

// 차박 지도 레이어 — 서버 GET /api/chabak/layer?type=, "차박지 필터" 시트에서 켜고 끈다
//  - section 'go'   갈 수 있는 곳 (점): 처음부터 켬 (on: true). "안전점수" 필터가 적용됨
//  - section 'avoid' 피해야 할 곳 (면, zone): 처음엔 꺼 둠 — 켜면 지도가 빨갛게 덮여 갈 수 있는 곳이 안 보여서
//    구역 이름에 "구역"을 붙인 이유: 판정 단계 전체가 아니라 데이터로 보여 줄 수 있는 구역만 보이기 때문
//    (예: 주의 구역을 켜도 사유지·급경사 같은 필지별 주의는 안 나온다 → 정확한 판정은 지도를 눌러서)
export const LAYER_CHIPS = [
  // note: 한 줄 설명
  { type: 'open', section: 'go', on: true, label: '차박 후보지', verdict: '제한 없음',
    note: '공공데이터상 제한 없는 국공유 공터 · 합법 보증은 아니에요' },
  { type: 'camp', section: 'go', on: true, label: '등록 야영장', verdict: '야영 가능',
    note: '등록된 야영장 · 점을 누르면 판정을 볼 수 있어요' },
  { type: 'no', section: 'avoid', on: false, zone: true, label: '불가 구역', verdict: '불가',
    note: '국립공원 · 산림유전자원보호구역 등 · 구역 밖도 불가일 수 있어요' },
  { type: 'caution', section: 'avoid', on: false, zone: true, label: '주의 구역', verdict: '주의',
    note: '하천 · 산림보호구역 등 · 사유지 · 급경사는 지도를 눌러야 보여요' },
]

// "안전점수" 필터 (차박 후보지 · 등록 야영장의 안전점수로 거름). 기준은 캠핑장 등급과 같음 (안전 70↑ · 주의 40↑)
// min 이 있으면 점수가 그 이상인 곳만 (점수가 없는 곳은 '전체'에서만 보임)
export const SAFETY_FILTERS = [
  { key: 'all', label: '전체', min: null, colorVar: null },
  { key: 'caution', label: '위험 제외', min: GRADE_MIN.caution, colorVar: '--color-caution' }, // 주의 + 안전. 점 색 = 주의 주황
  { key: 'safe', label: '안전만', min: GRADE_MIN.safe, colorVar: '--color-green' }, // 점 색 = 안전 초록 (캠핑장 등급 배지와 같은 색)
]

// 안전점수 (캠핑장 안전점수와 같은 등급·이름) — 서버 GET /api/chabak/score
export const GRADE_LABEL = { safe: '안전', caution: '주의', danger: '위험', unknown: '-' }
// 점수 근거 줄 이름 (raw.score_weights.facility_type)
export const SCORE_LABEL = {
  er: '응급실', fire: '소방서', police: '지구대', store: '편의점', toilet: '공중화장실',
  pharmacy: '약국', cctv: 'CCTV', light: '보안등', house: '인근 주택',
}

// 처음 화면·"인제군으로 이동" 때 보여 줄 위치 (판정 범위가 지금 인제군뿐)
export const INJE_CENTER = { lat: 38.07, lng: 128.25 }

// 카카오 키가 없을 때 눌러 볼 시연 지점 (노션 '혼박 차박 판정' 페이지의 시연 후보)
export const DEMO_POINTS = [
  { label: '불가 · 설악산 국립공원', lat: 38.128712, lng: 128.422383 },
  { label: '불가 · 상남천 하천', lat: 37.873166, lng: 128.27298 },
  { label: '주의 · 주차장', lat: 38.069826, lng: 128.174655 },
  { label: '주의 · 개인 밭', lat: 38.073123, lng: 128.176086 },
  { label: '제한 없음 · 국유 공터', lat: 38.078121, lng: 128.324378 },
]

// 차로 걸리는 시간(분) 어림: 직선거리 × ROAD_DETOUR ÷ 시속 CAR_KMH, 최소 MIN_DRIVE_MIN 분
// 서버 ChabakService.driveMin · merge_to_public.sql 의 pg_temp.drive_min 과 같은 식 (실제 길찾기 시간 아님)
export function driveMinOf(km) {
  if (km == null) return null
  return Math.max(MIN_DRIVE_MIN, Math.ceil(((km * ROAD_DETOUR) / CAR_KMH) * MIN_PER_HOUR))
}

// 850 → "850m", 10360 → "10.4km"
export function distanceText(m) {
  if (m == null) return ''
  return m < M_PER_KM ? `${Math.round(m)}m` : `${(m / M_PER_KM).toFixed(1)}km`
}
