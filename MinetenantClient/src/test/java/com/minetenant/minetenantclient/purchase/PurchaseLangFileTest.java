package com.minetenant.minetenantclient.purchase;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/** 購入結果画面で使う翻訳キーが、全言語ファイルにあることの確認。 */
class PurchaseLangFileTest {

    private static List<String> keys() {
        List<String> keys = new ArrayList<>(List.of(
                "minetenantclient.gui.title.purchase_result",
                "minetenantclient.gui.purchase_result.transaction_id",
                "minetenantclient.gui.button.purchase_result.back_to_list",
                "minetenantclient.gui.button.purchase_result.link_account",
                "minetenantclient.gui.button.purchase_result.recheck"));

        for (PurchaseOutcome outcome : PurchaseOutcome.values()) {
            String base = "minetenantclient.gui.purchase_result." + outcome.keyName();
            keys.add(base + ".title");
            keys.add(base + ".message");
        }

        return keys;
    }

    @Test
    void everyPurchaseResultKeyExistsInAllLanguages() throws IOException {
        for (String lang : new String[] { "en_us", "ja_jp" }) {
            String path = "/assets/minetenantclient/lang/" + lang + ".json";

            try (InputStream in = PurchaseLangFileTest.class.getResourceAsStream(path)) {
                assertTrue(in != null, path);
                String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);

                for (String key : keys()) {
                    assertTrue(json.contains("\"" + key + "\""), lang + ": " + key);
                }
            }
        }
    }
}
