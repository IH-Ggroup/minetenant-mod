package com.minetenant.minetenantserver.buildjob;

/** ACKで送れる失敗code。api.mdの`failureCode`のうちServerが送る5値。 */
public enum BuildFailureCode {
    TEMPLATE_NOT_AVAILABLE,
    PLOT_NOT_REGISTERED,
    PLOT_NOT_READY,
    WORLD_APPLY_FAILED,
    SERVER_STATE_CONFLICT
}
