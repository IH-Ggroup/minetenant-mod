package com.minetenant.minetenantserver.growth;

/**
 * Honoの店舗成長JSON(Backend契約のStoreGrowth)を受ける内部用の型。Clientへは渡さない。
 * 欠落を検出できるよう、数値と真偽値は参照型で受ける。契約外の項目がJSONにあっても読み捨てる。
 */
record HonoStoreGrowth(String storeId, Integer level, Long points, Long nextLevelPoints,
        Integer levelProgressPercent, Integer maxLevel, Boolean isMaxLevel) {
}
