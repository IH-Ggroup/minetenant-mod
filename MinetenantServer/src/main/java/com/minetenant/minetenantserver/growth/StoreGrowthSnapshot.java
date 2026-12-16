package com.minetenant.minetenantserver.growth;

/**
 * 店舗の成長値の表示用スナップショット。値はHonoの確定値をそのまま持ち、MODでは再計算しない。
 * 契約と矛盾する値(範囲外・levelとisMaxLevelの不一致)は作らせない。
 */
public record StoreGrowthSnapshot(String storeId, int level, long points, long nextLevelPoints,
        int levelProgressPercent, int maxLevel, boolean isMaxLevel) {

    public StoreGrowthSnapshot {
        if (storeId == null || storeId.isBlank()) {
            throw new IllegalArgumentException("storeId must not be blank");
        }
        if (maxLevel < 1 || level < 1 || level > maxLevel) {
            throw new IllegalArgumentException("level must be within 1..maxLevel");
        }
        if (points < 0 || nextLevelPoints < 0) {
            throw new IllegalArgumentException("points must not be negative");
        }
        if (levelProgressPercent < 0 || levelProgressPercent > 100) {
            throw new IllegalArgumentException("levelProgressPercent must be within 0..100");
        }
        if (isMaxLevel != (level == maxLevel)) {
            throw new IllegalArgumentException("isMaxLevel does not match level");
        }
    }
}
