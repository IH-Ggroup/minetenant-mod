package com.minetenant.minetenantclient.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantclient.network.PurchaseResultCode;

class PurchaseResultStateTest {

    private final List<String> calls = new ArrayList<>();

    private final PurchaseResultState.Listener listener = new PurchaseResultState.Listener() {
        @Override
        public void onBackToList() {
            calls.add("list");
        }

        @Override
        public void onLinkAccount() {
            calls.add("link");
        }

        @Override
        public void onRecheck() {
            calls.add("recheck");
        }
    };

    private PurchaseResultState open(PurchaseResultCode code, String txId) {
        return PurchaseResultState.open(PurchaseErrorMapper.map(code), Optional.ofNullable(txId), listener);
    }

    @Test
    void transactionIdIsKeptOnlyOnSuccess() {
        assertEquals(Optional.of("tx-1"), open(PurchaseResultCode.ACCEPTED, "tx-1").transactionId());
        assertEquals(Optional.empty(), open(PurchaseResultCode.SOLD_OUT, "tx-1").transactionId());
        assertEquals(Optional.empty(), open(PurchaseResultCode.UNKNOWN, "tx-1").transactionId());
    }

    @Test
    void primaryActionNotifiesOnce() {
        PurchaseResultState state = open(PurchaseResultCode.SOLD_OUT, null);

        assertTrue(state.activatePrimary());
        assertFalse(state.activatePrimary());
        assertFalse(state.close());
        assertEquals(List.of("list"), calls);
    }

    @Test
    void soldAndSuccessRouteToBackToList() {
        open(PurchaseResultCode.SOLD_OUT, null).activatePrimary();
        open(PurchaseResultCode.ACCEPTED, null).activatePrimary();
        assertEquals(List.of("list", "list"), calls);
    }

    @Test
    void notLinkedRoutesToLinkAccount() {
        open(PurchaseResultCode.NOT_LINKED, null).activatePrimary();
        assertEquals(List.of("link"), calls);
    }

    @Test
    void unknownRoutesToRecheckNotToPurchase() {
        open(PurchaseResultCode.UNKNOWN, null).activatePrimary();
        assertEquals(List.of("recheck"), calls);
    }

    @Test
    void closeGoesBackToListOnce() {
        PurchaseResultState state = open(PurchaseResultCode.NOT_LINKED, null);

        assertTrue(state.close());
        assertFalse(state.activatePrimary());
        assertEquals(List.of("list"), calls);
    }
}
