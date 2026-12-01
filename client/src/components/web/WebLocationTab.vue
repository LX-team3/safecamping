<script setup>
// 웹 모임방 · 위치 탭. 모바일 위치 탭(components/mobile/MobileLocationTab.vue)과 같은 동작 · 같은 지도 모양
//   (제목 없이 지도만, 왼쪽 위 "시연용 위치", 오른쪽 위 동그란 내 위치 버튼)
//   같은 store(stores/family.js) · 같은 API(/api/family/locations) · 같은 시연용 자리(utils/familyColor.js 의 demoSpot)
//   → 웹에서 동의한 사람은 앱에서도 바로 지도로 보이고, 같은 사람은 웹 · 앱 어디서 봐도 같은 자리 · 같은 색이다
// 내 위치는 지금 **시연용 위치**를 저장한다 (실제 GPS 아님) → 지도에 "시연용 위치" 표시
// 동의 여부: "위치 목록에 내(me) 줄이 있는가". 동의하기 전에는 지도를 만들지 않고 회색 칸 가운데에 동의 안내를 띄운다
// 탭을 열어 둔 동안 30초마다 가족 위치를 다시 불러온다 (새로 들어온 가족도 보이게)
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useFamilyStore } from '@/stores/family'
import { fitPoints, keepMapSized, loadKakaoMap } from '@/utils/kakaoMap'
import { demoSpot, familyColor } from '@/utils/familyColor'

const family = useFamilyStore()

const agreed = ref(null) // null = 묻는 중, true = 지도 보여 줌, false = 동의 전
const asking = ref(false) // 동의 안내창에 [동의 안 함] 버튼까지 보일지
const busy = ref(false) // 저장 · 불러오는 중 (버튼 두 번 눌림 방지)
const error = ref('')

const POLL_MS = 30000 // 모바일과 같은 간격. 너무 짧으면 서버 부담, 길면 새로 온 사람이 늦게 보인다
let pollTimer = null

onMounted(async () => {
  try {
    await family.fetchLocations()
  } catch (e) {
    error.value = e.message
    return
  }
  agreed.value = family.locations.some((l) => l.me)
  asking.value = !agreed.value
  if (agreed.value) {
    await nextTick() // 지도 칸(v-if)이 그려진 뒤에 지도를 만든다
    startMap()
  }
})

// 나의 방 순번(1부터) = 구성원 목록에서 몇 번째인가 + 1 (서버 위치 목록의 seq 와 같은 번호)
function mySeq() {
  return family.room.members.findIndex((m) => m.me) + 1
}

// 내 위치(시연용 자리)를 저장하고 가족 위치를 다시 받는다
async function saveMine() {
  const spot = demoSpot(mySeq())
  await family.saveMyLocation(spot)
  await family.fetchLocations()
  return spot
}

async function agree() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await saveMine()
  } catch (e) {
    error.value = e.message
    return
  } finally {
    busy.value = false
  }
  agreed.value = true
  asking.value = false
  await nextTick()
  startMap()
}

function decline() {
  asking.value = false
}

// 처음 지도 중심 = 시연용 기준점. 마커를 찍은 뒤 fitPoints 가 모두 보이게 다시 맞춘다
const DEFAULT_CENTER = demoSpot(1)

const el = ref(null)
const mode = ref('loading') // loading → kakao | nokey | error

let kakao = null
let map = null
let stopSizing = null
let drawn = []

async function startMap() {
  mode.value = 'loading'
  try {
    kakao = await loadKakaoMap()
  } catch {
    mode.value = 'error'
    return
  }
  if (!el.value) return // 불러오는 사이 다른 탭으로 갔으면 그리지 않는다
  if (!kakao) {
    mode.value = 'nokey'
    return
  }
  mode.value = 'kakao'
  map = new kakao.maps.Map(el.value, {
    center: new kakao.maps.LatLng(DEFAULT_CENTER.lat, DEFAULT_CENTER.lng),
    level: 5,
  })
  stopSizing = keepMapSized(map, el.value) // 창 크기가 바뀌어도 지도가 칸에 맞게
  draw(true)
  pollTimer = setInterval(poll, POLL_MS)
}

// 30초마다 위치만 다시 받아 마커를 새로 찍는다. 보던 범위는 그대로 둔다. 실패해도 다음 차례에 다시 받는다
async function poll() {
  if (!map || busy.value) return
  try {
    await family.fetchLocations()
    draw(false)
  } catch {
    // 다음 차례에 다시 시도
  }
}

function clearMap() {
  clearInterval(pollTimer)
  pollTimer = null
  stopSizing?.()
  stopSizing = null
  drawn.forEach((o) => o.setMap(null))
  drawn = []
  map = null
}
onBeforeUnmount(clearMap)

// 내 위치 찍기: 저장 → 다시 찍기 → 내 자리로 지도 이동
async function locate() {
  if (!map || busy.value) return
  busy.value = true
  error.value = ''
  try {
    const spot = await saveMine()
    draw(false)
    map.setCenter(new kakao.maps.LatLng(spot.lat, spot.lng))
    if (map.getLevel() > 4) map.setLevel(4)
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

// fit: true 면 모든 사람이 보이게 범위를 맞춘다 (처음 한 번만)
function draw(fit) {
  if (!map) return
  drawn.forEach((o) => o.setMap(null)) // 이전 마커를 지우고 새로 찍는다
  drawn = family.locations.map(
    (p) => new kakao.maps.CustomOverlay({ map, position: new kakao.maps.LatLng(p.lat, p.lng), content: pinEl(p), zIndex: p.me ? 5 : 3 }),
  )
  // 패딩 [위, 오른쪽, 아래, 왼쪽]: 점 아래 이름표가 잘리지 않게 아래를 더 띄운다 / 3: 가까이 있으면 더 확대
  if (fit) fitPoints(kakao, map, family.locations, [50, 50, 80, 50], 3)
}

// 마커: 색 점 + 같은 색 이름표. 나는 크게 + 바깥 고리 (모임방 구성원 칩과 같은 색 · 모양)
// 이름은 textContent 로 넣는다 (회원 이름이 HTML 로 해석되지 않게)
function pinEl(person) {
  const wrap = document.createElement('div')
  wrap.className = person.me ? 'family-pin is-me' : 'family-pin'
  wrap.style.setProperty('--pin', familyColor(person.seq))
  const dot = document.createElement('i')
  dot.className = 'family-pin-dot'
  const label = document.createElement('span')
  label.className = 'family-pin-name'
  label.textContent = person.name
  wrap.append(dot, label)
  return wrap
}
</script>

<template>
  <div class="location-tab">
    <p v-if="error" class="err" role="alert">{{ error }}</p>

    <div class="map-box" :class="{ locked: !agreed }">
      <div v-if="agreed" ref="el" class="canvas" />
      <template v-if="agreed">
        <p v-if="mode === 'loading'" class="map-msg">지도를 불러오는 중...</p>
        <p v-else-if="mode === 'nokey'" class="map-msg">카카오 지도 키가 없어 지도를 보여 줄 수 없어요.</p>
        <p v-else-if="mode === 'error'" class="map-msg" role="alert">카카오 지도를 불러오지 못했어요.</p>
        <template v-if="mode === 'kakao'">
          <!-- 실제 GPS 가 아님을 알린다 (프로젝트 규칙: 실제 데이터가 아니면 더미임을 표시) -->
          <span class="demo-badge">시연용 위치</span>
          <!-- 내 위치 찍기: 지도 오른쪽 위 동그란 버튼 (모바일과 같은 아이콘) -->
          <button type="button" class="map-locate" :class="{ busy }" :title="busy ? '내 위치를 찍는 중' : '내 위치 찍기'"
            :aria-label="busy ? '내 위치를 찍는 중' : '내 위치 찍기'" :disabled="busy" @click="locate">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
              stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <circle cx="12" cy="12" r="7" />
              <circle cx="12" cy="12" r="2.5" fill="currentColor" />
              <path d="M12 2v3M12 19v3M2 12h3M19 12h3" />
            </svg>
          </button>
        </template>
      </template>

      <p v-else-if="agreed === null" class="map-msg">{{ error ? '' : '위치 공유 상태를 확인하는 중...' }}</p>
      <section v-else class="consent-card" :role="asking ? 'dialog' : undefined" aria-labelledby="web-consent-msg">
        <p v-if="asking" id="web-consent-msg">내 위치가 이 모임방 구성원에게 보여요.<br />위치 공유에 동의하시겠습니까?</p>
        <p v-else id="web-consent-msg">위치 공유에 동의하면<br />가족 위치를 볼 수 있어요.</p>
        <div class="consent-actions">
          <button v-if="asking" type="button" class="ghost" :disabled="busy" @click="decline">동의 안 함</button>
          <button type="button" class="primary" :disabled="busy" @click="agree">{{ busy ? '저장하는 중...' : '동의합니다' }}</button>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
/* 제목 · 카드 없이 지도만 (모바일 위치 탭과 같은 모양). 버튼 모양은 웹 모임방 화면(WebFamilyView)과 같게 */
.location-tab {
  margin-bottom: 16px;
}
.err {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--web-text-warn);
}
.primary,
.ghost {
  height: 46px;
  padding: 0 26px;
  border-radius: 999px;
  font-family: inherit;
  font-size: 15px;
  font-weight: 700;
  cursor: pointer;
}
.primary {
  border: 0;
  background: var(--web-green);
  color: var(--web-white);
}
.ghost {
  border: 1px solid var(--web-green);
  background: var(--web-bg);
  color: var(--web-green);
}
/* PC 는 화면이 넓어 지도를 크게. 너무 작은 창에서도 360px 은 유지 */
.map-box {
  position: relative;
  width: 100%;
  height: 60vh;
  min-height: 360px;
  max-height: 620px;
  border: 1px solid var(--web-line-panel);
  border-radius: 12px;
  overflow: hidden; /* 지도가 둥근 모서리 밖으로 나가지 않게 */
  background: var(--web-bg-map);
}
.map-box.locked {
  background: var(--web-photo);
}
.canvas {
  width: 100%;
  height: 100%;
  isolation: isolate; /* 지도 안쪽 z-index 가 화면의 다른 요소를 덮지 않게 */
}
.map-msg {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  margin: 0;
  padding: 0 20px;
  text-align: center;
  font-size: 14px;
  color: var(--web-text-sub);
}
.demo-badge {
  position: absolute;
  top: 20px;
  left: 14px;
  z-index: 1;
  padding: 4px 12px;
  border: 1px solid var(--web-line-panel);
  border-radius: 999px;
  background: var(--web-bg);
  color: var(--web-text-sub);
  font-size: 13px;
  font-weight: 600;
}
/* 지도 오른쪽 위 동그란 내 위치 버튼. 지도(.canvas)가 isolation 으로 가둬져 있어 z-index 1 이면 지도 위에 뜬다 */
.map-locate {
  position: absolute;
  top: 12px;
  right: 12px;
  z-index: 1;
  width: 42px;
  height: 42px;
  border: 1px solid var(--web-line-panel);
  border-radius: 50%;
  background: var(--web-bg);
  color: var(--web-text);
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  box-shadow: 0 2px 6px var(--web-line-panel);
}
/* 저장하는 동안 아이콘을 흐리게 ("누른 게 먹혔다") */
.map-locate.busy {
  color: var(--web-text-sub);
  cursor: wait;
}
/* 동의 전: 회색 칸 한가운데에 떠 있는 카드 */
.consent-card {
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  width: min(420px, 86%);
  padding: 28px 24px 22px;
  border-radius: 16px;
  background: var(--web-bg);
  box-shadow: 0 4px 16px var(--web-line-ghost);
  text-align: center;
}
.consent-card p {
  margin: 0 0 20px;
  font-size: 16px;
  line-height: 1.6;
  color: var(--web-text);
}
.consent-actions {
  display: flex;
  gap: 8px;
}
.consent-actions button {
  flex: 1;
  padding: 0 12px;
}

/* 마커는 자바스크립트로 만든 요소라 :deep 으로 스타일을 준다. --pin = 사람별 색 (구성원 칩과 같은 색) */
.map-box :deep(.family-pin) {
  position: relative;
}
.map-box :deep(.family-pin-dot) {
  display: block;
  width: 14px;
  height: 14px;
  border: 3px solid var(--web-white);
  border-radius: 50%;
  background: var(--pin);
  box-shadow: 0 0 8px 3px var(--web-white); /* 지도 위에서 점이 또렷하게 */
}
.map-box :deep(.family-pin.is-me .family-pin-dot) {
  width: 18px;
  height: 18px;
  box-shadow: 0 0 0 2px var(--pin), 0 0 8px 3px var(--web-white);
}
.map-box :deep(.family-pin-name) {
  position: absolute;
  top: calc(100% + 6px);
  left: 50%;
  transform: translateX(-50%);
  padding: 3px 10px;
  border-radius: 999px;
  background: var(--pin);
  color: var(--web-white);
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
}
.map-box :deep(.family-pin.is-me .family-pin-name) {
  top: calc(100% + 10px);
  padding: 4px 12px;
  font-size: 15px;
  font-weight: 700;
  box-shadow: 0 0 0 2px var(--web-white), 0 0 0 4px var(--pin);
}
</style>
