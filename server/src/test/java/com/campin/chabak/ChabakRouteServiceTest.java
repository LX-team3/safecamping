package com.campin.chabak;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.campin.common.InvalidRequestException;
import com.campin.route.DirectionsSource;
import com.campin.route.RouteResponse;

// DB · 카카오 없이 차박 경로 규칙만 확인한다 (가짜 mapper · 가짜 길찾기)
class ChabakRouteServiceTest {

    private static ChabakFacility fac(long id, String type, String name, double km) {
        ChabakFacility f = new ChabakFacility();
        f.setId(id);
        f.setType(type);
        f.setName(name);
        f.setLat(38.1);
        f.setLng(128.2);
        f.setDistanceKm(km);
        f.setDummy(false);
        return f;
    }

    // DB 처럼 종류별 가까운 순으로 3곳씩 (편의점이 먼저 와도 응답은 응급실부터)
    private static final List<ChabakFacility> NEAR = List.of(
            fac(31, "store", "편의점1", 1.0),
            fac(11, "er", "응급실1", 12.3),
            fac(12, "er", "응급실2", 15.0),
            fac(21, "fire", "소방서1", 4.1));

    private final ChabakMapper mapper = new ChabakMapper() {
        @Override public String findVerdict(double lat, double lng) { return null; }
        @Override public List<ChabakScoreRow> findScoreParts(double lat, double lng) { return List.of(); }
        @Override public List<ChabakLayerRow> findCampsByName(List<String> names) { return List.of(); }
        @Override public List<ChabakFacility> findFacilities(double lat, double lng) { return NEAR; }
        @Override public ChabakLayerRow findNoZone() { return null; }
        @Override public ChabakLayerRow findCautionZone() { return null; }
        @Override public List<ChabakLayerRow> findOpenSpots() { return List.of(); }
        @Override public List<ChabakLayerRow> findCamps() { return List.of(); }
    };

    // 카카오 형식: [경도, 위도, 경도, 위도]. 21000m, 1250초
    private static final DirectionsSource.Result OK =
            new DirectionsSource.Result(0, "길찾기 성공", 21000, 1250, List.of(128.32, 38.07, 128.2, 38.1));

    @Test
    void 종류별_가장_가까운_한_곳만_응급실부터() {
        RouteResponse res = new ChabakRouteService(mapper, (a, b, c, d) -> Optional.of(OK)).routes(38.07, 128.32);
        assertEquals(List.of("er", "fire", "store"), res.routes().stream().map(RouteResponse.Route::type).toList());
        assertEquals(11L, res.routes().get(0).facilityId());     // 응급실2(15km)가 아니라 응급실1
    }

    @Test
    void 카카오_경로를_km_분_위도경도로() {
        RouteResponse res = new ChabakRouteService(mapper, (a, b, c, d) -> Optional.of(OK)).routes(38.07, 128.32);
        RouteResponse.Route er = res.routes().get(0);
        assertEquals("kakao", res.source());
        assertTrue(er.ok());
        assertEquals(21.0, er.distanceKm());
        assertEquals(21, er.durationMin());                       // 1250초 = 20.8분 → 21
        assertArrayEquals(new double[] { 38.07, 128.32 }, er.path().get(0));
    }

    @Test
    void 실패하면_직선과_직선거리로_어림한_시간() {
        RouteResponse res = new ChabakRouteService(mapper, (a, b, c, d) -> Optional.empty()).routes(38.07, 128.32);
        RouteResponse.Route er = res.routes().get(0);
        assertEquals("straight", res.source());
        assertFalse(er.ok());
        assertEquals(12.3, er.distanceKm());
        assertEquals(ChabakService.driveMin(12300), er.durationMin());
        assertEquals(2, er.path().size());                        // 찍은 지점 → 시설 직선
    }

    @Test
    void 같은_지점은_카카오를_다시_부르지_않는다() {
        AtomicInteger calls = new AtomicInteger();
        ChabakRouteService service = new ChabakRouteService(mapper, (a, b, c, d) -> {
            calls.incrementAndGet();
            return Optional.of(OK);
        });
        service.routes(38.07, 128.32);
        service.routes(38.070001, 128.320001);                    // 소수 4자리까지 같으면 같은 지점
        assertEquals(3, calls.get());                             // 시설 3곳 × 한 번
    }

    @Test
    void 위치가_없거나_이상하면_400() {
        ChabakRouteService service = new ChabakRouteService(mapper, (a, b, c, d) -> Optional.of(OK));
        assertThrows(InvalidRequestException.class, () -> service.routes(null, 128.32));
        assertThrows(InvalidRequestException.class, () -> service.routes(99.0, 128.32));
    }
}
