package com.minetenant.minetenantserver.link;

/** Honoの連携consume APIの成功response(`data`の中身)。利用者情報やUUIDは返ってこない。 */
record LinkApiResponse(String status) {

    boolean isLinked() {
        return "linked".equals(status);
    }
}
