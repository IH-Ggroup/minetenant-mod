package com.minetenant.minetenantserver.network;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PurchaseResultCodeTest {

    @Test
    void idsAreFixed() {
        assertEquals(0, PurchaseResultCode.ACCEPTED.id());
        assertEquals(1, PurchaseResultCode.INVALID_REQUEST.id());
        assertEquals(2, PurchaseResultCode.REQUEST_ID_CONFLICT.id());
        assertEquals(3, PurchaseResultCode.BUSY.id());
        assertEquals(4, PurchaseResultCode.UNKNOWN.id());
        assertEquals(5, PurchaseResultCode.NOT_LINKED.id());
        assertEquals(6, PurchaseResultCode.SELF_PURCHASE.id());
        assertEquals(7, PurchaseResultCode.SOLD_OUT.id());
        assertEquals(8, PurchaseResultCode.NOT_FOUND.id());
        assertEquals(9, PurchaseResultCode.AUTH_FAILED.id());
        assertEquals(10, PurchaseResultCode.UNAVAILABLE.id());
        assertEquals(11, PurchaseResultCode.FAILED.id());
        for (PurchaseResultCode code : PurchaseResultCode.values()) {
            assertEquals(code, PurchaseResultCode.fromId(code.id()));
        }
    }

    @Test
    void unknownIdBecomesUnknown() {
        assertEquals(PurchaseResultCode.UNKNOWN, PurchaseResultCode.fromId(99));
    }
}
