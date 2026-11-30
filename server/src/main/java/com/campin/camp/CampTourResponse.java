package com.campin.camp;

// 캠핑장 상세 관광지 탭 한 줄. matched: 내 여행 취향과 맞는지, imageUrl: 대표 사진 (없으면 null → 화면은 빈 사진 칸)
public record CampTourResponse(Long id, String name, String imageUrl, int driveMin, String note, boolean matched) {
}
