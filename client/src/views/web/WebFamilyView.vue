<script setup>
// 웹 모임방(가족 모임방): 방 만들기 · 초대코드로 들어가기 → 모일 곳 · 일정 (모바일 FamilyRoomView 와 같은 API · 같은 store)
// 가족 위치 탭: 모바일과 같은 API · 시연용 자리 (components/web/WebLocationTab.vue). 구성원 칩 색 = 지도 마커 색 (utils/familyColor.js)
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import WebSubPage from '@/components/web/WebSubPage.vue'
import WebConfirmModal from '@/components/web/WebConfirmModal.vue'
import WebLocationTab from '@/components/web/WebLocationTab.vue'
import { familyColor } from '@/utils/familyColor'
import { useAuthStore } from '@/stores/auth'
import { useFamilyStore } from '@/stores/family'

const auth = useAuthStore()
const family = useFamilyStore()

const TABS = ['위치', '모일 곳', '일정'] // 모바일 모임방과 같은 순서 (위치가 첫 탭)
const tab = ref(0)
const loading = ref(true)
const error = ref('')
const startError = ref('')
const roomName = ref('')
const inviteCode = ref('')
const copied = ref(false)

// 삭제 확인 팝업 (브라우저 기본 confirm 대신)
const confirmState = ref(null) // { title, text, label, run }
const confirmBusy = ref(false)
function ask(title, text, label, run) {
  confirmState.value = { title, text, label, run }
}
async function doConfirm() {
  confirmBusy.value = true
  try {
    await confirmState.value.run()
  } catch (e) {
    error.value = e.message
  } finally {
    confirmBusy.value = false
    confirmState.value = null
  }
}

async function run(fn, target) {
  try {
    await fn()
    target.value = ''
    return true
  } catch (e) {
    target.value = e.message
    return false
  }
}

onMounted(async () => {
  if (!auth.isLoggedIn) {
    loading.value = false
    return
  }
  try {
    await family.fetchRoom()
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
})

const create = () => (roomName.value ? run(() => family.createRoom(roomName.value), startError) : (startError.value = '모임방 이름을 입력해 주세요.'))
const join = () => (inviteCode.value ? run(() => family.join(inviteCode.value), startError) : (startError.value = '초대코드를 입력해 주세요.'))

function leave() {
  const last = family.room.members.length === 1
  ask(
    '모임방에서 나갈까요?',
    last ? '마지막 구성원이라 나가면 모임방과 모일 곳·일정이 모두 지워집니다.' : '나가도 다른 사람은 그대로 방을 쓸 수 있어요.',
    '나가기',
    async () => {
      await family.leave()
      tab.value = 0
    },
  )
}
async function copyCode() {
  try {
    await navigator.clipboard.writeText(family.room.inviteCode)
    copied.value = true
    setTimeout(() => (copied.value = false), 1500)
  } catch {
    // 복사가 막힌 브라우저에서는 코드를 눈으로 보고 알려 주면 된다
  }
}

// 탭을 열 때 그 목록을 불러온다. 위치 탭은 WebLocationTab 이 열릴 때 스스로 불러온다
const FETCH = [() => {}, () => family.fetchPlaces(), () => family.fetchSchedules()]

// 구성원 칩: 나를 맨 앞에. 색은 방에 들어온 순번(seq)으로 정해야 위치 지도 마커와 같아지므로 순서를 바꾸기 전에 seq 를 붙인다 (모바일과 같은 방식)
const memberChips = computed(() => {
  const list = (family.room?.members ?? []).map((m, i) => ({ ...m, seq: i + 1 }))
  return [...list.filter((m) => m.me), ...list.filter((m) => !m.me)]
})
watch(
  [() => family.room?.id, tab],
  async () => {
    if (!family.room) return
    try {
      await FETCH[tab.value]()
    } catch (e) {
      error.value = e.message
    }
  },
  { immediate: true },
)

// ---- 모일 곳 ----
const addingPlace = ref(false)
const place = reactive({ name: '', description: '', coords: null })
const placeError = ref('')
const locating = ref(false)
function useMyLocation() {
  if (!navigator.geolocation) return (placeError.value = '이 브라우저에서는 위치를 가져올 수 없습니다.')
  locating.value = true
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      place.coords = { lon: pos.coords.longitude, lat: pos.coords.latitude }
      locating.value = false
      placeError.value = ''
    },
    () => {
      locating.value = false
      placeError.value = '위치를 가져오지 못했습니다. 위치 권한을 확인해 주세요.'
    },
    { enableHighAccuracy: true, timeout: 10000 },
  )
}
async function addPlace() {
  if (!place.name) return (placeError.value = '장소 이름을 입력해 주세요.')
  const ok = await run(() => family.addPlace({ name: place.name, description: place.description, ...place.coords }), placeError)
  if (ok) {
    Object.assign(place, { name: '', description: '', coords: null })
    addingPlace.value = false
  }
}
const mapLink = (p) => `https://map.kakao.com/link/map/${encodeURIComponent(p.name)},${p.lat},${p.lon}`

// ---- 일정 ----
const addingSch = ref(false)
const sch = reactive({ title: '', startAt: '', memo: '' })
const schError = ref('')
async function addSchedule() {
  if (!sch.title) return (schError.value = '일정 내용을 입력해 주세요.')
  if (!sch.startAt) return (schError.value = '날짜와 시간을 골라 주세요.')
  const ok = await run(() => family.addSchedule({ title: sch.title, startAt: new Date(sch.startAt).toISOString(), memo: sch.memo }), schError)
  if (ok) {
    Object.assign(sch, { title: '', startAt: '', memo: '' })
    addingSch.value = false
  }
}
const KST = { timeZone: 'Asia/Seoul' }
const dayLabel = (iso) => new Date(iso).toLocaleDateString('ko-KR', { ...KST, month: 'numeric', day: 'numeric', weekday: 'short' })
const timeLabel = (iso) => new Date(iso).toLocaleTimeString('ko-KR', { ...KST, hour: '2-digit', minute: '2-digit', hour12: false })
const schGroups = computed(() => {
  const out = []
  for (const s of family.schedules) {
    const day = dayLabel(s.startAt)
    if (out.length && out[out.length - 1].day === day) out[out.length - 1].items.push(s)
    else out.push({ day, items: [s] })
  }
  return out
})
</script>

<template>
  <WebSubPage eyebrow="함께 가는 사람" title="모임방" desc="함께 가는 사람이 한 방에서 모일 곳 · 일정 · 위치를 함께 봐요" narrow>
    <div v-if="!auth.isLoggedIn" class="card center">
      <p>모임방은 로그인하면 쓸 수 있어요.</p>
      <RouterLink to="/web/login" class="primary">로그인</RouterLink>
    </div>
    <p v-else-if="loading" class="state">불러오는 중...</p>
    <p v-else-if="error && !family.room" class="state" role="alert">{{ error }}</p>

    <!-- 방이 없을 때 -->
    <section v-else-if="!family.room" class="card start">
      <h2>새 모임방 만들기</h2>
      <form class="row" @submit.prevent="create">
        <input v-model.trim="roomName" maxlength="20" placeholder="모임방 이름 (예: 우리 가족)" />
        <button type="submit" class="primary">만들기</button>
      </form>
      <div class="or">또는</div>
      <h2>초대코드로 들어가기</h2>
      <form class="row" @submit.prevent="join">
        <input v-model.trim="inviteCode" maxlength="10" placeholder="초대코드 6자리" autocapitalize="characters" />
        <button type="submit" class="ghost">들어가기</button>
      </form>
      <p v-if="startError" class="err" role="alert">{{ startError }}</p>
    </section>

    <!-- 방이 있을 때 -->
    <template v-else>
      <section class="card room">
        <div class="rtop">
          <h2>{{ family.room.name }}</h2>
          <button type="button" class="text-btn" @click="leave">나가기</button>
        </div>
        <ul class="members">
          <!-- 나는 "(나)" 글자 없이 맨 앞 · 큰 칩 · 고리로 알아보게 한다 (모바일과 같음). 화면 읽기 프로그램에는 aria-label 로 알려 준다 -->
          <li v-for="m in memberChips" :key="m.seq" :class="{ me: m.me }" :style="{ '--chip': familyColor(m.seq) }"
            :aria-label="m.me ? `${m.name}, 나` : undefined">{{ m.name }}</li>
        </ul>
        <div class="code">
          <span>초대코드 <b>{{ family.room.inviteCode }}</b></span>
          <button type="button" class="text-btn" @click="copyCode">{{ copied ? '복사됨' : '복사' }}</button>
        </div>
      </section>

      <p v-if="error" class="err" role="alert">{{ error }}</p>

      <div class="tabs" role="tablist">
        <button v-for="(t, i) in TABS" :key="t" type="button" role="tab" :aria-selected="i === tab" :class="{ on: i === tab }" @click="tab = i">{{ t }}</button>
      </div>

      <!-- 모일 곳 -->
      <section v-if="tab === 1" class="card">
        <div class="shead"><h2>모일 곳</h2><button type="button" class="add" @click="addingPlace = !addingPlace">{{ addingPlace ? '닫기' : '+ 추가' }}</button></div>
        <form v-if="addingPlace" class="form" @submit.prevent="addPlace">
          <input v-model.trim="place.name" maxlength="30" placeholder="장소 이름 (예: 주차장 앞)" />
          <input v-model.trim="place.description" maxlength="100" placeholder="설명 (선택)" />
          <div class="frow">
            <button type="button" class="ghost" :disabled="locating" @click="useMyLocation">{{ place.coords ? '내 위치 저장됨 ✓' : locating ? '확인 중…' : '내 위치로 지정' }}</button>
            <button type="submit" class="primary">저장</button>
          </div>
          <p v-if="placeError" class="err" role="alert">{{ placeError }}</p>
        </form>
        <!-- 비었을 때: 앱 모임방(MobileMeetingPlaceTab)과 같은 빈 카드 + 바로 추가하는 버튼 -->
        <div v-if="!family.places.length && !addingPlace" class="empty-card">
          <span class="empty-icon" aria-hidden="true">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
              stroke-linecap="round" stroke-linejoin="round"><path d="M12 21s-7-6.2-7-11.5A7 7 0 0 1 19 9.5C19 14.8 12 21 12 21z" /><circle cx="12" cy="9.5" r="2.5" /></svg>
          </span>
          <b>현재 모일 곳이 없습니다</b>
          <p>비상 시 일행이 모일 곳을 등록하세요</p>
          <button type="button" class="empty-go" @click="addingPlace = true">모일 곳 등록</button>
        </div>
        <ul class="list">
          <li v-for="p in family.places" :key="p.id">
            <div class="ltx"><b>{{ p.name }}</b><span v-if="p.description">{{ p.description }}</span><small>{{ p.createdByName }}님이 추가</small></div>
            <div class="lbtn">
              <a v-if="p.lat != null" :href="mapLink(p)" target="_blank" rel="noopener" class="mini">지도</a>
              <button type="button" class="mini del" @click="ask(`'${p.name}'을(를) 지울까요?`, '모일 곳 목록에서 지워져요.', '삭제', () => family.deletePlace(p.id))">삭제</button>
            </div>
          </li>
        </ul>
      </section>

      <!-- 일정 -->
      <section v-if="tab === 2" class="card">
        <div class="shead"><h2>모임방 일정</h2><button type="button" class="add" @click="addingSch = !addingSch">{{ addingSch ? '닫기' : '+ 추가' }}</button></div>
        <form v-if="addingSch" class="form" @submit.prevent="addSchedule">
          <input v-model.trim="sch.title" maxlength="50" placeholder="일정 내용 (예: 장보기)" />
          <input v-model="sch.startAt" type="datetime-local" aria-label="날짜와 시간" />
          <input v-model.trim="sch.memo" maxlength="100" placeholder="메모 (선택)" />
          <div class="frow"><span></span><button type="submit" class="primary">저장</button></div>
          <p v-if="schError" class="err" role="alert">{{ schError }}</p>
        </form>
        <!-- 비었을 때: 앱 모임방(MobileScheduleTab)과 같은 빈 카드 + 바로 추가하는 버튼 -->
        <div v-if="!schGroups.length && !addingSch" class="empty-card">
          <span class="empty-icon" aria-hidden="true">
            <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"
              stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="5" width="18" height="16" rx="2" /><path d="M3 10h18M8 3v4M16 3v4" /></svg>
          </span>
          <b>등록한 일정이 없습니다</b>
          <p>일정을 등록하세요</p>
          <button type="button" class="empty-go" @click="addingSch = true">일정 등록</button>
        </div>
        <div v-for="g in schGroups" :key="g.day" class="day">
          <h3>{{ g.day }}</h3>
          <ul class="list">
            <li v-for="s in g.items" :key="s.id">
              <div class="ltx"><b>{{ timeLabel(s.startAt) }} · {{ s.title }}</b><span v-if="s.memo">{{ s.memo }}</span><small>{{ s.createdByName }}님이 추가</small></div>
              <div class="lbtn"><button type="button" class="mini del" @click="ask(`'${s.title}' 일정을 지울까요?`, '', '삭제', () => family.deleteSchedule(s.id))">삭제</button></div>
            </li>
          </ul>
        </div>
      </section>

      <!-- 위치 (탭을 떠나면 컴포넌트가 사라지며 지도 · 30초 새로고침을 정리한다) -->
      <WebLocationTab v-if="tab === 0" />
    </template>

    <WebConfirmModal :open="!!confirmState" :title="confirmState?.title" :text="confirmState?.text" :confirm-label="confirmState?.label"
      :busy="confirmBusy" @confirm="doConfirm" @cancel="confirmState = null" />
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
.state {
  text-align: center;
  color: var(--web-text-sub);
  padding: 80px 0;
}
h2 {
  margin: 0;
  font-size: 19px;
  font-weight: 800;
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
  display: inline-flex;
  align-items: center;
  justify-content: center;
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
.ghost:disabled {
  opacity: 0.5;
}
.start {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.row {
  display: flex;
  gap: 10px;
}
input {
  height: 46px;
  padding: 0 14px;
  border-radius: 10px;
  border: 1px solid var(--web-line-input);
  background: var(--web-bg);
  font-family: inherit;
  font-size: 15px;
  box-sizing: border-box;
  min-width: 0;
}
.row input {
  flex: 1;
}
.or {
  text-align: center;
  color: var(--web-text-mute);
  font-size: 13px;
}
.err {
  margin: 0;
  font-size: 13px;
  color: var(--web-text-warn);
}
.rtop,
.shead,
.code {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.members {
  margin: 14px 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.members {
  align-items: center;
}
/* --chip: 사람별 색 (템플릿에서 넣음). 가족 위치 지도 마커 이름표와 같은 색 */
.members li {
  padding: 6px 14px;
  border-radius: 999px;
  background: var(--chip);
  color: var(--web-white);
  font-size: 14px;
  font-weight: 600;
}
/* 나: 칩을 키우고 흰 틈 + 내 색 고리 (지도의 내 마커와 같은 모양). 고리만큼 margin */
.members li.me {
  margin: 4px;
  font-size: 15px;
  font-weight: 700;
  box-shadow: 0 0 0 2px var(--web-white), 0 0 0 4px var(--chip);
}
.code {
  padding: 12px 16px;
  border-radius: 10px;
  background: var(--web-bg-check);
  font-size: 14px;
}
.code b {
  margin-left: 6px;
  font-size: 18px;
  letter-spacing: 2px;
}
.text-btn {
  border: 0;
  background: none;
  font-family: inherit;
  font-size: 14px;
  font-weight: 700;
  color: var(--web-green);
  cursor: pointer;
}
.tabs {
  display: flex;
  gap: 8px;
  margin-bottom: 16px;
}
.tabs button {
  height: 42px;
  padding: 0 22px;
  border-radius: 999px;
  border: 1px solid var(--web-line-ghost);
  background: var(--web-bg);
  font-family: inherit;
  font-size: 15px;
  cursor: pointer;
}
.tabs button.on {
  background: var(--web-green);
  border-color: var(--web-green);
  color: var(--web-white);
  font-weight: 700;
}
.add {
  height: 36px;
  padding: 0 16px;
  border-radius: 999px;
  border: 1px solid var(--web-green);
  background: var(--web-bg);
  color: var(--web-green);
  font-family: inherit;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
}
.form {
  margin: 16px 0;
  padding: 18px;
  border-radius: 12px;
  background: var(--web-bg-check);
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.frow {
  display: flex;
  justify-content: space-between;
  gap: 10px;
}
/* 모일 곳 · 일정이 비었을 때 카드 (앱 모임방 · 웹 저장 화면 빈 카드와 같은 모양, 색은 앱처럼 올리브) */
.empty-card {
  margin-top: 8px;
  padding: 28px 20px 22px;
  border: 1px solid var(--web-line-panel-soft);
  border-radius: 14px;
  background: var(--web-bg-quiet);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  text-align: center;
}
.empty-icon {
  width: 52px;
  height: 52px;
  border-radius: 999px;
  background: var(--web-bg);
  color: var(--web-green-deep);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 6px;
}
.empty-card b {
  font-size: 15px;
  font-weight: 700;
}
.empty-card p {
  margin: 0;
  font-size: 13.5px;
  color: var(--web-text-sub);
}
.empty-go {
  margin-top: 12px;
  padding: 9px 18px;
  border: 0;
  border-radius: 999px;
  background: var(--web-green-deep);
  color: var(--web-white);
  font-family: inherit;
  font-size: 14px;
  font-weight: 700;
  cursor: pointer;
}
.list {
  margin: 8px 0 0;
  padding: 0;
  list-style: none;
}
.list li {
  padding: 16px 0;
  border-top: 1px solid var(--web-line-card);
  display: flex;
  justify-content: space-between;
  gap: 16px;
}
.ltx {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}
.ltx b {
  font-size: 16px;
}
.ltx span {
  font-size: 14px;
  color: var(--web-text-prep);
}
.ltx small {
  font-size: 12px;
  color: var(--web-text-mute);
}
.lbtn {
  flex: none;
  display: flex;
  gap: 6px;
  align-items: flex-start;
}
.mini {
  height: 34px;
  padding: 0 14px;
  border-radius: 999px;
  border: 1px solid var(--web-line-ghost);
  background: var(--web-bg);
  font-family: inherit;
  font-size: 13px;
  color: var(--web-text);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
}
.mini.del {
  color: var(--web-terracotta);
}
.day h3 {
  margin: 20px 0 0;
  font-size: 15px;
  color: var(--web-green);
}
</style>
