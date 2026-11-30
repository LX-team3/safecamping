package com.campin.chabak;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.apache.ibatis.binding.MapperMethod;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

// DB 없이 ChabakMapper 의 SQL 만 만들어 본다
// SQL 안의 숫자를 상수(${@...ChabakMapper@이름})로 바꿨으므로, 실제로 값이 제대로 들어가는지 확인한다
// (MyBatis 가 SQL 을 만드는 단계까지만 하고 DB 에는 접속하지 않는다)
class ChabakMapperSqlTest {

    private static Configuration config;

    @BeforeAll
    static void setUp() {
        config = new Configuration();
        config.addMapper(ChabakMapper.class);
    }

    // 메서드 이름으로 MyBatis 가 만든 SQL 을 꺼낸다. 공백은 한 칸으로 줄여 비교하기 쉽게
    static String sql(String method, Object param) {
        String raw = config.getMappedStatement(ChabakMapper.class.getName() + "." + method).getBoundSql(param).getSql();
        return raw.replaceAll("\\s+", " ").trim();
    }

    private static Object latLng() {
        MapperMethod.ParamMap<Object> p = new MapperMethod.ParamMap<>();
        p.putAll(Map.of("lat", 38.07, "lng", 128.32, "param1", 38.07, "param2", 128.32));
        return p;
    }

    @Test
    void 점수_SQL_에_지구_반지름이_들어간다() {
        String s = sql("findScoreParts", latLng());
        assertTrue(s.contains("min(2 * 6371000 * asin(sqrt("), s);
        assertFalse(s.contains("${"), s);
    }

    @Test
    void 가까운_시설_SQL_에_거리_어림값과_개수가_들어간다() {
        String s = sql("findFacilities", latLng());
        assertTrue(s.contains("round((111.32 * sqrt(power("), s);
        assertTrue(s.contains("WHERE rn <= 3 "), s);
        assertFalse(s.contains("${"), s);
    }

    @Test
    void 구역_SQL_에_단순화_면_좌표계_자리수가_들어간다() {
        String no = sql("findNoZone", null);
        assertTrue(no.contains("ST_SimplifyPreserveTopology(r.geom, 20)), 3), 4326), 6) AS geojson"), no);
        String caution = sql("findCautionZone", null);
        assertTrue(caution.contains("ST_SimplifyPreserveTopology(geom, 20)) AS g"), caution);
        assertTrue(caution.contains("c.g), 3), 4326), 6) AS geojson"), caution);
        assertFalse(no.contains("${") || caution.contains("${"));
    }

    @Test
    void 후보지_SQL_에_좌표계와_개수_제한이_들어간다() {
        String s = sql("findOpenSpots", null);
        assertTrue(s.contains("ST_Transform(o.geom, 4326)) AS lat"), s);
        assertTrue(s.endsWith("LIMIT 1000"), s);
        assertFalse(s.contains("${"), s);
    }
}
