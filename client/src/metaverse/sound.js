// 소리: 돌발 미션(비와 침수 대피)이 시작될 때 울리는 사이렌
// 소리 파일 없이 브라우저의 소리 만들기 기능(Web Audio)으로 직접 만들어요.
// (파일을 받아 오지 않아도 되고, 남의 소리를 쓰지 않아서 저작권 걱정이 없어요)

const SIREN_SECONDS = 4   // 사이렌이 울리는 시간(초, 게임용 값)
const SIREN_VOLUME = 0.15 // 소리 크기 (0 ~ 1). 너무 크면 깜짝 놀라서 작게 잡았어요
const LOW = 600           // 낮은 음(Hz)
const HIGH = 1200         // 높은 음(Hz). 1초마다 낮은 음 → 높은 음 → 낮은 음으로 오르내려요

let ctx = null     // 소리를 만드는 도구. 한 번만 만들어서 계속 써요
let playing = null // 지금 울리는 사이렌 (없으면 null)

// 소리 켤 준비. 브라우저는 사용자가 버튼을 누르기 전에는 소리를 못 내게 막아요.
// 그래서 "탐험 시작" 버튼을 눌렀을 때 이 함수를 불러서 미리 풀어 둬요
export function unlockSound() {
  try {
    const AC = window.AudioContext || window.webkitAudioContext
    if (!ctx && AC) ctx = new AC()
    if (ctx?.state === 'suspended') ctx.resume()
  } catch { /* 소리가 안 되는 기기에서는 소리 없이 진행해요 */ }
}

// 사이렌 울리기. 이미 울리고 있으면 끄고 처음부터 다시 울려요
export function playSiren() {
  stopSiren()
  if (!ctx) return
  try {
    const t0 = ctx.currentTime
    const osc = ctx.createOscillator() // 음을 내는 부품
    const gain = ctx.createGain()      // 소리 크기를 조절하는 부품
    osc.type = 'sawtooth'              // 톱니 모양 파형: 경보음처럼 날카로운 소리
    for (let t = 0; t < SIREN_SECONDS; t++) {
      osc.frequency.setValueAtTime(LOW, t0 + t)
      osc.frequency.linearRampToValueAtTime(HIGH, t0 + t + 0.5)
      osc.frequency.linearRampToValueAtTime(LOW, t0 + t + 1)
    }
    // 갑자기 켜지고 꺼지면 "틱" 소리가 나서, 처음과 끝은 부드럽게 키우고 줄여요
    gain.gain.setValueAtTime(0, t0)
    gain.gain.linearRampToValueAtTime(SIREN_VOLUME, t0 + 0.1)
    gain.gain.setValueAtTime(SIREN_VOLUME, t0 + SIREN_SECONDS - 0.3)
    gain.gain.linearRampToValueAtTime(0, t0 + SIREN_SECONDS)
    osc.connect(gain).connect(ctx.destination)
    osc.start(t0)
    osc.stop(t0 + SIREN_SECONDS)
    playing = { osc, gain }
    osc.onended = () => { if (playing?.osc === osc) playing = null }
  } catch { /* 소리를 못 내도 게임은 계속돼요 */ }
}

// 사이렌 끄기 (대피가 끝났거나 나가기를 눌렀을 때)
export function stopSiren() {
  if (!playing) return
  try {
    playing.osc.onended = null
    playing.osc.stop()
    playing.gain.disconnect()
  } catch { /* 이미 끝난 소리면 그냥 넘어가요 */ }
  playing = null
}

// 개발 확인용: 사이렌이 지금 울리고 있는지
export const sirenOn = () => !!playing && ctx?.state === 'running'
