package com.minetenant.minetenantserver.link;

/**
 * Honoの連携consume APIへ送るbody。Backend契約の2 fieldだけを持つ。
 * codeとUUIDは秘匿値に近いので、toStringに出さない。
 */
record LinkApiRequest(String code, String minecraftUuid) {

    @Override
    public String toString() {
        return "LinkApiRequest[****]";
    }
}
