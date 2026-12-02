-- =====================================================================
-- 07 1분 진단 결과 서버 저장 (웹 · 앱 진단 "결과 저장" → 다른 기기에서도 보이게)
-- 작성: 2026-12-01
--
-- 바꾸는 것: survey_answer 테이블을 새 8문항 진단에 맞게 바꿔 쓴다 (새 테이블은 만들지 않는다)
--   지금 survey_answer 는 옛 5문항(camp_type · transport · heating · safety_items · facilities) 칸이라
--   2026-11-22 웹 · 앱 진단을 8문항으로 바꾼 뒤로 화면이 부르지 않는다 (결과는 브라우저 localStorage 에만 있었다)
--
--   없애는 칸: camp_type · transport · heating · safety_items · facilities (옛 5문항)
--   새 칸    : answers jsonb — 8문항 답 통째로
--                 예) {"who":["group"],"kid":null,"site":"auto","season":"fall","exp":"few","car":"yes","q5":"b","q6":"a","q7":"b"}
--              result  jsonb — 저장할 때의 진단 결과 (내 정보 "내 유형 보기"에 그대로 보여 준다)
--                 예) {"type":"raccoon","nick":"불멍 너구리","ax":"화재","weak":["화재","물·호우"],
--                      "rules":["화재","물·호우","일산화탄소"],"keywords":["#성인 일행","#오토캠핑","#가을"]}
--   그대로   : member_id (회원당 한 줄, 다시 저장하면 덮어쓴다) · updated_at
--   jsonb 로 두는 이유: 문항 · 결과 모양이 또 바뀌어도 테이블을 다시 고치지 않게
--
-- 주의: 이미 들어 있는 옛 5문항 답은 새 질문과 맞지 않아 지운다 (화면에서 안 쓰는 데이터)
-- 실행 순서: schema_06.sql 다음 (member 가 있어야 함). public 스키마에서 실행
-- 꼭 함께 반영: 서버 survey/* (GET · PUT /api/member/survey 를 새 모양으로), 화면 stores/survey.js
--   ※ 이 파일을 먼저 실행하면 서버를 바꾸기 전까지 옛 진단 API 는 에러가 난다 (지금 화면은 안 부르므로 영향 없음)
-- 에러가 나면 전체 취소 (BEGIN ~ COMMIT). 공유 DB 는 백업 덤프를 뜬 뒤 실행한다
-- =====================================================================

BEGIN;

-- 1) 새 칸 추가 (기존 줄이 있어서 처음에는 비워 둘 수 있게)
ALTER TABLE survey_answer ADD COLUMN IF NOT EXISTS answers jsonb;
ALTER TABLE survey_answer ADD COLUMN IF NOT EXISTS result  jsonb;

-- 2) 옛 5문항 답은 새 질문과 맞지 않으므로 지운다 (새 칸이 빈 줄 = 옛 답)
DELETE FROM survey_answer WHERE answers IS NULL;

-- 3) 새 칸은 반드시 채우게
ALTER TABLE survey_answer ALTER COLUMN answers SET NOT NULL;
ALTER TABLE survey_answer ALTER COLUMN result  SET NOT NULL;

-- 4) 옛 5문항 칸 없애기
ALTER TABLE survey_answer DROP COLUMN IF EXISTS camp_type;
ALTER TABLE survey_answer DROP COLUMN IF EXISTS transport;
ALTER TABLE survey_answer DROP COLUMN IF EXISTS heating;
ALTER TABLE survey_answer DROP COLUMN IF EXISTS safety_items;
ALTER TABLE survey_answer DROP COLUMN IF EXISTS facilities;

COMMIT;

-- 실행 뒤 확인: 칸이 member_id · updated_at · answers · result 네 개인지
-- SELECT column_name, data_type, is_nullable FROM information_schema.columns
--  WHERE table_schema = 'public' AND table_name = 'survey_answer' ORDER BY ordinal_position;
