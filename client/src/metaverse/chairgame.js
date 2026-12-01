// 미니게임: 의자 균형잡기 ("의자를 까딱까딱" 퀴즈 앞에 해요)
// 문제(missions.json)에 "minigame": "chair" 가 적혀 있으면, 고리에 닿았을 때 퀴즈 대신 이 게임이 먼저 열려요.
// 캐릭터가 의자에 앉고, 의자가 앞뒤로 기울어요. 기우는 반대쪽 키(← →)를 눌러서 버텨요.
// 넘어지거나 시간이 다 되면 결과 글자가 잠깐 나오고 퀴즈로 넘어가요.
import * as THREE from 'three'

// ---------- 설정 (모두 게임용 값이에요. 실제 의자가 넘어지는 각도·시간이 아니에요) ----------
const PLAY_SECONDS = 10   // 버티는 시간(초). MetaverseView.vue의 남은 시간 막대도 10초예요
const END_SECONDS = 2     // 끝난 뒤 결과 글자를 보여 주는 시간(초)
const FALL_ANGLE = 0.55   // 이 각도(라디안, 약 31도)보다 더 기울면 넘어져요
const START_TILT = 0.12   // 처음에 뒤로 살짝 기운 채로 시작해요
const TIP = 3.2           // 기울수록 더 빨리 기우는 정도 (클수록 어려워요)
const PUSH = 6.5          // 키를 눌렀을 때 미는 힘 (클수록 쉬워요)
const DAMP = 1.2          // 흔들림이 잦아드는 정도
const WOBBLE = [1.2, 3.0] // 저절로 흔들리는 힘: [처음, 끝]. 시간이 갈수록 세져요
const CAM_SIDE = 3.4      // 카메라가 의자 옆으로 떨어진 거리(m)
const CAM_UP = 1.4        // 카메라 높이(m)
const LOOK_UP = 0.8       // 카메라가 바라보는 높이(m)
// 의자 모양 (props.js의 campChair와 같은 값)
const LEG_Z = 0.24        // 의자 가운데에서 앞·뒷다리까지 거리(m)
const SEAT_Y = 0.48       // 앉는 면 높이(m)

// events: onMini(state, text, kind)  'start' 시작 / 'ouch' 끝(text: 결과 글자) / 'end' 끝. kind는 'chair'
// item: missions.list의 항목 (pos: 문제 자리, prop: 소품 물체)
// 돌려주는 값: { update(dt) → 끝나면 true, cancel() }
export function createChairGame({ scene, camera, controls, player, item, onMini }) {
  // 소품 안에서 의자를 찾아요 (props.js에서 이름을 붙여 뒀어요). 못 찾으면 게임 없이 바로 퀴즈로 가요
  const chair = item.prop.getObjectByName('rocking_chair')
  if (!chair) return { update: () => true, cancel() {} }

  const homePos = chair.position.clone() // 끝나면 의자를 제자리에 돌려놔요
  chair.position.copy(homePos)
  chair.rotation.x = 0
  chair.updateWorldMatrix(true, false)
  const base = chair.getWorldPosition(new THREE.Vector3())          // 의자 자리
  const baseQ = chair.getWorldQuaternion(new THREE.Quaternion())    // 의자가 놓인 방향
  const sideVec = new THREE.Vector3(1, 0, 0).applyQuaternion(baseQ) // 의자의 옆 방향

  // 카메라는 의자를 옆에서 봐요. 데크 가운데(문제 자리)의 반대쪽에 둬서 텐트에 가리지 않게 해요.
  // 의자가 문제 자리와 겹쳐 있으면 캐릭터가 서 있던 쪽에 둬요
  const out = new THREE.Vector3(base.x - item.pos.x, 0, base.z - item.pos.z)
  if (out.length() < 0.5) out.set(player.position.x - base.x, 0, player.position.z - base.z)
  const side = sideVec.dot(out) < 0 ? -1 : 1 // +1: 의자의 오른쪽에서 봄 → 화면 오른쪽이 의자 뒤쪽이에요

  // 원래 카메라·캐릭터 자리를 적어 뒀다가 끝나면 되돌려요
  const savedCam = camera.position.clone()
  const savedTarget = controls.target.clone()
  const savedPlayer = player.position.clone()
  const savedTurn = player.rotation.y
  controls.enabled = false
  camera.position.copy(base).addScaledVector(sideVec, side * CAM_SIDE)
  camera.position.y += CAM_UP
  camera.lookAt(base.x, base.y + LOOK_UP, base.z)

  // 캐릭터를 의자에 앉혀요. 거북이는 다리(팔다리 목록의 앞 두 개)를 앞으로 굽혀요
  const limbs = player.userData.limbs || []
  const bodyScale = player.userData.body?.scale.y ?? 1
  // 엉덩이 높이: 이만큼 캐릭터를 내려서 엉덩이가 앉는 면에 닿게 해요 (다리 관절이 없는 캐릭터는 의자 위에 서요)
  const hip = limbs.length >= 2 ? limbs[0].joint.position.y * bodyScale - 0.1 : 0
  const seat = new THREE.Vector3(0, SEAT_Y - hip, 0)

  // ----- 조작: ← → (또는 A D), 휴대폰은 화면 왼쪽·오른쪽을 누르고 있기 -----
  const keys = { left: false, right: false }
  const touches = new Map() // 손가락 번호 → 'left' / 'right'
  const keyName = (code) => (code === 'ArrowLeft' || code === 'KeyA' ? 'left' : code === 'ArrowRight' || code === 'KeyD' ? 'right' : null)
  const onKeyDown = (e) => {
    const k = keyName(e.code)
    if (!k) return
    e.preventDefault() // 화면이 옆으로 밀리지 않게
    keys[k] = true
  }
  const onKeyUp = (e) => {
    const k = keyName(e.code)
    if (k) keys[k] = false
  }
  const onDown = (e) => touches.set(e.pointerId, e.clientX < window.innerWidth / 2 ? 'left' : 'right')
  const onUp = (e) => touches.delete(e.pointerId)
  window.addEventListener('keydown', onKeyDown)
  window.addEventListener('keyup', onKeyUp)
  window.addEventListener('pointerdown', onDown)
  window.addEventListener('pointerup', onUp)
  window.addEventListener('pointercancel', onUp)

  // ----- 진행 -----
  let phase = 'play'     // 'play' 버티는 중 → 'fall' 넘어지는 중 / 'safe' 버팀 → 'done'
  let time = 0
  let angle = START_TILT // 기운 각도. +면 뒤로, -면 앞으로
  let speed = 0          // 기우는 빠르기
  let gust = 0           // 지금 저절로 흔들리는 힘
  let gustLeft = 0       // 이 힘이 바뀔 때까지 남은 시간

  const q = new THREE.Quaternion()
  const p = new THREE.Vector3()
  const s = new THREE.Vector3()
  // 의자와 캐릭터를 지금 각도로 놓아요
  function pose() {
    // 뒤로 기울면 뒷다리, 앞으로 기울면 앞다리를 축으로 돌아요 (그 다리는 땅에 붙어 있어요)
    const pz = angle > 0 ? -LEG_Z : LEG_Z
    const t = -angle
    chair.rotation.x = t
    chair.position.set(homePos.x, homePos.y + Math.sin(t) * pz, homePos.z + pz - Math.cos(t) * pz)
    chair.updateWorldMatrix(true, false)
    chair.matrixWorld.decompose(p, q, s)
    player.position.copy(seat).applyQuaternion(q).add(p)
    player.quaternion.copy(q)
    for (let i = 0; i < Math.min(2, limbs.length); i++) limbs[i].joint.rotation.x = -1.45 // 다리를 앞으로
  }

  pose()
  onMini?.('start', null, 'chair')

  function update(dt) {
    dt = Math.min(dt, 0.05) // 탭을 다녀오면 dt가 커져서 한 번에 넘어지는 것 방지
    time += dt
    if (phase === 'play') {
      // 저절로 흔들리는 힘: 0.5~1초마다 방향과 세기가 바뀌어요
      gustLeft -= dt
      if (gustLeft <= 0) {
        const power = WOBBLE[0] + (WOBBLE[1] - WOBBLE[0]) * Math.min(1, time / PLAY_SECONDS)
        gust = (Math.random() * 2 - 1) * power
        gustLeft = 0.5 + Math.random() * 0.5
      }
      const pressed = (name) => keys[name] || [...touches.values()].includes(name)
      const input = (pressed('right') ? 1 : 0) - (pressed('left') ? 1 : 0) // 화면 오른쪽으로 +
      // 기운 쪽으로 더 기울려는 힘 + 흔들림 + 내가 미는 힘 - 잦아드는 힘
      speed += (TIP * angle + gust + input * PUSH * side - DAMP * speed) * dt
      angle += speed * dt
      if (Math.abs(angle) > FALL_ANGLE) {
        phase = 'fall'
        time = 0
        onMini?.('ouch', '꽈당! 의자와 함께 넘어졌어요', 'chair')
      } else if (time >= PLAY_SECONDS) {
        phase = 'safe'
        time = 0
        onMini?.('ouch', '휴, 겨우 버텼어요!', 'chair')
      }
    } else if (phase === 'fall') {
      // 넘어지는 쪽으로 점점 빨리 넘어가서 바닥에 닿으면 멈춰요
      const dir = Math.sign(angle)
      speed += dir * 14 * dt
      angle += speed * dt
      if (Math.abs(angle) > Math.PI / 2) { angle = dir * Math.PI / 2; speed = 0 }
      if (time >= END_SECONDS) { finish(); return true }
    } else if (phase === 'safe') {
      angle += (0 - angle) * Math.min(1, dt * 6) // 의자를 바로 세워요
      if (time >= END_SECONDS) { finish(); return true }
    }
    if (phase !== 'done') pose()
    return false
  }

  // 의자·캐릭터·카메라를 원래대로 돌려놔요
  function finish() {
    if (phase === 'done') return
    phase = 'done'
    window.removeEventListener('keydown', onKeyDown)
    window.removeEventListener('keyup', onKeyUp)
    window.removeEventListener('pointerdown', onDown)
    window.removeEventListener('pointerup', onUp)
    window.removeEventListener('pointercancel', onUp)
    chair.position.copy(homePos) // 기울기(rotation)는 소품의 까딱까딱 움직임이 다시 맡아요
    player.position.copy(savedPlayer)
    player.rotation.set(0, savedTurn, 0)
    for (let i = 0; i < Math.min(2, limbs.length); i++) limbs[i].joint.rotation.x = 0
    camera.position.copy(savedCam)
    controls.target.copy(savedTarget)
    controls.enabled = true
    onMini?.('end')
  }

  return { update, cancel: finish }
}
