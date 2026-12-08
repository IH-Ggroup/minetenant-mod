package com.minetenant.minetenantclient.purchase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.minetenant.minetenantclient.network.PurchaseResultCode;

class PurchaseErrorMapperTest {

    @Test
    void successIsTheOnlyCompletedOutcome() {
        for (PurchaseResultCode code : PurchaseResultCode.values()) {
            assertEquals(code == PurchaseResultCode.ACCEPTED, PurchaseErrorMapper.map(code).completed(), code.name());
        }
    }

    @Test
    void soldGoesBackToList() {
        PurchaseResultViewModel vm = PurchaseErrorMapper.map(PurchaseResultCode.SOLD_OUT);
        assertEquals(PurchaseOutcome.SOLD, vm.outcome());
        assertEquals(PurchaseAction.BACK_TO_LIST, vm.primaryAction());
    }

    @Test
    void notLinkedGoesToLink() {
        PurchaseResultViewModel vm = PurchaseErrorMapper.map(PurchaseResultCode.NOT_LINKED);
        assertEquals(PurchaseOutcome.NOT_LINKED, vm.outcome());
        assertEquals(PurchaseAction.LINK_ACCOUNT, vm.primaryAction());
    }

    @Test
    void selfPurchaseGoesBackToList() {
        PurchaseResultViewModel vm = PurchaseErrorMapper.map(PurchaseResultCode.SELF_PURCHASE);
        assertEquals(PurchaseOutcome.SELF_PURCHASE, vm.outcome());
        assertEquals(PurchaseAction.BACK_TO_LIST, vm.primaryAction());
    }

    @Test
    void unavailableIsCommunicationFailureWithRecheck() {
        PurchaseResultViewModel vm = PurchaseErrorMapper.map(PurchaseResultCode.UNAVAILABLE);
        assertEquals(PurchaseOutcome.COMMUNICATION_FAILED, vm.outcome());
        assertEquals(PurchaseAction.RECHECK, vm.primaryAction());
    }

    @Test
    void unknownOffersRecheck() {
        PurchaseResultViewModel vm = PurchaseErrorMapper.map(PurchaseResultCode.UNKNOWN);
        assertEquals(PurchaseOutcome.UNKNOWN, vm.outcome());
        assertEquals(PurchaseAction.RECHECK, vm.primaryAction());
    }

    @Test
    void rejectedBeforePurchaseIsNotUnknown() {
        for (PurchaseResultCode code : new PurchaseResultCode[] { PurchaseResultCode.INVALID_REQUEST,
                PurchaseResultCode.BUSY, PurchaseResultCode.REQUEST_ID_CONFLICT, PurchaseResultCode.NOT_FOUND,
                PurchaseResultCode.AUTH_FAILED, PurchaseResultCode.FAILED }) {
            PurchaseResultViewModel vm = PurchaseErrorMapper.map(code);
            assertEquals(PurchaseOutcome.NOT_PURCHASED, vm.outcome(), code.name());
            assertEquals(PurchaseAction.BACK_TO_LIST, vm.primaryAction(), code.name());
            assertFalse(vm.completed(), code.name());
        }
    }

    @Test
    void everyCodeMapsWithoutFailing() {
        for (PurchaseResultCode code : PurchaseResultCode.values()) {
            assertNotNull(PurchaseErrorMapper.map(code), code.name());
        }
    }

    @Test
    void nullFallsBackToUnknown() {
        PurchaseResultViewModel vm = PurchaseErrorMapper.map(null);
        assertEquals(PurchaseOutcome.UNKNOWN, vm.outcome());
        assertFalse(vm.completed());
    }

    @Test
    void messageKeysUseOnlyTranslationKeys() {
        for (PurchaseResultCode code : PurchaseResultCode.values()) {
            PurchaseResultViewModel vm = PurchaseErrorMapper.map(code);
            assertTrue(vm.titleKey().startsWith("minetenantclient.gui.purchase_result."), code.name());
            assertTrue(vm.messageKey().startsWith("minetenantclient.gui.purchase_result."), code.name());
        }
    }
}
