package com.campin.chabak;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.campin.common.InvalidRequestException;
import com.campin.route.DirectionsSource;
import com.campin.route.RouteResponse;
import com.campin.route.RouteService;

import lombok.RequiredArgsConstructor;

// 차박 판정 카드 · 가까운 안전 시설: 찍은 지점 → 응급실·소방서·경찰·편의점·약국 자동차 경로
// 캠핑장 상세의 경로(route/RouteService)와 같은 방식 · 같은 응답 모양 (화면이 같은 코드로 그리게)
//   1) 종류별로 직선거리가 가장 가까운 시설 한 곳 (ChabakMapper.findFacilities 의 첫 번째)
//   2) 카카오 길찾기를 시설마다 한 번씩 동시에 부른다
//   3) 실패한 시설은 직선 두 점 + 직선거리로 어림한 시간 (ChabakService.driveMin)
//   4) 전부 성공하면 같은 지점(좌표 소수 4자리 ≒ 10m)은 하루 동안 저장 → 다시 눌러도 카카오를 안 부른다
// 차박은 지도 아무 곳이나 찍을 수 있어 호출이 캠핑장보다 많을 수 있다 (시연용이라 사용자가 감수하기로 함, 2026-12-01)
@Service  // 스프링이 이 클래스 객체를 하나 만들어 컨트롤러에 넣어 준다
@RequiredArgsConstructor  // final 필드를 받는 생성자를 롬복이 만든다
public class ChabakRouteService {

    // 경로를 그릴 시설 종류 (캠핑장 경로와 같은 5종, 이 순서로 보낸다)
    static final List<String> TYPES = List.of("er", "fire", "police", "store", "pharmacy");
    private static final int KEY_DIGITS = 4; // 저장 키 좌표 자릿수 (소수 4자리 ≒ 10m)

    private final ChabakMapper chabakMapper;
    private final DirectionsSource directions;

    // 지점 → 저장해 둔 결과. 전부 성공한 결과만 저장한다 (실패한 것은 다음에 다시 시도)
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(RouteResponse response, Instant at) {
    }

    // GET /api/chabak/routes?lat=&lng= — 응답 모양은 GET /api/camps/{id}/routes 와 같다
    public RouteResponse routes(Double lat, Double lng) {
        if (lat == null || lng == null) {
            throw new InvalidRequestException(ChabakService.MSG_NEED_POSITION);
        }
        if (Math.abs(lat) > 90 || Math.abs(lng) > 180) {
            throw new InvalidRequestException(ChabakService.MSG_BAD_POSITION);
        }
        String key = String.format(Locale.ROOT, "%." + KEY_DIGITS + "f,%." + KEY_DIGITS + "f", lat, lng);
        Cached c = cache.get(key);
        if (c != null && Instant.now().isBefore(c.at().plus(RouteService.CACHE_FOR))) {
            return c.response();
        }

        List<ChabakFacility> nearest = nearestByType(chabakMapper.findFacilities(lat, lng));
        List<CompletableFuture<RouteResponse.Route>> jobs = nearest.stream()
                .map(f -> CompletableFuture.supplyAsync(() -> routeOf(lat, lng, f)))
                .toList();
        List<RouteResponse.Route> routes = jobs.stream().map(CompletableFuture::join).toList();

        boolean anyOk = routes.stream().anyMatch(RouteResponse.Route::ok);
        RouteResponse res = new RouteResponse(anyOk ? "kakao" : "straight", routes);
        if (!routes.isEmpty() && routes.stream().allMatch(RouteResponse.Route::ok)) {
            cache.put(key, new Cached(res, Instant.now()));
        }
        return res;
    }

    // 종류별 첫 번째(= 직선으로 가장 가까운) 시설만, TYPES 순서로. 좌표 · 거리가 없는 줄은 건너뛴다
    static List<ChabakFacility> nearestByType(List<ChabakFacility> list) {
        Map<String, ChabakFacility> first = new LinkedHashMap<>();
        for (ChabakFacility f : list == null ? List.<ChabakFacility>of() : list) {
            if (f.getType() == null || f.getLat() == null || f.getLng() == null || f.getDistanceKm() == null) continue;
            first.putIfAbsent(f.getType(), f);
        }
        List<ChabakFacility> out = new ArrayList<>();
        for (String type : TYPES) {
            if (first.containsKey(type)) out.add(first.get(type));
        }
        return out;
    }

    private RouteResponse.Route routeOf(double lat, double lng, ChabakFacility f) {
        DirectionsSource.Result r = directions.find(lat, lng, f.getLat(), f.getLng()).orElse(null);
        List<double[]> path = r == null ? List.of() : RouteService.toPath(r.vertexes());
        boolean dummy = Boolean.TRUE.equals(f.getDummy());

        // 키 없음 · 호출 실패 · 길 못 찾음(result_code ≠ 0) · 좌표 없음 → 직선 + 직선으로 어림한 시간
        if (r == null || r.resultCode() != 0 || path.size() < 2) {
            List<double[]> straight = List.of(new double[] { lat, lng }, new double[] { f.getLat(), f.getLng() });
            return new RouteResponse.Route(f.getId(), f.getType(), f.getName(), false, dummy,
                    f.getDistanceKm(), ChabakService.driveMin(f.getDistanceKm() * 1000), straight);
        }
        return new RouteResponse.Route(f.getId(), f.getType(), f.getName(), true, dummy,
                Math.round(r.distanceM() / 100.0) / 10.0,     // m → km, 소수 한 자리
                (int) Math.round(r.durationS() / 60.0),        // 초 → 분 (반올림)
                path);
    }
}
