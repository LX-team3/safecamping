import axios from 'axios'

// 백엔드 호출 도우미. 응답 형식은 server/CLAUDE.md ({ success, data, message })
// 성공이면 data 만 돌려주고, 실패면 서버 문구를 담은 Error 를 던진다 → 화면은 e.message 만 보여 주면 된다
// 로그인은 세션 쿠키 방식이라 같은 주소(/api → vite proxy → 8080)로 보내야 쿠키가 따라간다
export async function api(url, { method = 'get', body, params } = {}, retried = false) {
  try {
    const res = await axios({ url, method, data: body, params })
    return res.data.data
  } catch (e) {
    const status = e.response?.status
    // 403 = CSRF 토큰(XSRF-TOKEN 쿠키)이 없거나 바뀜. 로그아웃·로그인 직후 서버가 이 쿠키를 지우기 때문에
    // 새로고침 없이 바로 POST 를 보내면 막힌다. 막힌 응답에 서버가 새 쿠키를 실어 주므로 한 번만 다시 보낸다
    // (GET 은 CSRF 검사를 하지 않으니 다시 보내지 않는다. 두 번째도 403 이면 그대로 오류)
    if (status === 403 && method.toLowerCase() !== 'get' && !retried) {
      return api(url, { method, body, params }, true)
    }
    const error = new Error(e.response?.data?.message || '서버와 연결되지 않습니다.')
    error.status = status
    throw error
  }
}
